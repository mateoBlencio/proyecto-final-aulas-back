package ar.edu.utn.frc.siga.auth.service;

import ar.edu.utn.frc.siga.auth.dto.request.CreateUserRequestDto;
import ar.edu.utn.frc.siga.auth.dto.response.UserResponseDto;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public interface UserService {

    UserResponseDto create(CreateUserRequestDto dto, String currentUserEmail);

    UserResponseDto setEnabled(Long id, boolean enabled, String currentUserEmail);

    void closeSessions(Long id, String currentUserEmail);

    Page<UserResponseDto> findEnabled(Pageable pageable);

    Page<UserResponseDto> findDisabled(Pageable pageable);

    List<UserResponseDto> findByRoleForBuilding(SystemRole role, Long buildingId);

    List<UserResponseDto> findGlobalAdministrators();

    /** Auxiliares áulicos y Administradores acotados a ese edificio, sin los globales. */
    List<UserResponseDto> findBuildingOperators(Long buildingId);

    Set<Long> findBuildingIdsWithOperators(Collection<Long> buildingIds);

    boolean isGlobalAdministrator(String email);

    /** Edificios que el usuario opera como Auxiliar áulico o Administrador de edificio. */
    void verifyEmail(String email);

    boolean isBuildingOperator(String email);

    Set<Long> findOperatedBuildingIds(String email);
}
