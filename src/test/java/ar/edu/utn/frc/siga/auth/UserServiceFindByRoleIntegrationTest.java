package ar.edu.utn.frc.siga.auth;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.dto.response.UserResponseDto;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.repository.RoleAssignmentRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.service.UserService;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(IntegrationTestData.class)
@DisplayName("UserService.findByRole (integración)")
class UserServiceFindByRoleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private UserService userService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleAssignmentRepository roleAssignmentRepository;
    @Autowired
    private IntegrationTestData testData;

    private String uniqueEmail(String prefix) {
        return prefix + "-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
    }

    private void createUser(String email, boolean enabled, SystemRole role, ScopeType scope, Long scopeId) {
        User user = userRepository.save(User.builder().email(email).passwordHash("x").enabled(enabled)
                .firstName("Prueba").lastName("Rol").build());
        roleAssignmentRepository.save(RoleAssignment.builder().user(user).role(role).scopeType(scope)
                .scopeId(scopeId).build());
    }

    private static List<String> emails(List<UserResponseDto> users) {
        return users.stream().map(UserResponseDto::email).toList();
    }

    @Test
    @DisplayName("AUTH-RN-02: opera un edificio su Auxiliar o su Administrador habilitado, y ningún Administrador global")
    void operatorsAreScopedToTheBuilding() {
        Long building = testData.edificio().getId();
        Long other = testData.edificio().getId();
        Long unattended = testData.edificio().getId();
        String auxiliar = uniqueEmail("aux");
        String administrator = uniqueEmail("admin");
        String global = uniqueEmail("global");
        createUser(auxiliar, true, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, building);
        createUser(administrator, true, SystemRole.ADMINISTRADOR, ScopeType.BUILDING, building);
        createUser(uniqueEmail("aux-off"), false, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, unattended);
        createUser(uniqueEmail("consulta"), true, SystemRole.CONSULTA, ScopeType.BUILDING, unattended);
        createUser(uniqueEmail("aux-otro"), true, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, other);
        createUser(global, true, SystemRole.ADMINISTRADOR, ScopeType.GLOBAL, null);

        assertThat(emails(userService.findBuildingOperators(building))).containsExactlyInAnyOrder(auxiliar, administrator);
        assertThat(userService.findBuildingIdsWithOperators(List.of(building, other, unattended)))
                .containsExactlyInAnyOrder(building, other);
        assertThat(userService.findOperatedBuildingIds(administrator)).containsExactly(building);
        assertThat(userService.findOperatedBuildingIds(global)).isEmpty();
    }

    @Test
    @DisplayName("AUTH-RN-04: solo el alcance global cuenta como Administrador global, y un deshabilitado no aparece")
    void globalAdministratorsExcludeBuildingOnes() {
        Long building = testData.edificio().getId();
        String global = uniqueEmail("global");
        String disabled = uniqueEmail("global-off");
        String scoped = uniqueEmail("admin");
        createUser(global, true, SystemRole.ADMINISTRADOR, ScopeType.GLOBAL, null);
        createUser(disabled, false, SystemRole.ADMINISTRADOR, ScopeType.GLOBAL, null);
        createUser(scoped, true, SystemRole.ADMINISTRADOR, ScopeType.BUILDING, building);

        assertThat(emails(userService.findGlobalAdministrators())).contains(global).doesNotContain(disabled, scoped);
        assertThat(userService.isGlobalAdministrator(global)).isTrue();
        assertThat(userService.isGlobalAdministrator(scoped)).isFalse();
    }
}
