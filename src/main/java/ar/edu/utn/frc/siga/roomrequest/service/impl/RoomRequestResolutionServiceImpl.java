package ar.edu.utn.frc.siga.roomrequest.service.impl;

import java.util.stream.Stream;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AssignedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ClassroomOptionDto;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.allocation.service.command.DeallocationCommand;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.service.UserService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.notification.api.NotificationRecipient;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AllowedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.CandidateBuildingDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.ReversionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemAccepted;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemReopened;
import ar.edu.utn.frc.siga.roomrequest.event.RoomRequestItemTakenOver;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestTransitionException;
import ar.edu.utn.frc.siga.roomrequest.exception.PartialAssignmentReasonRequiredException;
import ar.edu.utn.frc.siga.roomrequest.exception.RoomRequestAlreadyNotifiedException;
import ar.edu.utn.frc.siga.roomrequest.exception.RoomRequestOriginalOccupiedException;
import ar.edu.utn.frc.siga.roomrequest.mapper.RoomRequestComposer;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItemAllocation;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestResolutionService;
import ar.edu.utn.frc.siga.roomrequest.validator.ItemConsistency;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl.Action;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestTransitionValidator;
import ar.edu.utn.frc.siga.space.dto.response.BuildingResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoomRequestResolutionServiceImpl implements RoomRequestResolutionService {

    private final RoomRequestItemRepository itemRepository;
    private final RoomRequestTransitionValidator transitionValidator;
    private final RoomRequestAccessControl accessControl;
    private final AllocationService allocationService;
    private final OccurrenceService occurrenceService;
    private final AcademicEventService academicEventService;
    private final BuildingService buildingService;
    private final UserService userService;
    private final NotificationSender notificationSender;
    private final RoomRequestComposer composer;
    private final RoomRequestOccurrenceResolver occurrenceResolver;
    private final RoomRequestCandidateResolver candidateResolver;
    private final RoomRequestAttendees attendees;
    private final ClassroomService classroomService;
    private final AcceptanceDeadlineCalculator deadlineCalculator;
    private final ApplicationEventPublisher eventPublisher;
    private final RoomRequestOriginalRestorer originalRestorer;

    @Override
    @Transactional
    @AuditOperation(value = "Asignación de aula a solicitud", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto assign(Long itemId, List<Long> classroomIds, String reason, String actor) {
        return assign(itemId, classroomIds, reason, actor, items -> AllocationCommand.manual(items, reason));
    }

    @Override
    @Transactional
    @AuditOperation(value = "Asignación automática de aula a solicitud", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto assignAutomatic(Long itemId, List<Long> classroomIds, String reason,
                                                      String actor) {
        return assign(itemId, classroomIds, reason, actor, items -> AllocationCommand.automatic(items, reason));
    }

    private RoomRequestItemResponseDto assign(Long itemId, List<Long> classroomIds, String reason, String actor,
                                              Function<List<AllocationItem>, AllocationCommand> commandFactory) {
        log.debug("Asignando aula(s) a pedido: itemId={}, classroomIds={}", itemId, classroomIds);

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        if (item.getStatus() == RoomRequestStatus.NOTIFIED || item.getStatus() == RoomRequestStatus.RESOLVED) {
            throw new RoomRequestAlreadyNotifiedException(itemId);
        }
        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.IN_EVALUATION);
        accessControl.authorize(item, actor, Action.ASSIGN);

        List<Long> ids = classroomIds == null ? List.of() : classroomIds;
        if (ids.isEmpty()) {
            throw new InvalidRoomRequestException("Hay que asignar al menos un aula.");
        }
        ItemConsistency.requireDistinct(ids, "un aula");
        boolean noReason = reason == null || reason.isBlank();
        List<ClassroomResponseDto> classrooms = classroomService.findByIds(ids);

        requireDerivedBuilding(item, classrooms);
        if (Boolean.TRUE.equals(item.getRequiresComputers())) {
            int assignedPcs = candidateResolver.computersByClassroom(ids).values().stream()
                    .mapToInt(Integer::intValue).sum();
            if (item.getComputerCount() != null && assignedPcs < item.getComputerCount() && noReason) {
                throw new PartialAssignmentReasonRequiredException("El motivo es obligatorio: las aulas elegidas suman "
                        + assignedPcs + " de las " + item.getComputerCount() + " computadoras pedidas.");
            }
        } else {
            if (ids.size() > item.getClassroomCount() && noReason) {
                throw new PartialAssignmentReasonRequiredException("El motivo es obligatorio: se asignan "
                        + ids.size() + " aulas y el pedido pide " + item.getClassroomCount() + ".");
            }
            if (ids.size() < item.getClassroomCount() && noReason) {
                throw new PartialAssignmentReasonRequiredException();
            }
        }
        if (noReason) {
            int capacity = classrooms.stream().mapToInt(ClassroomResponseDto::capacity).sum();
            attendees.of(item).filter(n -> capacity < n).ifPresent(n -> {
                throw new PartialAssignmentReasonRequiredException(
                        "El motivo es obligatorio: las aulas elegidas no tienen lugar para los " + n + " asistentes.");
            });
        }

        boolean reassigning = !item.getAllocations().isEmpty();
        List<Long> retiredOccurrenceIds = reassigning ? occurrenceResolver.releaseOldMirrors(item) : List.of();

        List<List<Long>> occurrencesBySlot = occurrenceResolver.resolveOccurrencesBySlot(item, ids.size(), reassigning);

        RoomRequestType type = item.getRequest().getType();
        Map<Long, RoomRequestItemAllocation.Original> originalByOccurrence = Map.of();
        if (RoomRequestOriginalRestorer.hasOriginalClassroom(type)) {
            // Solo las ocurrencias sin fila previa: las que ya tienen fila guardan su original y su aula
            // actual es la que asignó este pedido. Pueden aparecer ocurrencias nuevas entre dos asignaciones
            // (recálculo por cambio de período).
            // Se lee antes del reallocate: el upsert pisa el origen (SYSACAD pasa a MANUAL).
            Set<Long> withRow = item.getAllocations().stream()
                    .map(RoomRequestItemAllocation::getOccurrenceId).collect(Collectors.toSet());
            List<Long> withoutRow = occurrencesBySlot.getFirst().stream().filter(id -> !withRow.contains(id)).toList();
            if (!withoutRow.isEmpty()) {
                originalByOccurrence = originalRestorer.captureOriginals(withoutRow);
            }
            RoomRequestItemAllocation.Original first = originalByOccurrence.get(occurrencesBySlot.get(0).getFirst());
            if (first != null) {
                item.rememberPreviousClassroom(first.classroomId());
            }
        }

        // Reactivar explícitamente las fechas liberadas (D7): sin esto reallocate las saltea y el
        // pedido quedaría registrando ocurrencias sin asignación. Solo las principales (slot 1): los
        // espejos se crean nuevos en NEEDS_ROOM, y reactivar uno viejo reviviría una lápida.
        occurrenceService.requestRoom(occurrencesBySlot.getFirst());

        List<AllocationItem> allocationItems = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            allocationItems.add(new AllocationItem(
                    new AllocationTarget.Occurrences(occurrencesBySlot.get(i)), ids.get(i)));
        }
        allocationService.reallocate(commandFactory.apply(allocationItems).withCurrentScopeAuthorized());

        item.assignClassrooms(ids, occurrencesBySlot, retiredOccurrenceIds, originalByOccurrence);
        item.decide(RoomRequestStatus.IN_EVALUATION, actor, reason, Instant.now());

        log.info("Pedido de aula asignado: itemId={}, aulas={}, ocurrencias={}",
                itemId, ids.size(), occurrencesBySlot.stream().mapToInt(List::size).sum());
        return composer.composeItem(item);
    }

    private void requireDerivedBuilding(RoomRequestItem item, List<ClassroomResponseDto> classrooms) {
        Long derivedBuildingId = item.getDerivedBuildingId();
        if (derivedBuildingId != null && classrooms.stream().anyMatch(c -> !derivedBuildingId.equals(c.buildingId()))) {
            throw new InvalidRoomRequestException("Las aulas tienen que ser del edificio al que se derivó el pedido.");
        }
    }

    @Override
    @Transactional
    @AuditOperation(value = "Cancelación de solicitud de aula", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto cancel(Long itemId, String reason, String actor) {
        log.debug("Cancelando pedido de aula: itemId={}", itemId);

        if (reason == null || reason.isBlank()) {
            throw new InvalidRoomRequestException("El motivo de cancelación es obligatorio.");
        }

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        if (item.getStatus() == RoomRequestStatus.RESOLVED) {
            throw new RoomRequestAlreadyNotifiedException(itemId);
        }
        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.CANCELLED);
        accessControl.authorize(item, actor, Action.CANCEL);

        String observation = "Solicitud de aula cancelada: " + reason;
        List<Long> deallocatedIds;
        Long uniqueEventId = null;
        if (RoomRequestOriginalRestorer.hasOriginalClassroom(item.getRequest().getType())) {
            occurrenceResolver.releaseOldMirrors(item);
            RoomRequestOriginalRestorer.Restoration restoration = originalRestorer.restore(item, observation, true);
            if (!restoration.occupied().isEmpty()) {
                throw new RoomRequestOriginalOccupiedException(itemId, originalRestorer.toConflicts(restoration));
            }
            item.moveToOriginal(restoration.restored());
            deallocatedIds = restoration.toDeallocate();
        } else {
            List<Long> principalIds = item.getAllocations().stream()
                    .filter(allocation -> allocation.getPosition() == 1)
                    .map(RoomRequestItemAllocation::getOccurrenceId)
                    .toList();
            // Estos tipos crearon su propio evento único al asignarse: se borra junto con el pedido.
            uniqueEventId = principalIds.isEmpty() ? null : occurrenceService.findSlot(principalIds.getFirst()).eventId();
            occurrenceResolver.releaseOldMirrors(item);
            deallocatedIds = occurrenceResolver.onlyFuture(item, principalIds);
        }
        if (!deallocatedIds.isEmpty()) {
            allocationService.deallocate(new DeallocationCommand(
                    List.of(new AllocationTarget.Occurrences(deallocatedIds)), observation));
        }
        if (uniqueEventId != null) {
            // solicitud_item_asignacion tiene FK a ocurrencia: sus filas se borran antes que el evento.
            item.getAllocations().clear();
            itemRepository.flush();
            academicEventService.deleteUniqueEvent(uniqueEventId);
        }

        item.decide(RoomRequestStatus.CANCELLED, actor, reason, Instant.now());

        log.info("Pedido de aula cancelado: itemId={}, aulasLiberadas={}", itemId, deallocatedIds.size());
        return composer.composeItem(item);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AllowedClassroomDto> findAllowedClassrooms(Long itemId, String actor) {
        authorizeRead(itemId, actor);
        return candidateResolver.findAllowedClassrooms(itemId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CandidateBuildingDto> findCandidateBuildings(Long itemId, String actor) {
        authorizeRead(itemId, actor);
        return candidateResolver.findCandidateBuildings(itemId);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Derivación de solicitud de aula a otro edificio", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto derive(Long itemId, Long buildingId, String actor) {
        log.debug("Derivando pedido de aula: itemId={}, buildingId={}", itemId, buildingId);

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.DERIVED_TO_BUILDING);
        accessControl.authorize(item, actor, Action.DERIVE);

        BuildingResponseDto building = buildingService.findById(buildingId);
        if (!Boolean.TRUE.equals(building.active())) {
            throw new InvalidRoomRequestException("El edificio no está activo.");
        }
        if (userService.findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, buildingId).isEmpty()) {
            throw new InvalidRoomRequestException("El edificio no tiene un auxiliar áulico asignado.");
        }

        item.deriveTo(buildingId, actor, Instant.now());

        log.info("Pedido de aula derivado: itemId={}, buildingId={}", itemId, buildingId);
        return composer.composeItem(item);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Devolución de solicitud de aula", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto returnItem(Long itemId, String reason, String actor) {
        log.debug("Devolviendo pedido de aula desde su edificio: itemId={}", itemId);

        if (reason == null || reason.isBlank()) {
            throw new InvalidRoomRequestException("El motivo de devolución es obligatorio.");
        }

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.NEW);
        accessControl.authorize(item, actor, Action.RETURN);

        item.returnFromBuilding(reason);

        log.info("Pedido de aula devuelto: itemId={}", itemId);
        return composer.composeItem(item);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Retomado de solicitud de aula derivada", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto takeOver(Long itemId, String reason, String actor) {
        log.debug("Retomando pedido de aula derivado: itemId={}", itemId);

        if (reason == null || reason.isBlank()) {
            throw new InvalidRoomRequestException("El motivo para retomar el pedido es obligatorio.");
        }

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorize(item, actor, Action.TAKE_OVER);
        if (item.getStatus() == RoomRequestStatus.RESOLVED && !hasFutureDates(item)) {
            throw new InvalidRoomRequestException("El pedido no se puede retomar: ya no le quedan fechas futuras.");
        }

        Long buildingId = item.getDerivedBuildingId();
        long derivedAtMillis = item.getDerivedAt().toEpochMilli();
        String buildingName = buildingService.findById(buildingId).name();
        List<NotificationRecipient> recipients = userService
                .findByRoleForBuilding(SystemRole.AUXILIAR_AULICO, buildingId).stream()
                .map(user -> new NotificationRecipient(user.firstName() + " " + user.lastName(), user.email()))
                .toList();
        RoomRequestItemDetailDto before = composer.composeDetail(item);

        item.takeOverFromBuilding(reason);

        eventPublisher.publishEvent(takenOver(item, before, buildingId, buildingName, reason, actor));
        if (!recipients.isEmpty()) {
            sendTakenOverMail(itemId, buildingName, before, item.getStatus(), reason, recipients, derivedAtMillis);
        }

        log.info("Pedido de aula retomado por subsecretaría: itemId={}, buildingId={}", itemId, buildingId);
        return composer.composeItem(item);
    }

    private static RoomRequestItemTakenOver takenOver(RoomRequestItem item, RoomRequestItemDetailDto before,
                                                      Long buildingId, String buildingName, String reason, String actor) {
        RoomRequestItemResponseDto detail = before.item();
        String commissions = detail.commissions() == null ? "" : detail.commissions().stream()
                .map(CommissionResponseDto::courseCode).collect(Collectors.joining(", "));
        String subject = before.request().subject() == null ? null : before.request().subject().name();
        String eventLabel = Stream.of(subject, commissions).filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(" · "));
        Long from = detail.previousClassroom() != null ? detail.previousClassroom().id()
                : detail.currentClassrooms() == null ? null
                : detail.currentClassrooms().stream().findFirst().map(ClassroomOptionDto::id).orElse(null);
        Long to = detail.assignedClassrooms() == null ? null
                : detail.assignedClassrooms().stream().findFirst().map(AssignedClassroomDto::id).orElse(null);
        return new RoomRequestItemTakenOver(UUID.randomUUID().toString(), item.getId(), buildingId, buildingName,
                item.getStatus().name(), item.getRequest().getTeacherName(), reason, actor, Instant.now(),
                eventLabel.isEmpty() ? null : eventLabel, detail.date(), detail.startTime(), detail.endTime(), from, to);
    }

    private void sendTakenOverMail(Long itemId, String buildingName, RoomRequestItemDetailDto detail,
                                   RoomRequestStatus status, String reason, List<NotificationRecipient> recipients,
                                   long derivedAtMillis) {
        String subject = detail.request().subject() == null ? null : detail.request().subject().name();
        StringBuilder summary = new StringBuilder("Subsecretaría retomó el pedido #").append(itemId)
                .append(" de ").append(detail.request().teacherName());
        if (subject != null) {
            summary.append(" (").append(subject).append(")");
        }
        summary.append(", que estaba ").append(statusLabel(status)).append(" en ").append(buildingName)
                .append(". Ya no aparece en su bandeja.");
        Map<String, Object> model = new HashMap<>();
        model.put("edificio", buildingName);
        model.put("resumen", summary.toString());
        model.put("motivo", reason);
        notificationSender.send(new NotificationRequest(
                NotificationTemplate.ROOM_REQUEST_TAKEN_OVER, recipients, model,
                "room-request-item:" + itemId + ":TAKEN_OVER:" + derivedAtMillis));
    }

    private static String statusLabel(RoomRequestStatus status) {
        return switch (status) {
            case IN_EVALUATION -> "en evaluación";
            case NOTIFIED -> "notificado al docente";
            case RESOLVED -> "resuelto";
            default -> status.name();
        };
    }

    @Override
    @Transactional
    @AuditOperation(value = "Notificación de solicitud de aula", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto notify(Long itemId, String actor) {
        log.debug("Notificando pedido de aula: itemId={}", itemId);

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        if (item.getStatus() == RoomRequestStatus.NOTIFIED || item.getStatus() == RoomRequestStatus.RESOLVED) {
            log.debug("Pedido ya notificado, devuelve el estado actual sin resellar: itemId={}", itemId);
            return composer.composeItem(item);
        }

        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.NOTIFIED);
        accessControl.authorize(item, actor, Action.NOTIFY);
        if (item.getAllocations().isEmpty()) {
            throw new InvalidRoomRequestException("El pedido no tiene ninguna aula asignada.");
        }

        Instant now = Instant.now();
        item.notifyTeacher(actor, now, deadlineCalculator.calculate(now, eventStart(item)));

        // El mail sale después del commit (RoomRequestNotifiedMailListener): un fallo al enviarlo no revierte el estado.
        eventPublisher.publishEvent(new RoomRequestItemNotified(itemId, item.getNotificationRound(), actor));

        log.info("Pedido de aula notificado: itemId={}, ronda={}", itemId, item.getNotificationRound());
        return composer.composeItem(item);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Confirmación de aceptación de solicitud de aula", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto confirm(Long itemId, String actor) {
        log.debug("Confirmando aceptación de pedido de aula: itemId={}", itemId);

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        transitionValidator.validateTransition(item.getStatus(), RoomRequestStatus.RESOLVED);
        accessControl.authorize(item, actor, Action.CONFIRM);

        Instant now = Instant.now();
        item.accept(actor, now);
        eventPublisher.publishEvent(new RoomRequestItemAccepted(itemId, actor, now));

        log.info("Aceptación de pedido de aula confirmada: itemId={}", itemId);
        return composer.composeItem(item);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Reapertura de solicitud de aula", subject = "RoomRequestItem")
    public RoomRequestItemResponseDto reopen(Long itemId, String reason, String actor) {
        log.debug("Reabriendo pedido de aula: itemId={}", itemId);

        if (reason == null || reason.isBlank()) {
            throw new InvalidRoomRequestException("El motivo de reapertura es obligatorio.");
        }

        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
        if (item.getStatus() != RoomRequestStatus.NOTIFIED && item.getStatus() != RoomRequestStatus.RESOLVED) {
            throw new InvalidRoomRequestTransitionException(item.getStatus(), RoomRequestStatus.IN_EVALUATION);
        }
        accessControl.authorize(item, actor, Action.REOPEN);
        if (item.getStatus() == RoomRequestStatus.RESOLVED && !hasFutureDates(item)) {
            throw new InvalidRoomRequestException("El pedido no se puede reabrir: ya no le quedan fechas futuras.");
        }

        RoomRequestStatus previous = item.getStatus();
        ReversionDto reversion = null;
        if (previous == RoomRequestStatus.NOTIFIED
                && RoomRequestOriginalRestorer.hasOriginalClassroom(item.getRequest().getType())) {
            RoomRequestOriginalRestorer.Restoration restoration = originalRestorer.restore(item,
                    "Reapertura de pedido de aula #" + itemId + ": vuelve al aula original", false);
            item.moveToOriginal(restoration.restored());
            item.moveMirrors(restoration.swappedMirrors());
            reversion = originalRestorer.toReversion(item, restoration);
        }
        Instant now = Instant.now();
        item.reopen(reason, actor, now);
        if (previous == RoomRequestStatus.NOTIFIED) {
            item.markReopenedFromNotified(LocalDate.now(AcceptanceDeadlineCalculator.ZONE));
        }
        eventPublisher.publishEvent(new RoomRequestItemReopened(itemId, previous, reason, actor, now));

        log.info("Pedido de aula reabierto: itemId={}, desde={}", itemId, previous);
        RoomRequestItemResponseDto response = composer.composeItem(item);
        return reversion == null ? response : RoomRequestItemResponseDto.withReversion(response, reversion);
    }

    private void authorizeRead(Long itemId, String actor) {
        RoomRequestItem item = itemRepository.findWithRequestById(itemId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoomRequestItem", itemId));
        accessControl.authorizeRead(item, actor);
    }

    private boolean hasFutureDates(RoomRequestItem item) {
        if (item.getRequest().getType() == RoomRequestType.REGULAR_ROOM_CHANGE) {
            return occurrenceResolver.nextClassDate(item).isPresent();
        }
        return item.getDate() != null && !item.getDate().isBefore(LocalDate.now(AcceptanceDeadlineCalculator.ZONE));
    }

    /** Inicio del evento en hora local; para un cambio regular, el de la próxima clase. Nulo si no hay. */
    private LocalDateTime eventStart(RoomRequestItem item) {
        if (item.getStartTime() == null) {
            return null;
        }
        LocalDate date = item.getRequest().getType() == RoomRequestType.REGULAR_ROOM_CHANGE
                ? occurrenceResolver.nextClassDate(item).orElse(null)
                : item.getDate();
        return date == null ? null : date.atTime(item.getStartTime());
    }
}
