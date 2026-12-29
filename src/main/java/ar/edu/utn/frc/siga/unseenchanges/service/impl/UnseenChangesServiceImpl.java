package ar.edu.utn.frc.siga.unseenchanges.service.impl;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.unseenchanges.dto.response.UnseenChangesDto;
import ar.edu.utn.frc.siga.unseenchanges.model.UnseenSection;
import ar.edu.utn.frc.siga.unseenchanges.repository.UnseenChangesRepository;
import ar.edu.utn.frc.siga.unseenchanges.service.UnseenChangesService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
class UnseenChangesServiceImpl implements UnseenChangesService {

    private final UnseenChangesRepository repository;
    private final BuildingScopeResolver buildingScopeResolver;

    @Override
    @Transactional(readOnly = true)
    public UnseenChangesDto count(String user) {
        return new UnseenChangesDto(count(user, UnseenSection.ALLOCATIONS), count(user, UnseenSection.EVENTS));
    }

    @Override
    @Transactional
    public void markSeen(String user, UnseenSection section) {
        if (isDenied(scopeOf(section))) {
            log.warn("Marca de sección vista rechazada por falta de permiso: section={}", section);
            throw new AccessDeniedException("No puede ver la sección " + section);
        }
        repository.markSeen(user, section);
    }

    private Integer count(String user, UnseenSection section) {
        BuildingScope scope = scopeOf(section);
        if (isDenied(scope)) {
            return null;
        }
        int lastSeen = repository.findLastSeenRevision(user, section);
        return switch (section) {
            case ALLOCATIONS -> repository.countEventsWithRoomChanges(user, lastSeen, scope);
            case EVENTS -> repository.countChangedEvents(user, lastSeen, scope);
        };
    }

    private BuildingScope scopeOf(UnseenSection section) {
        return buildingScopeResolver.scopeFor(section.getReadPermission());
    }

    private static boolean isDenied(BuildingScope scope) {
        return !scope.isUnrestricted() && scope.buildingIds().isEmpty();
    }
}
