package ar.edu.utn.frc.siga.auth.repository;

import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    @EntityGraph(attributePaths = {"roleAssignments", "roleAssignments.role"})
    Optional<User> findByEmailAndEnabledTrue(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    boolean existsByEmail(String email);

    @Modifying
    @Query(value = "update usuario set ultimo_ingreso = :moment where id_usuario = :id", nativeQuery = true)
    void updateLastLogin(@Param("id") Long id, @Param("moment") Instant moment);

    Page<User> findAllByEnabled(boolean enabled, Pageable pageable);

    /**
     * Usuarios habilitados cuyo rol {@code role} alcanza el edificio {@code buildingId}: los acotados
     * a ese edificio y también los de alcance GLOBAL, que cubren cualquier edificio.
     */
    @EntityGraph(attributePaths = {"roleAssignments", "roleAssignments.role"})
    @Query("""
            select distinct u from User u
            join u.roleAssignments ra
            where u.enabled = true
              and ra.role = :role
              and (ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.GLOBAL
                   or ra.scopeId = :buildingId)
            """)
    List<User> findEnabledByRoleCoveringBuilding(@Param("role") SystemRole role,
                                                 @Param("buildingId") Long buildingId);

    @Query("""
            select distinct u from User u
            join u.roleAssignments ra
            where u.enabled = true and ra.role = ar.edu.utn.frc.siga.auth.model.SystemRole.ADMINISTRADOR
              and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.GLOBAL
            """)
    List<User> findEnabledGlobalAdministrators();

    @Query("""
            select (count(ra) > 0) from RoleAssignment ra
            where ra.user.email = :email and ra.user.enabled = true
              and ra.role = ar.edu.utn.frc.siga.auth.model.SystemRole.ADMINISTRADOR
              and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.GLOBAL
            """)
    boolean existsEnabledGlobalAdministrator(@Param("email") String email);

    @Query("""
            select distinct u from User u
            join u.roleAssignments ra
            where u.enabled = true and ra.role in :roles
              and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.BUILDING
              and ra.scopeId = :buildingId
            """)
    List<User> findEnabledOperatorsOf(@Param("buildingId") Long buildingId, @Param("roles") Collection<SystemRole> roles);

    @Query("""
            select distinct ra.scopeId from RoleAssignment ra
            where ra.user.enabled = true and ra.role in :roles
              and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.BUILDING
              and ra.scopeId in :buildingIds
            """)
    Set<Long> findBuildingIdsWithOperators(@Param("buildingIds") Collection<Long> buildingIds,
                                           @Param("roles") Collection<SystemRole> roles);

    @Query("""
            select distinct ra.scopeId from RoleAssignment ra
            where ra.user.email = :email and ra.user.enabled = true and ra.role in :roles
              and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.BUILDING
            """)
    Set<Long> findOperatedBuildingIds(@Param("email") String email, @Param("roles") Collection<SystemRole> roles);

    @Query("""
            select u from User u
            where u.enabled = :enabled and exists (
                select ra.id from RoleAssignment ra
                where ra.user = u and ra.scopeId in :buildingIds
                  and ra.scopeType = ar.edu.utn.frc.siga.common.security.ScopeType.BUILDING)
            """)
    Page<User> findAllByEnabledAndBuildingIds(@Param("enabled") boolean enabled,
                                              @Param("buildingIds") Collection<Long> buildingIds, Pageable pageable);

    @Query("""
            select u.id as id, u.email as email, u.firstName as firstName, u.lastName as lastName,
                   u.photoUpdatedAt as photoUpdatedAt, u.avatarStyle as avatarStyle, u.avatarSeed as avatarSeed
            from User u where u.id in :ids
            """)
    List<UserProfile> findProfilesByIdIn(@Param("ids") Collection<Long> ids);

    /** Data shown next to the changes of a user, without loading role assignments. */
    @Query("""
            select u.id as id, u.email as email, u.firstName as firstName, u.lastName as lastName,
                   u.photoUpdatedAt as photoUpdatedAt, u.avatarStyle as avatarStyle, u.avatarSeed as avatarSeed
            from User u where u.email in :emails
            """)
    List<UserProfile> findProfilesByEmailIn(@Param("emails") Collection<String> emails);

    interface UserProfile {
        Long getId();

        String getEmail();

        String getFirstName();

        String getLastName();

        Instant getPhotoUpdatedAt();

        AvatarStyle getAvatarStyle();

        String getAvatarSeed();

        /** Null without first and last name. */
        default String fullName() {
            return User.fullName(getFirstName(), getLastName());
        }
    }

    @Query("""
            select count(ra) > 0 from RoleAssignment ra
            where ra.user.email = :email and ra.user.enabled = true and ra.role in :roles
            """)
    boolean existsEnabledWithAnyRole(@Param("email") String email, @Param("roles") Collection<SystemRole> roles);

    @Modifying
    @Query("update User u set u.tourSeenAt = :seenAt where u.id = :id and u.tourSeenAt is null")
    int markTourSeen(@Param("id") Long id, @Param("seenAt") Instant seenAt);
}
