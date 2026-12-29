package ar.edu.utn.frc.siga.auth.service.impl;

import org.springframework.security.access.AccessDeniedException;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.audit.AuditLabels;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.auth.dto.request.AssignRoleRequestDto;
import ar.edu.utn.frc.siga.auth.dto.response.RoleAssignmentDto;
import ar.edu.utn.frc.siga.auth.exception.RoleConflictException;
import ar.edu.utn.frc.siga.auth.exception.RoleDomainException;
import ar.edu.utn.frc.siga.auth.mapper.RoleAssignmentComposer;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.repository.RoleAssignmentRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.service.RoleAssignmentService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class RoleAssignmentServiceImpl implements RoleAssignmentService {

    private final UserRepository userRepository;
    private final RoleAssignmentRepository roleAssignmentRepository;
    private final BuildingService buildingService;
    private final RoleAssignmentComposer roleAssignmentComposer;
    private final BuildingScopeResolver scopeResolver;

    @Override
    @Transactional
    @AuditOperation(value = "Asignación de rol", subject = "RoleAssignment")
    public RoleAssignmentDto assign(Long userId, AssignRoleRequestDto dto, String currentUserEmail) {
        log.debug("Asignando rol: userId={}, role={}, scopeType={}, scopeId={}",
                userId, dto.role(), dto.scopeType(), dto.scopeId());

        User user = findUserForUpdate(userId);
        List<RoleAssignment> existing = roleAssignmentRepository.findAllByUserId(userId);
        requireInScope(existing);
        return save(user, existing, dto);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Asignación de rol", subject = "RoleAssignment")
    public RoleAssignmentDto assignToNewUser(Long userId, AssignRoleRequestDto dto, String currentUserEmail) {
        User user = findUserForUpdate(userId);
        return save(user, roleAssignmentRepository.findAllByUserId(userId), dto);
    }

    private RoleAssignmentDto save(User user, List<RoleAssignment> existing, AssignRoleRequestDto dto) {
        Long userId = user.getId();
        requireInScope(dto.scopeType(), dto.scopeId());
        validateRoleScope(dto.role(), dto.scopeType());
        validateScope(dto.scopeType(), dto.scopeId());
        validateNotDuplicate(existing, dto);
        validateExclusivity(existing, dto);

        RoleAssignment assignment = RoleAssignment.builder()
                .user(user)
                .role(dto.role())
                .scopeType(dto.scopeType())
                .scopeId(dto.scopeId())
                .build();

        RoleAssignment saved = roleAssignmentRepository.save(assignment);
        log.info("Rol asignado: id={}, userId={}, role={}", saved.getId(), userId, dto.role());
        return roleAssignmentComposer.compose(saved);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Revocación de rol", subject = "RoleAssignment")
    public void revoke(Long userId, Long assignmentId, String currentUserEmail) {
        log.debug("Revocando asignación: userId={}, assignmentId={}", userId, assignmentId);

        RoleAssignment assignment = roleAssignmentRepository.findById(assignmentId)
                .orElseThrow(() -> {
                    log.warn("Asignación no encontrada: id={}", assignmentId);
                    return ResourceNotFoundException.of("RoleAssignment", assignmentId);
                });

        if (!assignment.getUser().getId().equals(userId)) {
            log.warn("Asignación no encontrada para el usuario: id={}, userId={}", assignmentId, userId);
            throw ResourceNotFoundException.of("RoleAssignment", assignmentId);
        }

        if (assignment.getUser().getEmail().equalsIgnoreCase(currentUserEmail)) {
            log.warn("Auto-revocación rechazada: userId={}, assignmentId={}", userId, assignmentId);
            throw new RoleDomainException("Un usuario no puede revocar su propia asignación de rol");
        }

        requireInScope(assignment.getScopeType(), assignment.getScopeId());
        requireNotLastRole(userId);

        roleAssignmentRepository.delete(assignment);
        log.info("Asignación revocada: id={}, userId={}", assignmentId, userId);
    }

    private void requireInScope(List<RoleAssignment> existing) {
        if (existing.stream().noneMatch(assignment -> inScope(assignment.getScopeType(), assignment.getScopeId()))
                && !scopeResolver.scopeFor(Permission.ROLE_ASSIGN).isUnrestricted()) {
            throw new AccessDeniedException("El usuario no tiene roles en sus edificios");
        }
    }

    private void requireInScope(ScopeType scopeType, Long scopeId) {
        if (!inScope(scopeType, scopeId)) {
            throw new AccessDeniedException("Solo puede dar o quitar roles de sus edificios");
        }
    }

    private boolean inScope(ScopeType scopeType, Long scopeId) {
        BuildingScope scope = scopeResolver.scopeFor(Permission.ROLE_ASSIGN);
        return scope.isUnrestricted()
                || (scopeType == ScopeType.BUILDING && scopeId != null && scope.allows(scopeId));
    }

    private void requireNotLastRole(Long userId) {
        if (scopeResolver.scopeFor(Permission.ROLE_ASSIGN).isUnrestricted()) {
            return;
        }
        findUserForUpdate(userId);
        if (roleAssignmentRepository.findAllByUserId(userId).size() == 1) {
            throw new RoleConflictException("Es el único rol del usuario. Para quitarle el acceso, desactívelo.");
        }
    }

    private void validateRoleScope(SystemRole role, ScopeType scopeType) {
        if (!role.allowsScope(scopeType)) {
            throw new RoleDomainException("El rol " + AuditLabels.constant(role) + " no admite el alcance " + AuditLabels.constant(scopeType));
        }
    }

    private void validateScope(ScopeType scopeType, Long scopeId) {
        if (scopeType == ScopeType.GLOBAL && scopeId != null) {
            throw new RoleDomainException("El alcance Global no admite scopeId");
        }
        if (scopeType == ScopeType.BUILDING) {
            if (scopeId == null) {
                throw new RoleDomainException("El alcance Edificio requiere un edificio");
            }
            buildingService.findById(scopeId);
        }
    }

    private void validateExclusivity(List<RoleAssignment> existing, AssignRoleRequestDto dto) {
        if (dto.role() == SystemRole.ADMINISTRADOR && dto.scopeType() == ScopeType.GLOBAL && !existing.isEmpty()) {
            throw new RoleConflictException("El usuario ya tiene otros roles: un Administrador global no puede tener "
                    + "ningún otro. Quite primero esas asignaciones.");
        }
        if (existing.stream().anyMatch(RoleAssignmentServiceImpl::isGlobalAdministrator)) {
            throw new RoleConflictException("El usuario es Administrador global: no admite otros roles.");
        }
    }

    private static boolean isGlobalAdministrator(RoleAssignment assignment) {
        return assignment.getRole() == SystemRole.ADMINISTRADOR && assignment.getScopeType() == ScopeType.GLOBAL;
    }

    private void validateNotDuplicate(List<RoleAssignment> existing, AssignRoleRequestDto dto) {
        boolean duplicate = existing.stream().anyMatch(assignment ->
                assignment.getRole() == dto.role()
                        && assignment.getScopeType() == dto.scopeType()
                        && Objects.equals(assignment.getScopeId(), dto.scopeId()));
        if (duplicate) {
            throw new RoleDomainException("El usuario ya tiene esa asignación de rol");
        }
    }

    private User findUserForUpdate(Long id) {
        return userRepository.findByIdForUpdate(id)
                .orElseThrow(() -> {
                    log.warn("Usuario no encontrado: id={}", id);
                    return ResourceNotFoundException.of("User", id);
                });
    }
}
