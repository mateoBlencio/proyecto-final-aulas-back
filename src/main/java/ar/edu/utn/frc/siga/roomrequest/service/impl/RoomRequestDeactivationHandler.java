package ar.edu.utn.frc.siga.roomrequest.service.impl;

import ar.edu.utn.frc.siga.space.dto.response.AffectedRoomRequestDto.AffectedClassroomDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import ar.edu.utn.frc.siga.academic.service.CommissionService;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.academic.service.SubjectService;
import ar.edu.utn.frc.siga.roomrequest.model.RoomPreference;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItem;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestItemAllocation;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestItemRepository;
import ar.edu.utn.frc.siga.roomrequest.validator.RoomRequestAccessControl;
import ar.edu.utn.frc.siga.space.dto.response.AffectedRoomRequestDto;
import ar.edu.utn.frc.siga.space.dto.response.DeactivationImpactDto;
import ar.edu.utn.frc.siga.space.service.ClassroomDeactivationHandler;
import ar.edu.utn.frc.siga.space.service.command.ClassroomDeactivation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class RoomRequestDeactivationHandler implements ClassroomDeactivationHandler {

    private static final Set<RoomRequestStatus> OPEN_STATUSES = Set.of(RoomRequestStatus.NEW,
            RoomRequestStatus.DERIVED_TO_BUILDING, RoomRequestStatus.IN_EVALUATION, RoomRequestStatus.NOTIFIED);

    private final RoomRequestItemRepository itemRepository;
    private final RoomRequestAccessControl accessControl;
    private final SubjectService subjectService;
    private final CommissionService commissionService;
    private final ClassroomService classroomService;

    @Override
    public DeactivationImpactDto preview(ClassroomDeactivation deactivation) {
        return affectedRequests(deactivation);
    }

    @Override
    public DeactivationImpactDto apply(ClassroomDeactivation deactivation) {
        return affectedRequests(deactivation);
    }

    private DeactivationImpactDto affectedRequests(ClassroomDeactivation deactivation) {
        Set<Long> classroomIds = deactivation.classroomIds();
        List<RoomRequestItem> items = itemRepository.findOpenRequestingClassrooms(OPEN_STATUSES, classroomIds);
        List<RoomRequestItem> visible = visibleTo(currentActor(), items);
        Map<Long, String> subjectNames = subjectNames(visible);
        Map<Long, String> commissionCodes = commissionCodes(visible);
        Map<Long, AffectedClassroomDto> classrooms = classrooms(visible, classroomIds);
        List<AffectedRoomRequestDto> details = visible.stream()
                .map(item -> {
                    List<Long> requested = requestedAmong(item, classroomIds);
                    return new AffectedRoomRequestDto(item.getId(), item.getRequest().getId(),
                            item.getStatus().name(), item.getRequest().getTeacherName(),
                            subjectNames.get(item.getRequest().getSubjectId()),
                            commissionCodes.get(item.getCommissionId()), requested,
                            requested.stream().map(classrooms::get).filter(Objects::nonNull).toList());
                })
                .toList();
        return new DeactivationImpactDto(0, 0, items.size(), details);
    }

    private List<RoomRequestItem> visibleTo(Optional<String> actor, List<RoomRequestItem> items) {
        if (actor.isEmpty()) {
            return List.of();
        }
        return accessControl.readScope(actor.get())
                .map(scope -> items.stream()
                        .filter(item -> item.getDerivedBuildingId() != null
                                && scope.contains(item.getDerivedBuildingId()))
                        .toList())
                .orElse(items);
    }

    private Map<Long, String> subjectNames(List<RoomRequestItem> items) {
        Set<Long> subjectIds = items.stream().map(item -> item.getRequest().getSubjectId())
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (subjectIds.isEmpty()) {
            return Map.of();
        }
        return subjectService.findByIdsIncludingDeactivated(subjectIds).stream()
                .collect(Collectors.toMap(SubjectResponseDto::id, SubjectResponseDto::name));
    }

    private Map<Long, String> commissionCodes(List<RoomRequestItem> items) {
        Set<Long> commissionIds = items.stream().map(RoomRequestItem::getCommissionId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> codes = new HashMap<>();
        if (!commissionIds.isEmpty()) {
            commissionService.findByIdsIncludingDeactivated(commissionIds)
                    .forEach(commission -> codes.put(commission.id(), commission.courseCode()));
        }
        return codes;
    }

    private Map<Long, AffectedClassroomDto> classrooms(List<RoomRequestItem> items, Set<Long> classroomIds) {
        Set<Long> requested = items.stream().flatMap(item -> requestedAmong(item, classroomIds).stream())
                .collect(Collectors.toSet());
        if (requested.isEmpty()) {
            return Map.of();
        }
        return classroomService.findByIdsIncludingDeactivated(requested).stream()
                .collect(Collectors.toMap(ClassroomResponseDto::id,
                        c -> new AffectedClassroomDto(c.id(), c.roomNumber(), c.buildingName())));
    }

    private static List<Long> requestedAmong(RoomRequestItem item, Set<Long> classroomIds) {
        return Stream.concat(
                        item.getPreferences().stream().map(RoomPreference::getClassroomId),
                        item.getAllocations().stream().map(RoomRequestItemAllocation::getClassroomId))
                .filter(classroomIds::contains)
                .distinct()
                .toList();
    }

    private static Optional<String> currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return Optional.of(authentication.getName());
    }
}
