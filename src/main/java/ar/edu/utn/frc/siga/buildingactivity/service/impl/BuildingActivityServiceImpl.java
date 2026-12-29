package ar.edu.utn.frc.siga.buildingactivity.service.impl;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.audit.AuditUserNames;
import ar.edu.utn.frc.siga.buildingactivity.dto.BuildingActivityCriteria;
import ar.edu.utn.frc.siga.buildingactivity.dto.request.MarkSeenRequestDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.BuildingActivityDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.UnseenCountDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.UnseenCountDto.TabCount;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import ar.edu.utn.frc.siga.buildingactivity.repository.BuildingActivityRowRepository;
import ar.edu.utn.frc.siga.buildingactivity.repository.BuildingActivityRowRepository.Viewer;
import ar.edu.utn.frc.siga.buildingactivity.service.BuildingActivityService;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.Permission;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class BuildingActivityServiceImpl implements BuildingActivityService {

    private static final int MAX_PAGE_SIZE = 100;

    private final BuildingActivityRowRepository repository;
    private final BuildingScopeResolver buildingScopeResolver;
    private final AuditUserNames userNames;

    @Override
    @Transactional(readOnly = true)
    public Page<BuildingActivityDto> find(String user, BuildingActivityCriteria criteria, Pageable pageable) {
        if (criteria.buildingId() != null) {
            buildingScopeResolver.requireAccess(Permission.BUILDING_ACTIVITY_READ, criteria.buildingId());
        }
        Page<BuildingActivityDto> page = repository.find(criteria, viewer(user),
                PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                        pageable.getSort()));
        Set<String> actors = page.stream().map(BuildingActivityDto::actor).collect(Collectors.toSet());
        Map<String, AuditUser> users = actors.isEmpty() ? Map.of() : userNames.users(actors);
        return page.map(row -> users.containsKey(row.actor()) ? row.withActor(users.get(row.actor())) : row);
    }

    @Override
    @Transactional(readOnly = true)
    public UnseenCountDto countUnseen(String user) {
        Map<BuildingActivityTab, Long> counts = repository.countUnseen(viewer(user));
        return UnseenCountDto.of(Arrays.stream(BuildingActivityTab.values())
                .map(tab -> new TabCount(tab, counts.getOrDefault(tab, 0L))).toList());
    }

    @Override
    @Transactional
    public void markSeen(String user, MarkSeenRequestDto request) {
        repository.markSeen(BuildingActivityCriteria.ofTab(request.tab()), request.ids(), viewer(user));
    }

    private Viewer viewer(String user) {
        return new Viewer(user, buildingScopeResolver.scopeFor(Permission.BUILDING_ACTIVITY_READ), Instant.now());
    }
}
