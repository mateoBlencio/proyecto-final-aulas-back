package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.auth.exception.FieldValidationException;
import ar.edu.utn.frc.siga.auth.security.OpaqueTokens;
import ar.edu.utn.frc.siga.auth.service.PasswordResetService;
import org.springframework.security.access.AccessDeniedException;
import java.util.EnumSet;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.security.BuildingScopeResolver;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.audit.AuditOperations;
import ar.edu.utn.frc.siga.auth.config.AuthDomainProperties;
import ar.edu.utn.frc.siga.auth.dto.request.CreateUserRequestDto;
import ar.edu.utn.frc.siga.auth.dto.response.UserResponseDto;
import ar.edu.utn.frc.siga.auth.exception.UserDomainException;
import ar.edu.utn.frc.siga.auth.mapper.RoleAssignmentComposer;
import ar.edu.utn.frc.siga.auth.mapper.UserMapper;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.service.RefreshTokenService;
import ar.edu.utn.frc.siga.auth.service.RoleAssignmentService;
import ar.edu.utn.frc.siga.auth.service.UserService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import ar.edu.utn.frc.siga.common.util.Paging;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private static final int PAGE_SIZE = 15;
    private static final Set<SystemRole> BUILDING_OPERATORS =
            EnumSet.of(SystemRole.AUXILIAR_AULICO, SystemRole.ADMINISTRADOR);
    private static final Set<String> SORTABLE = Set.of("id", "email", "firstName", "lastName");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final UserMapper userMapper;
    private final RoleAssignmentComposer roleAssignmentComposer;
    private final RoleAssignmentService roleAssignmentService;
    private final AuthDomainProperties authDomainProperties;
    private final BuildingScopeResolver scopeResolver;
    private final PasswordResetService passwordResetService;

    @Override
    @Transactional
    @AuditOperation(value = "Alta de usuario", subject = "User")
    public UserResponseDto create(CreateUserRequestDto dto, String currentUserEmail) {
        String email = AuthDomainProperties.normalizeEmail(dto.email());
        log.debug("Creando usuario: email={}", email);

        if (!authDomainProperties.isAllowedEmail(email)) {
            log.warn("Alta de usuario rechazada: dominio no institucional, email={}", email);
            throw new UserDomainException("User email domain not allowed: " + email);
        }
        if (userRepository.existsByEmail(email)) {
            log.warn("Alta de usuario rechazada: email '{}' ya existe", email);
            throw new UserDomainException("User email already exists: " + email);
        }

        if (dto.initialRoles().isEmpty() && !scopeResolver.scopeFor(Permission.USER_MANAGE).isUnrestricted()) {
            throw new AccessDeniedException("Un Administrador de edificio crea usuarios con un rol en sus edificios");
        }

        User user = User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(OpaqueTokens.generate()))
                .enabled(true)
                .firstName(dto.firstName())
                .lastName(dto.lastName())
                .avatarStyle(randomOf(AvatarStyle.offered()))
                .avatarSeed(randomOf(AvatarStyle.SEEDS))
                .build();

        User saved = userRepository.save(user);
        log.info("Usuario creado: id={}, email={}", saved.getId(), saved.getEmail());

        dto.initialRoles().forEach(role -> roleAssignmentService.assignToNewUser(saved.getId(), role, currentUserEmail));
        passwordResetService.invite(saved);

        return toDto(saved);
    }

    @Override
    public void verifyEmail(String rawEmail) {
        String email = AuthDomainProperties.normalizeEmail(rawEmail);
        if (!authDomainProperties.isAllowedEmail(email)) {
            throw new FieldValidationException("email", "El correo tiene que ser institucional.");
        }
        if (userRepository.existsByEmail(email)) {
            throw new FieldValidationException("email", "Ya hay un usuario con ese correo.");
        }
    }

    @Override
    @Transactional
    @AuditOperation(value = "Cambio de habilitación de usuario", subject = "User")
    public UserResponseDto setEnabled(Long id, boolean enabled, String currentUserEmail) {
        log.debug("{} usuario: id={}", enabled ? "Habilitando" : "Inhabilitando", id);
        AuditOperations.describe(enabled ? "Habilitación de usuario" : "Inhabilitación de usuario");
        User user = findExisting(id);
        requireAdministers(user);
        if (!enabled) {
            requireDisableAllowed(user, currentUserEmail);
        }
        user.setEnabled(enabled);
        User saved = userRepository.save(user);

        if (!enabled) {
            refreshTokenService.revokeAllByUserId(id);
        }
        log.info("Usuario {}: id={}", enabled ? "habilitado" : "inhabilitado", id);
        return toDto(saved);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Cierre de sesiones de usuario", subject = "User")
    public void closeSessions(Long id, String currentUserEmail) {
        User user = findExisting(id);
        if (isSelf(user, currentUserEmail)) {
            log.warn("Cierre de sesiones rechazado: el usuario no puede cerrar las propias, id={}", id);
            throw new UserDomainException("No puede cerrar sus propias sesiones desde la gestión de usuarios.");
        }
        requireAdministers(user);
        user.setSessionsClosedAt(Instant.now());
        userRepository.save(user);
        refreshTokenService.revokeAllByUserId(id);
        log.info("Sesiones de usuario cerradas: id={}", id);
    }

    @Override
    public Page<UserResponseDto> findEnabled(Pageable pageable) {
        log.debug("Listando usuarios habilitados: page={}", pageable.getPageNumber());
        return findInScope(true, Permission.USER_READ, pageable);
    }

    @Override
    public Page<UserResponseDto> findDisabled(Pageable pageable) {
        log.debug("Listando usuarios inhabilitados: page={}", pageable.getPageNumber());
        return findInScope(false, Permission.USER_MANAGE, pageable);
    }

    @Override
    public List<UserResponseDto> findByRoleForBuilding(SystemRole role, Long buildingId) {
        scopeResolver.requireAccess(Permission.USER_READ, buildingId);
        log.debug("Listando usuarios habilitados con rol {} sobre el edificio {}", role, buildingId);
        List<UserResponseDto> users = userRepository.findEnabledByRoleCoveringBuilding(role, buildingId).stream()
                .map(this::toDto)
                .toList();
        log.info("Usuarios con rol {} sobre el edificio {}: count={}", role, buildingId, users.size());
        return users;
    }

    @Override
    public List<UserResponseDto> findGlobalAdministrators() {
        return userRepository.findEnabledGlobalAdministrators().stream().map(this::toDto).toList();
    }

    @Override
    public List<UserResponseDto> findBuildingOperators(Long buildingId) {
        return userRepository.findEnabledOperatorsOf(buildingId, BUILDING_OPERATORS).stream().map(this::toDto).toList();
    }

    @Override
    public Set<Long> findBuildingIdsWithOperators(Collection<Long> buildingIds) {
        return buildingIds.isEmpty()
                ? Set.of() : userRepository.findBuildingIdsWithOperators(buildingIds, BUILDING_OPERATORS);
    }

    @Override
    public boolean isGlobalAdministrator(String email) {
        return userRepository.existsEnabledGlobalAdministrator(AuthDomainProperties.normalizeEmail(email));
    }

    @Override
    public boolean isBuildingOperator(String email) {
        return userRepository.existsEnabledWithAnyRole(AuthDomainProperties.normalizeEmail(email), BUILDING_OPERATORS);
    }

    @Override
    public Set<Long> findOperatedBuildingIds(String email) {
        return userRepository.findOperatedBuildingIds(AuthDomainProperties.normalizeEmail(email), BUILDING_OPERATORS);
    }

    private void requireAdministers(User target) {
        BuildingScope scope = scopeResolver.scopeFor(Permission.USER_MANAGE);
        List<RoleAssignment> assignments = target.getRoleAssignments();
        boolean administers = scope.isUnrestricted() || (!assignments.isEmpty() && assignments.stream()
                .allMatch(assignment -> assignment.getScopeType() == ScopeType.BUILDING
                        && scope.allows(assignment.getScopeId())));
        if (!administers) {
            throw new AccessDeniedException("El usuario tiene roles fuera de sus edificios");
        }
    }

    private Page<UserResponseDto> findInScope(boolean enabled, Permission permission, Pageable pageable) {
        BuildingScope scope = scopeResolver.scopeFor(permission);
        Pageable page = fixedSize(pageable);
        Page<User> users = scope.isUnrestricted()
                ? userRepository.findAllByEnabled(enabled, page)
                : userRepository.findAllByEnabledAndBuildingIds(enabled, scope.buildingIds(), page);
        return users.map(this::toDto);
    }

    private static boolean isSelf(User target, String currentUserEmail) {
        return target.getEmail().equals(AuthDomainProperties.normalizeEmail(currentUserEmail));
    }

    // AUTH-RN-04: nadie se inhabilita a sí mismo ni deja al sistema sin administrador habilitado
    private void requireDisableAllowed(User target, String currentUserEmail) {
        if (isSelf(target, currentUserEmail)) {
            log.warn("Inhabilitación rechazada: el usuario no puede inhabilitarse a sí mismo, id={}", target.getId());
            throw new UserDomainException("Users cannot disable themselves");
        }
        List<User> administrators = userRepository.findEnabledGlobalAdministrators();
        if (administrators.size() == 1 && administrators.getFirst().getId().equals(target.getId())) {
            log.warn("Inhabilitación rechazada: último administrador habilitado, id={}", target.getId());
            throw new UserDomainException("No se puede inhabilitar al último Administrador global habilitado.");
        }
    }

    private User findExisting(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> {
                    log.warn("Usuario no encontrado: id={}", id);
                    return ResourceNotFoundException.of("User", id);
                });
    }

    private Pageable fixedSize(Pageable pageable) {
        Paging.requireSortable(pageable.getSort(), SORTABLE);
        return PageRequest.of(pageable.getPageNumber(), PAGE_SIZE, pageable.getSort());
    }

    private UserResponseDto toDto(User user) {
        UserResponseDto base = userMapper.toDto(user);
        return new UserResponseDto(base.id(), base.email(), base.firstName(), base.lastName(),
                roleAssignmentComposer.composeAll(user.getRoleAssignments()), user.getPhotoVersion(),
                user.getLastLoginAt(), user.getAvatar());
    }

    private static <T> T randomOf(List<T> options) {
        return options.get(ThreadLocalRandom.current().nextInt(options.size()));
    }
}
