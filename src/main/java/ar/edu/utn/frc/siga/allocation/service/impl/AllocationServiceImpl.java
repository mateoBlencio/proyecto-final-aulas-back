package ar.edu.utn.frc.siga.allocation.service.impl;

import ar.edu.utn.frc.siga.allocation.dto.response.AllocationGroupDto;
import ar.edu.utn.frc.siga.allocation.dto.response.ClassroomWithdrawalResultDto;
import ar.edu.utn.frc.siga.allocation.exception.MirrorConsolidationNotPossibleException;
import ar.edu.utn.frc.siga.allocation.dto.response.AllocationResponseDto;
import ar.edu.utn.frc.siga.allocation.dto.response.AllocationSiblingDto;
import ar.edu.utn.frc.siga.allocation.dto.response.AllocationLastRevisionDto;
import ar.edu.utn.frc.siga.allocation.dto.response.DeallocatedOccurrenceDto;
import ar.edu.utn.frc.siga.allocation.dto.response.ReleasedOccurrenceDto;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException;
import ar.edu.utn.frc.siga.allocation.exception.ReallocationObservationRequiredException;
import ar.edu.utn.frc.siga.allocation.mapper.AllocationComposer;
import ar.edu.utn.frc.siga.allocation.model.Allocation;
import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.allocation.repository.AllocationRepository;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.allocation.service.command.DeallocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.ClassroomWithdrawalCommand;
import ar.edu.utn.frc.siga.allocation.service.command.MirrorScope;
import ar.edu.utn.frc.siga.allocation.service.command.ReleaseCommand;
import ar.edu.utn.frc.siga.allocation.service.command.RestoreCommand;
import ar.edu.utn.frc.siga.allocation.service.command.RestoreResult;
import ar.edu.utn.frc.siga.allocation.service.command.SysacadDirectChangeCommand;
import ar.edu.utn.frc.siga.allocation.service.command.SysacadDirectChangeResult;
import ar.edu.utn.frc.siga.allocation.dto.response.EventOverlapDto;
import ar.edu.utn.frc.siga.allocation.dto.response.OccurrenceConflictDto;
import ar.edu.utn.frc.siga.allocation.model.ClassroomMovements.Change;
import ar.edu.utn.frc.siga.allocation.validator.OverlapReview;
import ar.edu.utn.frc.siga.events.model.OccurrenceStatus;
import ar.edu.utn.frc.siga.events.model.ReleaseReason;
import ar.edu.utn.frc.siga.events.service.command.OccurrenceRelease;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.audit.AuditLabels;
import ar.edu.utn.frc.siga.audit.AuditOperations;
import ar.edu.utn.frc.siga.audit.service.RevisionReader;
import ar.edu.utn.frc.siga.common.util.Plurals;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.allocation.exception.SuspendedEventAllocationException;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.validator.AllocationValidator;
import ar.edu.utn.frc.siga.allocation.validator.AllocationCandidate;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.util.Finder;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AllocationServiceImpl implements AllocationService {

    private final AllocationRepository allocationRepository;
    private final OccurrenceService occurrenceService;
    private final AcademicEventService academicEventService;
    private final AllocationComposer composer;
    private final AllocationValidator validator;
    private final AllocationTargetResolver targetResolver;
    private final AllocationWriter writer;
    private final ClassroomService classroomService;
    private final BuildingScopeResolver buildingScopeResolver;
    private final ClassroomAllocationLock classroomLock;
    private final RevisionReader revisionReader;
    private final OccurrenceBoardCache boardCache;
    private final MirrorConsolidator mirrorConsolidator;

    @Override
    @Transactional(readOnly = true)
    public AllocationResponseDto findById(Long allocationId) {
        AllocationResponseDto dto = composer.compose(findAllocation(allocationId));
        BuildingScope scope = buildingScopeResolver.scopeFor(Permission.ALLOCATION_READ);
        if (dto.classroom() != null && !scope.allows(dto.classroom().buildingId())) {
            throw ResourceNotFoundException.of("Allocation", allocationId);
        }
        return withVisibleSiblings(dto, scope);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Long> findClassroomIdByOccurrence(Long occurrenceId) {
        return allocationRepository.findByOccurrenceId(occurrenceId).map(Allocation::getClassroomId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AllocationResponseDto> findByDate(LocalDate date) {
        List<Long> occurrenceIds = occurrenceService.findSlotsByDate(date).stream()
                .map(OccurrenceSlotDto::occurrenceId).toList();
        BuildingScope scope = buildingScopeResolver.scopeFor(Permission.ALLOCATION_READ);
        return composer.composeAll(allocationRepository.findByOccurrenceIdIn(occurrenceIds)).stream()
                .filter(dto -> dto.classroom() == null || scope.allows(dto.classroom().buildingId()))
                .map(dto -> withVisibleSiblings(dto, scope))
                .toList();
    }

    private static AllocationResponseDto withVisibleSiblings(AllocationResponseDto dto, BuildingScope scope) {
        AllocationGroupDto group = dto.group();
        if (group == null) {
            return dto;
        }
        List<AllocationSiblingDto> visible = group.siblings().stream()
                .filter(s -> scope.allows(s.buildingId()))
                .toList();
        return new AllocationResponseDto(dto.id(), dto.source(), dto.createdAt(), dto.observation(),
                dto.occurrence(), dto.event(), dto.classroom(), group.withSiblings(visible));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AllocationResponseDto> findByOccurrenceIds(Collection<Long> occurrenceIds) {
        if (occurrenceIds.isEmpty()) {
            return List.of();
        }
        return composer.composeAll(allocationRepository.findByOccurrenceIdIn(occurrenceIds));
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventOverlapDto> findOverlaps(List<AllocationItem> items) {
        Map<OccurrenceSlotDto, Long> classroomByOccurrence =
                targetResolver.resolveClassroomByOccurrence(items, LocalDate.now(), false).classroomByOccurrence();
        Map<Long, Long> eventByOccurrence = classroomByOccurrence.keySet().stream()
                .collect(Collectors.toMap(OccurrenceSlotDto::occurrenceId, OccurrenceSlotDto::eventId));
        List<AllocationCandidate> candidates = classroomByOccurrence.entrySet().stream()
                .map(e -> new AllocationCandidate(e.getKey(), e.getValue()))
                .toList();
        Map<List<Object>, EventOverlapDto> firstByPair = new LinkedHashMap<>();
        validator.strictConflicts(candidates).stream()
                .sorted(Comparator.comparing(OccurrenceConflictDto::date))
                .map(c -> new EventOverlapDto(eventByOccurrence.get(c.occurrenceId()), c.classroomId(),
                        c.conflictingEventId(), c.conflictingAllocationId() == null, c.date()))
                .forEach(o -> firstByPair.putIfAbsent(List.of(o.eventId(), o.otherEventId(), o.otherInBatch()), o));
        return List.copyOf(firstByPair.values());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Long> findClassroomIdsByOccurrences(Collection<Long> occurrenceIds) {
        if (occurrenceIds.isEmpty()) {
            return Map.of();
        }
        return allocationRepository.findByOccurrenceIdIn(occurrenceIds).stream()
                .collect(Collectors.toMap(Allocation::getOccurrenceId, Allocation::getClassroomId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AllocationLastRevisionDto> findLastRevision(Long occurrenceId) {
        return revisionReader.readLatest(Allocation.class, "occurrenceId", occurrenceId)
                .map(revision -> new AllocationLastRevisionDto(revision.user(), revision.operationId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<OccurrenceSlotDto> resolveOccurrences(AllocationTarget target) {
        return targetResolver.resolveAll(List.of(target), LocalDate.now());
    }

    @Override
    @Transactional
    @AuditOperation(value = "Asignación de aulas", subject = "Allocation")
    public List<AllocationResponseDto> allocate(AllocationCommand command) {
        AllocationTargetResolver.ResolvedAssignments resolved = resolve(command, reassignsDeactivationReleases(command));
        Map<OccurrenceSlotDto, Long> classroomByOccurrence = resolved.classroomByOccurrence();
        lockAndValidate(command, classroomByOccurrence);
        describeAllocation(command.source(), false, resolved.skippedReleased().size());
        requestRoomForReactivated(resolved);
        List<Allocation> saved = writer.create(classroomByOccurrence, command.observation(), command.source());
        log.info("Asignación creada: source={}, count={}", command.source(), saved.size());
        return composer.composeAll(saved);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Reasignación de aulas", subject = "Allocation")
    public List<AllocationResponseDto> reallocate(AllocationCommand command) {
        AllocationTargetResolver.ResolvedAssignments resolved = resolve(command, reassignsDeactivationReleases(command));
        Map<OccurrenceSlotDto, Long> classroomByOccurrence = resolved.classroomByOccurrence();
        if (!command.currentScopeAuthorized()) {
            Map<Long, Long> current = currentClassroomByOccurrence(List.copyOf(classroomByOccurrence.keySet()));
            requireAccessToClassrooms(Set.copyOf(current.values()));
        }
        lockAndValidate(command, classroomByOccurrence);
        describeAllocation(command.source(), true, resolved.skippedReleased().size());
        requestRoomForReactivated(resolved);
        List<Allocation> saved = writer.upsert(classroomByOccurrence, command.observation(), command.source());
        log.info("Asignación actualizada: source={}, count={}", command.source(), saved.size());
        return composer.composeAll(saved);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Reasignación de aulas", subject = "Allocation")
    public List<AllocationResponseDto> reallocateExisting(AllocationCommand command) {
        AllocationTargetResolver.ResolvedAssignments resolved = resolve(command, false);
        Map<OccurrenceSlotDto, Long> classroomByOccurrence = resolved.classroomByOccurrence();
        Map<Long, Long> current = requirePreviousAllocation(classroomByOccurrence.keySet());
        requireAccessToClassrooms(Set.copyOf(current.values()));
        boolean classroomChanges = classroomByOccurrence.entrySet().stream()
                .anyMatch(e -> !e.getValue().equals(current.get(e.getKey().occurrenceId())));
        if (classroomChanges && (command.observation() == null || command.observation().isBlank())) {
            throw new ReallocationObservationRequiredException();
        }
        lockAndValidate(command, classroomByOccurrence);
        describeAllocation(command.source(), true, resolved.skippedReleased().size());
        List<Allocation> saved = writer.upsert(classroomByOccurrence, command.observation(), command.source());
        log.info("Asignación actualizada: source={}, count={}", command.source(), saved.size());
        return composer.composeAll(saved);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Liberación de aulas", subject = "Allocation")
    public List<DeallocatedOccurrenceDto> deallocate(DeallocationCommand command) {
        List<OccurrenceSlotDto> occurrences = targetResolver.resolveAll(command.targets(), null);
        occurrences.forEach(validator::validateNotPast);
        requireAccessToCurrentClassrooms(occurrences);

        List<AllocationWriter.DeallocatedOccurrence> deallocated = writer.delete(occurrences, command.observation());
        log.info("Asignación liberada: count={}", deallocated.size());
        return deallocated.stream()
                .map(d -> new DeallocatedOccurrenceDto(d.occurrenceId(), d.classroomId()))
                .toList();
    }

    @Override
    @Transactional
    @AuditOperation(value = "Liberación de aulas", subject = "Occurrence")
    public List<ReleasedOccurrenceDto> release(ReleaseCommand command) {
        List<OccurrenceSlotDto> resolved = targetResolver.resolveAll(command.targets(), LocalDate.now());
        AuditOperations.describe("Liberación de aulas (" + AuditLabels.constant(command.reason()) + ")");
        if (command.mirrorScope() == MirrorScope.ONLY_SELECTED) {
            return releaseOnlySelected(command, resolved);
        }
        List<OccurrenceSlotDto> occurrences = withActiveMirrors(resolved);
        occurrences.forEach(validator::validateNotPast);

        Map<Long, Long> classroomByOccurrence = currentClassroomByOccurrence(occurrences);
        requireAccessToOwningBuildings(occurrences, classroomByOccurrence);
        return releaseAll(occurrences, classroomByOccurrence, command);
    }

    private List<ReleasedOccurrenceDto> releaseAll(List<OccurrenceSlotDto> occurrences,
            Map<Long, Long> classroomByOccurrence, ReleaseCommand command) {
        writer.delete(occurrences, command.note());
        boardCache.invalidate();
        occurrenceService.release(
                occurrences.stream()
                        .map(o -> new OccurrenceRelease(o.occurrenceId(),
                                classroomByOccurrence.getOrDefault(o.occurrenceId(), o.previousClassroomId())))
                        .toList(),
                command.reason(), command.note());
        log.info("Ocurrencias liberadas: reason={}, count={}", command.reason(), occurrences.size());
        return occurrences.stream()
                .map(o -> new ReleasedOccurrenceDto(o.occurrenceId(), o.eventId(), o.date(),
                        classroomByOccurrence.get(o.occurrenceId()), command.reason()))
                .toList();
    }

    /**
     * Libera solo lo seleccionado. Una principal seleccionada que tiene un espejo asignado sin seleccionar no
     * se libera: pasa al aula de ese espejo y el espejo queda retirado.
     */
    private List<ReleasedOccurrenceDto> releaseOnlySelected(ReleaseCommand command, List<OccurrenceSlotDto> resolved) {
        Map<Long, OccurrenceSlotDto> selectedById = new LinkedHashMap<>();
        resolved.stream()
                .filter(o -> o.releaseReason() != ReleaseReason.MIRROR_RETIRED)
                .forEach(o -> selectedById.putIfAbsent(o.occurrenceId(), o));
        List<OccurrenceSlotDto> selected = List.copyOf(selectedById.values());
        selected.forEach(validator::validateNotPast);

        List<OccurrenceSlotDto> principals = selected.stream()
                .filter(o -> o.mirrorOfOccurrenceId() == null)
                .filter(o -> o.status() != OccurrenceStatus.ROOM_RELEASED)
                .toList();
        MirrorConsolidator.Plan plan = mirrorConsolidator.plan(principals, selectedById.keySet());
        Set<Long> consolidatedIds = plan.consolidations().stream()
                .map(c -> c.principal().occurrenceId())
                .collect(Collectors.toSet());

        List<OccurrenceSlotDto> toRelease = withActiveMirrors(selected.stream()
                .filter(o -> !consolidatedIds.contains(o.occurrenceId()))
                .toList());
        Map<Long, Long> classroomByOccurrence = currentClassroomByOccurrence(toRelease);
        requireAccessToOwningBuildings(toRelease, classroomByOccurrence);
        requireAccessToClassrooms(plan.consolidations().stream()
                .flatMap(c -> java.util.stream.Stream.of(c.fromClassroomId(), c.toClassroomId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        if (!plan.blocked().isEmpty()) {
            throw new MirrorConsolidationNotPossibleException(plan.blocked().stream()
                    .map(OccurrenceSlotDto::date).distinct().sorted().toList());
        }

        List<ReleasedOccurrenceDto> released = new ArrayList<>(
                toRelease.isEmpty() ? List.of() : releaseAll(toRelease, classroomByOccurrence, command));
        mirrorConsolidator.apply(plan.consolidations(), partialReleaseNote(command));
        plan.consolidations().forEach(c -> released.add(new ReleasedOccurrenceDto(c.principal().occurrenceId(),
                c.principal().eventId(), c.principal().date(), c.fromClassroomId(), command.reason(),
                c.toClassroomId())));
        log.info("Liberación parcial: liberadas={}, consolidadas={}", toRelease.size(), plan.consolidations().size());
        return released;
    }

    private static String partialReleaseNote(ReleaseCommand command) {
        String note = "Liberación parcial (" + AuditLabels.constant(command.reason()) + ")"
                + (command.note() == null || command.note().isBlank() ? "" : ": " + command.note());
        return MirrorConsolidator.truncate(note);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Retiro de aula", subject = "Allocation")
    public ClassroomWithdrawalResultDto withdrawClassroom(ClassroomWithdrawalCommand command) {
        Long classroomId = command.classroomId();
        LocalDate from = command.from() == null ? LocalDate.now() : command.from();
        ClassroomResponseDto classroom = requireAccessToClassrooms(Set.of(classroomId)).stream()
                .findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("Classroom", classroomId));

        List<Long> occurrenceIds = allocationRepository.findByClassroomIdInFromDate(Set.of(classroomId), from).stream()
                .map(Allocation::getOccurrenceId)
                .toList();
        List<OccurrenceSlotDto> inClassroom = occurrenceIds.isEmpty() ? List.of()
                : occurrenceService.findSlots(occurrenceIds).stream()
                        .filter(o -> !o.isPast())
                        .filter(o -> o.status() != OccurrenceStatus.ROOM_RELEASED)
                        .toList();
        List<OccurrenceSlotDto> principals = inClassroom.stream().filter(o -> o.mirrorOfOccurrenceId() == null).toList();
        List<OccurrenceSlotDto> mirrors = inClassroom.stream().filter(o -> o.mirrorOfOccurrenceId() != null).toList();

        MirrorConsolidator.Plan plan = mirrorConsolidator.plan(principals, Set.of());
        requireAccessToClassrooms(plan.consolidations().stream()
                .map(MirrorConsolidator.Consolidation::toClassroomId)
                .collect(Collectors.toSet()));

        String note = MirrorConsolidator.truncate("Retiro del aula " + classroom.roomNumber() + " ("
                + classroom.buildingName() + ")"
                + (command.note() == null || command.note().isBlank() ? "" : ": " + command.note()));
        classroomLock.lock(Set.of(classroomId));
        mirrorConsolidator.apply(plan.consolidations(), note);
        if (!mirrors.isEmpty()) {
            writer.delete(mirrors, note);
            occurrenceService.release(
                    mirrors.stream().map(m -> new OccurrenceRelease(m.occurrenceId(), classroomId)).toList(),
                    ReleaseReason.MIRROR_RETIRED, note);
        }

        ClassroomWithdrawalResultDto result = new ClassroomWithdrawalResultDto(
                plan.consolidations().stream()
                        .map(c -> new ClassroomWithdrawalResultDto.Consolidated(c.principal().occurrenceId(),
                                c.principal().eventId(), c.principal().date(), c.fromClassroomId(), c.toClassroomId()))
                        .toList(),
                mirrors.stream()
                        .map(m -> new ClassroomWithdrawalResultDto.MirrorRetired(m.occurrenceId(), m.eventId(),
                                m.date(), m.mirrorOfOccurrenceId()))
                        .toList(),
                plan.withoutAlternative().stream()
                        .map(o -> new ClassroomWithdrawalResultDto.WithoutAlternative(o.occurrenceId(), o.eventId(),
                                o.date()))
                        .toList());
        AuditOperations.describe("Retiro de aula ("
                + Plurals.count(result.consolidated().size(), "clase consolidada", "clases consolidadas") + ", "
                + Plurals.count(result.mirrorsRetired().size(), "espejo retirado", "espejos retirados") + ", "
                + result.withoutAlternative().size() + " sin alternativa)");
        log.info("Retiro de aula: aula={}, consolidadas={}, espejosRetirados={}, sinAlternativa={}", classroomId,
                result.consolidated().size(), result.mirrorsRetired().size(), result.withoutAlternative().size());
        return result;
    }

    @Override
    @Transactional
    @AuditOperation(value = "Reversión de liberación de aulas", subject = "Occurrence")
    public List<Long> cancelRelease(DeallocationCommand command) {
        List<OccurrenceSlotDto> released = withActiveMirrors(targetResolver.resolveAll(command.targets(), LocalDate.now()))
                .stream()
                .filter(o -> o.status() == OccurrenceStatus.ROOM_RELEASED)
                .toList();
        requireAccessToOwningBuildings(released, currentClassroomByOccurrence(released));

        List<Long> ids = released.stream().map(OccurrenceSlotDto::occurrenceId).toList();
        occurrenceService.requestRoom(ids);
        boardCache.invalidate();
        log.info("Liberación revertida: count={}", ids.size());
        return ids;
    }

    private List<OccurrenceSlotDto> withActiveMirrors(List<OccurrenceSlotDto> resolved) {
        Map<Long, OccurrenceSlotDto> byId = new LinkedHashMap<>();
        resolved.forEach(o -> byId.put(o.occurrenceId(), o));
        occurrenceService.findMirrors(byId.keySet()).forEach(o -> byId.putIfAbsent(o.occurrenceId(), o));
        return byId.values().stream()
                .filter(o -> o.releaseReason() != ReleaseReason.MIRROR_RETIRED)
                .toList();
    }

    @Override
    @Transactional
    @AuditOperation(value = "Sincronización de asignaciones desde SysAcad", subject = "Allocation")
    public int syncFromSysacad(List<AllocationItem> items, Set<Long> eventIdsToUpdate) {
        AllocationCommand command = new AllocationCommand(items, null, AllocationSource.SYSACAD);
        Map<OccurrenceSlotDto, Long> classroomByOccurrence = resolve(command, false).classroomByOccurrence();
        lockAndValidate(command, classroomByOccurrence);
        Map<OccurrenceSlotDto, Long> withoutConflicts = skipSysacadConflicts(classroomByOccurrence, eventIdsToUpdate);
        int affected = writer.syncFromSysacad(withoutConflicts, eventIdsToUpdate);
        log.info("Sync de SysAcad: asignaciones afectadas={}", affected);
        return affected;
    }

    /** Saca del mapa las ocurrencias que el sync escribiría y que chocan con otra asignación o entre sí. */
    private Map<OccurrenceSlotDto, Long> skipSysacadConflicts(Map<OccurrenceSlotDto, Long> classroomByOccurrence,
            Set<Long> eventIdsToUpdate) {
        Map<OccurrenceSlotDto, Long> writable = writer.writableFromSysacad(classroomByOccurrence, eventIdsToUpdate);
        List<AllocationCandidate> candidates = writable.entrySet().stream()
                .map(e -> new AllocationCandidate(e.getKey(), e.getValue()))
                .toList();
        List<OccurrenceConflictDto> conflicts = validator.strictConflicts(candidates);
        if (conflicts.isEmpty()) {
            return classroomByOccurrence;
        }
        Set<Long> conflictingIds = new HashSet<>();
        for (OccurrenceConflictDto conflict : conflicts) {
            if (conflictingIds.add(conflict.occurrenceId())) {
                log.warn("Sync de SysAcad: la ocurrencia {} no se asigna al aula {}: choca con el evento {}",
                        conflict.occurrenceId(), conflict.classroomId(), conflict.conflictingEventId());
            }
        }
        Map<OccurrenceSlotDto, Long> remaining = new LinkedHashMap<>(classroomByOccurrence);
        remaining.keySet().removeIf(o -> conflictingIds.contains(o.occurrenceId()));
        return remaining;
    }

    @Override
    @Transactional
    @AuditOperation(value = "Cambio directo en SysAcad", subject = "Allocation")
    public SysacadDirectChangeResult applySysacadDirectChange(SysacadDirectChangeCommand command) {
        List<OccurrenceSlotDto> futureClasses = occurrenceService
                .findSlotsByEvents(command.eventIds(), LocalDate.now()).stream()
                .filter(o -> !o.isPast())
                .filter(o -> o.mirrorOfOccurrenceId() == null)
                .filter(o -> o.status() != OccurrenceStatus.ROOM_RELEASED)
                .toList();
        if (futureClasses.isEmpty()) {
            return new SysacadDirectChangeResult.Applied(List.of());
        }
        if (command.classroomId() == null) {
            List<Change> changes = writer.removeFromSysacad(futureClasses, command.reason(), command.actor());
            AuditOperations.describe("Cambio directo en SysAcad, clases sin aula" + reasonSuffix(command));
            log.info("Cambio directo de SysAcad sin aula: clases={}", changes.size());
            return new SysacadDirectChangeResult.Applied(changes);
        }

        Map<OccurrenceSlotDto, Long> classroomByOccurrence = futureClasses.stream()
                .collect(Collectors.toMap(o -> o, o -> command.classroomId(), (a, b) -> a, LinkedHashMap::new));
        Set<Long> classroomIds = Set.of(command.classroomId());
        classroomLock.lock(classroomIds);
        requireAccessToClassrooms(classroomIds);
        validator.validateClassroomsAvailable(classroomIds);
        List<AllocationCandidate> candidates = classroomByOccurrence.keySet().stream()
                .map(o -> new AllocationCandidate(o, command.classroomId()))
                .toList();
        if (command.applyManualRules()) {
            validator.validateManualOverlap(candidates, command.reason());
        } else {
            OverlapReview review = validator.reviewManualOverlaps(candidates);
            if (!review.blocking().isEmpty()) {
                List<Long> occupied = review.blocking().stream().map(OccurrenceConflictDto::occurrenceId).distinct()
                        .toList();
                return new SysacadDirectChangeResult.Occupied(occupied);
            }
        }

        List<Change> changes = writer.overwriteFromSysacad(classroomByOccurrence, command.reason(), command.actor());
        AuditOperations.describe("Cambio directo en SysAcad" + reasonSuffix(command));
        log.info("Cambio directo de SysAcad aplicado: clases={}", changes.size());
        return new SysacadDirectChangeResult.Applied(changes);
    }

    @Override
    @Transactional
    public void revalidateRescheduled(Collection<Long> occurrenceIds, String observation) {
        List<Allocation> allocations = allocationRepository.findByOccurrenceIdIn(occurrenceIds);
        if (allocations.isEmpty()) {
            return;
        }
        // El auto-flush de JPA ya refleja la fecha y el horario nuevos en los slots.
        Map<Long, Long> classroomByOccurrence = allocations.stream()
                .collect(Collectors.toMap(Allocation::getOccurrenceId, Allocation::getClassroomId));
        List<AllocationCandidate> candidates = occurrenceService.findSlots(classroomByOccurrence.keySet()).stream()
                .map(slot -> new AllocationCandidate(slot, classroomByOccurrence.get(slot.occurrenceId())))
                .toList();

        classroomLock.lock(Set.copyOf(classroomByOccurrence.values()));
        requireAccessToClassrooms(Set.copyOf(classroomByOccurrence.values()));
        validator.validateNoSiblingRoomClash(candidates);
        validator.validateManualOverlap(candidates, observation);

        Set<Long> toleratedOccurrenceIds = validator.reviewManualOverlaps(candidates).tolerated().stream()
                .map(OccurrenceConflictDto::occurrenceId)
                .collect(Collectors.toSet());
        allocations.stream()
                .filter(a -> toleratedOccurrenceIds.contains(a.getOccurrenceId()))
                .forEach(a -> a.setObservation(observation));
        boardCache.invalidate();
        log.info("Asignaciones revalidadas tras reprogramar: ocurrencias={}, toleradas={}",
                classroomByOccurrence.size(), toleratedOccurrenceIds.size());
    }

    @Override
    @Transactional
    @AuditOperation(value = "Restauración de aulas originales", subject = "Allocation")
    public RestoreResult restoreClassrooms(RestoreCommand command) {
        Map<Long, RestoreCommand.RestoreItem> itemByOccurrence = new LinkedHashMap<>();
        command.items().forEach(item -> itemByOccurrence.putIfAbsent(item.occurrenceId(), item));
        List<OccurrenceSlotDto> occurrences = itemByOccurrence.isEmpty() ? List.of()
                : occurrenceService.findSlots(List.copyOf(itemByOccurrence.keySet())).stream()
                        .filter(o -> !o.isPast())
                        .filter(o -> o.mirrorOfOccurrenceId() == null)
                        .filter(o -> o.status() != OccurrenceStatus.ROOM_RELEASED)
                        .toList();
        if (occurrences.isEmpty()) {
            return new RestoreResult(List.of(), List.of(), List.of(), Map.of());
        }

        // Si un espejo del principal ocupa el aula original, intercambian: el espejo toma el aula que el principal deja.
        Map<Long, OccurrenceSlotDto> mirrorById = occurrenceService
                .findMirrors(occurrences.stream().map(OccurrenceSlotDto::occurrenceId).toList()).stream()
                .filter(o -> !o.isPast())
                .filter(o -> o.status() != OccurrenceStatus.ROOM_RELEASED)
                .collect(Collectors.toMap(OccurrenceSlotDto::occurrenceId, o -> o));
        Map<Long, Allocation> currentByOccurrence = new LinkedHashMap<>();
        List<Long> involvedIds = new ArrayList<>(itemByOccurrence.keySet());
        involvedIds.addAll(mirrorById.keySet());
        allocationRepository.findByOccurrenceIdIn(involvedIds)
                .forEach(a -> currentByOccurrence.put(a.getOccurrenceId(), a));
        Map<Long, Long> principalByMirror = new LinkedHashMap<>();
        Map<Long, Long> swapClassroomByMirror = new LinkedHashMap<>();
        for (OccurrenceSlotDto occurrence : occurrences) {
            Allocation principal = currentByOccurrence.get(occurrence.occurrenceId());
            Long original = itemByOccurrence.get(occurrence.occurrenceId()).classroomId();
            if (principal == null || principal.getClassroomId().equals(original)) {
                continue;
            }
            for (OccurrenceSlotDto mirror : mirrorById.values()) {
                Allocation mirrorAllocation = currentByOccurrence.get(mirror.occurrenceId());
                if (occurrence.occurrenceId().equals(mirror.mirrorOfOccurrenceId()) && mirrorAllocation != null
                        && mirrorAllocation.getClassroomId().equals(original)) {
                    principalByMirror.put(mirror.occurrenceId(), occurrence.occurrenceId());
                    swapClassroomByMirror.put(mirror.occurrenceId(), principal.getClassroomId());
                }
            }
        }

        Set<Long> classroomIds = occurrences.stream()
                .map(o -> itemByOccurrence.get(o.occurrenceId()).classroomId())
                .collect(Collectors.toSet());
        Set<Long> lockIds = new HashSet<>(classroomIds);
        lockIds.addAll(swapClassroomByMirror.values());
        classroomLock.lock(lockIds);
        Set<Long> availableIds = classroomService.findByIds(classroomIds).stream()
                .map(ClassroomResponseDto::id).collect(Collectors.toSet());

        List<Long> deactivated = new ArrayList<>();
        List<AllocationCandidate> candidates = new ArrayList<>();
        for (OccurrenceSlotDto occurrence : occurrences) {
            Long classroomId = itemByOccurrence.get(occurrence.occurrenceId()).classroomId();
            if (availableIds.contains(classroomId)) {
                candidates.add(new AllocationCandidate(occurrence, classroomId));
            } else {
                deactivated.add(occurrence.occurrenceId());
            }
        }
        Set<Long> candidatePrincipalIds = candidates.stream().map(c -> c.occurrence().occurrenceId())
                .collect(Collectors.toSet());
        principalByMirror.entrySet().removeIf(e -> !candidatePrincipalIds.contains(e.getValue()));
        principalByMirror.keySet().forEach(mirrorId -> candidates.add(
                new AllocationCandidate(mirrorById.get(mirrorId), swapClassroomByMirror.get(mirrorId))));

        Set<Long> occupiedIds = new HashSet<>();
        List<OccurrenceConflictDto> occupied = validator.reviewManualOverlaps(candidates).blocking().stream()
                .filter(conflict -> occupiedIds.add(conflict.occurrenceId()))
                .toList();
        principalByMirror.forEach((mirrorId, principalId) -> {
            if (occupiedIds.contains(mirrorId) || occupiedIds.contains(principalId)) {
                occupiedIds.add(mirrorId);
                occupiedIds.add(principalId);
            }
        });

        if (command.allOrNothing() && !occupied.isEmpty()) {
            return new RestoreResult(List.of(), occupied, deactivated, Map.of());
        }

        Map<AllocationSource, Map<OccurrenceSlotDto, Long>> bySource = new LinkedHashMap<>();
        List<Long> restored = new ArrayList<>();
        Map<Long, Long> swappedMirrors = new LinkedHashMap<>();
        for (AllocationCandidate candidate : candidates) {
            Long occurrenceId = candidate.occurrence().occurrenceId();
            if (occupiedIds.contains(occurrenceId)) {
                continue;
            }
            RestoreCommand.RestoreItem item = itemByOccurrence.get(occurrenceId);
            AllocationSource source;
            if (item != null) {
                source = item.source();
                restored.add(occurrenceId);
            } else {
                source = currentByOccurrence.get(occurrenceId).getSource();
                swappedMirrors.put(occurrenceId, candidate.classroomId());
            }
            bySource.computeIfAbsent(source, s -> new LinkedHashMap<>())
                    .put(candidate.occurrence(), candidate.classroomId());
        }
        bySource.forEach((source, classroomByOccurrence) ->
                writer.restore(classroomByOccurrence, command.observation(), source));
        if (!occupied.isEmpty()) {
            AuditOperations.describe("Restauración de aulas originales ("
                    + Plurals.count(occupied.size(), "fecha ocupada", "fechas ocupadas") + ")");
        }
        log.info("Aulas originales restauradas: restauradas={}, ocupadas={}, desactivadas={}, espejosIntercambiados={}",
                restored.size(), occupied.size(), deactivated.size(), swappedMirrors.size());
        return new RestoreResult(restored, occupied, deactivated, swappedMirrors);
    }

    private static String reasonSuffix(SysacadDirectChangeCommand command) {
        return command.applyManualRules() ? " (motivo: " + command.reason() + ")" : "";
    }

    private void describeAllocation(AllocationSource source, boolean reallocation, int skippedReleased) {
        String action = switch (source) {
            case MANUAL -> reallocation ? "Reasignación" : "Asignación";
            case AUTOMATIC -> "Asignación automática";
            case IMPORTED -> reallocation ? "Reasignación importada" : "Asignación importada";
            case SYSACAD -> reallocation ? "Reasignación desde SysAcad" : "Asignación desde SysAcad";
        };
        AuditOperations.describe(action + (skippedReleased > 0
                ? " (" + Plurals.count(skippedReleased, "liberada salteada", "liberadas salteadas") + ")" : ""));
    }

    private static boolean reassignsDeactivationReleases(AllocationCommand command) {
        return command.source() == AllocationSource.MANUAL || command.source() == AllocationSource.AUTOMATIC;
    }

    private void requestRoomForReactivated(AllocationTargetResolver.ResolvedAssignments resolved) {
        if (!resolved.reactivated().isEmpty()) {
            occurrenceService.requestRoom(resolved.reactivated().stream().map(OccurrenceSlotDto::occurrenceId).toList());
        }
    }

    private AllocationTargetResolver.ResolvedAssignments resolve(AllocationCommand command,
            boolean reassignDeactivationReleases) {
        LocalDate clampFrom = command.source().allowsPastOccurrences() ? null : LocalDate.now();
        AllocationTargetResolver.ResolvedAssignments resolved =
                targetResolver.resolveClassroomByOccurrence(command.items(), clampFrom, reassignDeactivationReleases);
        requireNoSuspendedEvents(command, resolved);
        List<OccurrenceSlotDto> skipped = resolved.skippedReleased();
        if (!skipped.isEmpty()) {
            log.warn("Ocurrencias liberadas salteadas: source={}, count={}, ids={}", command.source(),
                    skipped.size(), skipped.stream().map(OccurrenceSlotDto::occurrenceId).toList());
        }
        return resolved;
    }

    private void requireNoSuspendedEvents(AllocationCommand command,
            AllocationTargetResolver.ResolvedAssignments resolved) {
        if (command.source() == AllocationSource.SYSACAD) {
            return;
        }
        Set<Long> eventIds = resolved.classroomByOccurrence().keySet().stream()
                .map(OccurrenceSlotDto::eventId)
                .collect(Collectors.toSet());
        if (!academicEventService.findSuspendedIds(eventIds).isEmpty()) {
            throw new SuspendedEventAllocationException();
        }
    }

    /** Locks and validates the target classrooms; returns them (empty if there is nothing to allocate). */
    private List<ClassroomResponseDto> lockAndValidate(AllocationCommand command,
            Map<OccurrenceSlotDto, Long> classroomByOccurrence) {
        if (classroomByOccurrence.isEmpty()) {
            return List.of();
        }

        Set<Long> classroomIds = Set.copyOf(classroomByOccurrence.values());
        classroomLock.lock(classroomIds);
        List<ClassroomResponseDto> classrooms = requireAccessToClassrooms(classroomIds);
        validator.validateClassroomsAvailable(classroomIds);

        List<AllocationCandidate> candidates = classroomByOccurrence.entrySet().stream()
                .map(e -> new AllocationCandidate(e.getKey(), e.getValue()))
                .toList();
        validator.validateNoSiblingRoomClash(candidates);
        // SYSACAD no lanza por solapes: syncFromSysacad saltea con WARN las ocurrencias que chocan.
        switch (command.source()) {
            case MANUAL -> validator.validateManualOverlap(candidates, command.observation());
            case AUTOMATIC, IMPORTED -> validator.validateStrictOverlap(candidates);
            case SYSACAD -> { }
        }
        return classrooms;
    }

    private Allocation findAllocation(Long id) {
        return Finder.orThrow(allocationRepository::findById, id, "Allocation");
    }

    private List<ClassroomResponseDto> requireAccessToClassrooms(Set<Long> classroomIds) {
        if (classroomIds.isEmpty()) {
            return List.of();
        }
        List<ClassroomResponseDto> classrooms = classroomService.findByIdsIncludingDeactivated(classroomIds);
        Set<Long> buildingIds = classrooms.stream()
                .map(ClassroomResponseDto::buildingId)
                .collect(Collectors.toSet());
        buildingScopeResolver.requireAccess(Permission.ALLOCATION_WRITE, buildingIds);
        return classrooms;
    }

    private Map<Long, Long> requirePreviousAllocation(Collection<OccurrenceSlotDto> occurrences) {
        Map<Long, Long> current = currentClassroomByOccurrence(List.copyOf(occurrences));
        List<Long> missing = occurrences.stream()
                .map(OccurrenceSlotDto::occurrenceId)
                .filter(id -> !current.containsKey(id))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            throw new AllocationConflictException("Las ocurrencias " + missing
                    + " no tienen aula asignada: para asignarlas usá POST /v1/allocations.");
        }
        return current;
    }

    private Map<Long, Long> currentClassroomByOccurrence(List<OccurrenceSlotDto> occurrences) {
        if (occurrences.isEmpty()) {
            return Map.of();
        }
        List<Long> occurrenceIds = occurrences.stream().map(OccurrenceSlotDto::occurrenceId).toList();
        return allocationRepository.findByOccurrenceIdIn(occurrenceIds).stream()
                .collect(Collectors.toMap(Allocation::getOccurrenceId, Allocation::getClassroomId));
    }

    /**
     * Aula asignada o, si no tiene, el aula anterior guardada al liberar. Sin ninguna de las dos no
     * hay edificio al que validar y la operación pasa.
     */
    private void requireAccessToOwningBuildings(List<OccurrenceSlotDto> occurrences,
            Map<Long, Long> classroomByOccurrence) {
        Set<Long> classroomIds = occurrences.stream()
                .map(o -> classroomByOccurrence.getOrDefault(o.occurrenceId(), o.previousClassroomId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        requireAccessToClassrooms(classroomIds);
    }

    private void requireAccessToCurrentClassrooms(List<OccurrenceSlotDto> occurrences) {
        if (occurrences.isEmpty()) {
            return;
        }
        List<Long> occurrenceIds = occurrences.stream().map(OccurrenceSlotDto::occurrenceId).toList();
        Set<Long> classroomIds = allocationRepository.findByOccurrenceIdIn(occurrenceIds).stream()
                .map(Allocation::getClassroomId)
                .collect(Collectors.toSet());
        requireAccessToClassrooms(classroomIds);
    }
}
