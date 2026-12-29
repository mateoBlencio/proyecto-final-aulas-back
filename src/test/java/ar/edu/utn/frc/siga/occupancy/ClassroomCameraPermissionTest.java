package ar.edu.utn.frc.siga.occupancy;

import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.security.SecurityUser;
import ar.edu.utn.frc.siga.common.security.Authorities;
import ar.edu.utn.frc.siga.common.security.Permission;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.occupancy.controller.ClassroomCameraController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("CLASSROOM_CAMERA_READ y MANAGE: quién los tiene y qué endpoints los exigen")
class ClassroomCameraPermissionTest {

    @ParameterizedTest(name = "{0} con alcance {1} -> READ: {2}, MANAGE: {3}")
    @CsvSource({
            "ADMINISTRADOR, GLOBAL, true, true",
            "ADMINISTRADOR, BUILDING, true, true",
            "AUXILIAR_AULICO, BUILDING, false, false",
            "CONSULTA, GLOBAL, false, false",
            "CONSULTA, BUILDING, false, false"
    })
    @DisplayName("AUTH-RN-01: la cámara es solo de Administradores")
    void roleReceivesAuthorities(SystemRole role, ScopeType scopeType, boolean read, boolean manage) {
        Long buildingId = scopeType == ScopeType.BUILDING ? 5L : null;
        User user = User.builder().id(1L).email("u@frc.utn.edu.ar").enabled(true)
                .roleAssignments(List.of(RoleAssignment.builder().role(role).scopeType(scopeType)
                        .scopeId(buildingId).build()))
                .build();

        Set<String> authorities = SecurityUser.fromUser(user).getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        assertThat(authorities.contains(Authorities.of(Permission.CLASSROOM_CAMERA_READ))).isEqualTo(read);
        assertThat(authorities.contains(Authorities.of(Permission.CLASSROOM_CAMERA_MANAGE))).isEqualTo(manage);
    }

    @ParameterizedTest
    @EnumSource(value = Permission.class, names = {"CLASSROOM_CAMERA_READ", "CLASSROOM_CAMERA_MANAGE"})
    @DisplayName("los dos permisos se acotan por edificio")
    void permissionsAreBuildingScoped(Permission permission) {
        assertThat(permission.scopeType()).isEqualTo(ScopeType.BUILDING);
    }

    @ParameterizedTest(name = "{0} exige {1}")
    @CsvSource({
            "findAll, CLASSROOM_CAMERA_READ",
            "findByClassroomId, CLASSROOM_CAMERA_READ",
            "add, CLASSROOM_CAMERA_MANAGE",
            "replace, CLASSROOM_CAMERA_MANAGE",
            "delete, CLASSROOM_CAMERA_MANAGE",
            "count, CLASSROOM_CAMERA_MANAGE",
            "serviceHealth, CLASSROOM_CAMERA_MANAGE"
    })
    @DisplayName("cada endpoint exige su permiso")
    void endpointRequiresPermission(String methodName, Permission permission) {
        Method method = Arrays.stream(ClassroomCameraController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();

        assertThat(method.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('" + Authorities.of(permission) + "')");
    }

    @Test
    @DisplayName("el permiso CAMERA_COUNT_RUN no vuelve")
    void cameraCountRunPermissionIsGone() {
        assertThat(Arrays.stream(Permission.values()).map(Permission::name)).doesNotContain("CAMERA_COUNT_RUN");
    }
}
