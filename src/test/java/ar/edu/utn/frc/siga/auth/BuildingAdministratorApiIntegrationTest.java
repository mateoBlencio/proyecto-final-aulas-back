package ar.edu.utn.frc.siga.auth;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.repository.RoleAssignmentRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(IntegrationTestData.class)
@DisplayName("AUTH-RN-02: Administrador de edificio (integración)")
class BuildingAdministratorApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private IntegrationTestData data;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleAssignmentRepository roleAssignmentRepository;

    private Long own;
    private Long foreign;
    private String adminEmail;
    private MockMvc admin;

    @BeforeEach
    void seed() {
        own = data.edificio().getId();
        foreign = data.edificio().getId();
        adminEmail = email("admin");
        user(adminEmail);
        grant(adminEmail, SystemRole.ADMINISTRADOR, own);
        admin = mockMvcAsScoped(adminEmail, SystemRole.ADMINISTRADOR, ScopeType.BUILDING, own);
    }

    private static String email(String name) {
        return name + "-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
    }

    private User user(String email) {
        return userRepository.save(User.builder().email(email).passwordHash("x").enabled(true)
                .firstName("Nombre").lastName("Apellido").build());
    }

    private Long grant(String email, SystemRole role, Long buildingId) {
        return roleAssignmentRepository.save(RoleAssignment.builder()
                .user(userRepository.findByEmailAndEnabledTrue(email).orElseThrow()).role(role)
                .scopeType(buildingId == null ? ScopeType.GLOBAL : ScopeType.BUILDING).scopeId(buildingId).build()).getId();
    }

    private Long userWith(SystemRole role, Long... buildingIds) {
        String email = email("usuario");
        Long id = user(email).getId();
        for (Long buildingId : buildingIds) {
            grant(email, role, buildingId);
        }
        return id;
    }

    private static String role(SystemRole role, Long buildingId) {
        return "{\"role\":\"%s\",\"scopeType\":\"%s\",\"scopeId\":%s}"
                .formatted(role, buildingId == null ? "GLOBAL" : "BUILDING", buildingId);
    }

    private static ResultActions create(MockMvc client, String email, String initialRole) throws Exception {
        return client.perform(post("/v1/users").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","firstName":"Nombre","lastName":"Apellido","initialRoles":[%s]}
                """.formatted(email, initialRole == null ? "" : initialRole)));
    }

    private static ResultActions assign(MockMvc client, Long userId, String role) throws Exception {
        return client.perform(post("/v1/users/{id}/role-assignments", userId)
                .contentType(MediaType.APPLICATION_JSON).content(role));
    }

    private static ResultActions disable(MockMvc client, Long userId) throws Exception {
        return client.perform(patch("/v1/users/{id}/enabled", userId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"));
    }

    @Test
    @DisplayName("el Administrador global asigna Administrador en varios edificios")
    void globalGrantsSeveralBuildings() throws Exception {
        Long id = userWith(SystemRole.ADMINISTRADOR, own);

        assign(mockMvc, id, role(SystemRole.ADMINISTRADOR, foreign)).andExpect(status().isCreated());

        assertThat(roleAssignmentRepository.findAllByUserId(id)).extracting(RoleAssignment::getScopeId)
                .containsExactlyInAnyOrder(own, foreign);
    }

    @Test
    @DisplayName("el Administrador global sigue siendo exclusivo: no se suma a uno de edificio ni al revés")
    void globalStaysExclusive() throws Exception {
        Long scoped = userWith(SystemRole.ADMINISTRADOR, own);
        Long global = userWith(SystemRole.ADMINISTRADOR, (Long) null);

        assign(mockMvc, scoped, role(SystemRole.ADMINISTRADOR, null)).andExpect(status().isUnprocessableEntity());
        assign(mockMvc, global, role(SystemRole.ADMINISTRADOR, own)).andExpect(status().isUnprocessableEntity());
        assign(mockMvc, global, role(SystemRole.AUXILIAR_AULICO, own)).andExpect(status().isUnprocessableEntity());
    }

    @ParameterizedTest
    @DisplayName("no llega a lo que afecta a toda la facultad")
    @ValueSource(strings = {"/v1/settings", "/v1/audit", "/v1/mailbox/threads?folder=INBOX"})
    void facultyWideIsForbidden(String path) throws Exception {
        admin.perform(get(path)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("sus permisos llegan acotados a su edificio, sin configuración, auditoría ni importación")
    void permissionsAreScoped() throws Exception {
        admin.perform(get("/v1/users/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions[?(@.permission=='ROLE_ASSIGN')].buildingIds[0]", contains(own.intValue())))
                .andExpect(jsonPath("$.permissions[?(@.permission=='USER_MANAGE')].allBuildings", contains(false)))
                .andExpect(jsonPath("$.permissions[?(@.permission=='CLASSROOM_CAMERA_MANAGE')].allBuildings", contains(false)))
                .andExpect(jsonPath("$.permissions[*].permission", not(hasItem("SETTINGS_WRITE"))))
                .andExpect(jsonPath("$.permissions[*].permission", not(hasItem("AUDIT_READ"))))
                .andExpect(jsonPath("$.permissions[*].permission", not(hasItem("SYSACAD_SYNC"))))
                .andExpect(jsonPath("$.permissions[*].permission", not(hasItem("INGEST_RUN"))));
    }

    @Test
    @DisplayName("AUTH-RN-07: lista solo a quienes tienen un rol en sus edificios")
    void listsOnlyItsBuildings() throws Exception {
        Long mine = userWith(SystemRole.AUXILIAR_AULICO, own, foreign);
        Long other = userWith(SystemRole.AUXILIAR_AULICO, foreign);
        Long global = userWith(SystemRole.CONSULTA, (Long) null);
        Long withoutRoles = user(email("sin-roles")).getId();

        admin.perform(get("/v1/users")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", hasItem(mine.intValue())))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(other.intValue()))))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(global.intValue()))))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(withoutRoles.intValue()))))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    @Test
    @DisplayName("AUTH-RN-07: la lista de desactivados y la búsqueda por rol también quedan acotadas")
    void otherListsAreScoped() throws Exception {
        Long other = userWith(SystemRole.AUXILIAR_AULICO, foreign);
        Long mine = userWith(SystemRole.AUXILIAR_AULICO, own);
        disable(mockMvc, other).andExpect(status().isOk());
        disable(mockMvc, mine).andExpect(status().isOk());

        admin.perform(get("/v1/users/disabled")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", contains(mine.intValue())));
        admin.perform(get("/v1/users/with-role").param("role", "AUXILIAR_AULICO").param("buildingId", foreign.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("AUTH-RN-07: crea auxiliares y administradores de su edificio")
    void createsInOwnBuilding() throws Exception {
        for (SystemRole role : List.of(SystemRole.AUXILIAR_AULICO, SystemRole.ADMINISTRADOR)) {
            create(admin, email("nuevo"), role(role, own)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.email").exists());
        }
    }

    @Test
    @DisplayName("AUTH-RN-07: no crea usuarios sin rol, globales ni de otro edificio, y no queda ninguno guardado")
    void cannotCreateBeyondItsScope() throws Exception {
        for (String role : List.of("", role(SystemRole.ADMINISTRADOR, null), role(SystemRole.CONSULTA, null),
                role(SystemRole.AUXILIAR_AULICO, foreign), role(SystemRole.ADMINISTRADOR, foreign))) {
            String email = email("rechazado");
            create(admin, email, role).andExpect(status().isForbidden());
            assertThat(userRepository.existsByEmail(email)).as(role).isFalse();
        }
    }

    @Test
    @DisplayName("AUTH-RN-07: no se da a sí mismo más alcance ni toca los roles de quien no es de su edificio")
    void cannotEscalate() throws Exception {
        Long self = userRepository.findByEmailAndEnabledTrue(adminEmail).orElseThrow().getId();
        Long stranger = userWith(SystemRole.AUXILIAR_AULICO, foreign);
        Long withoutRoles = user(email("sin-roles")).getId();

        assign(admin, self, role(SystemRole.ADMINISTRADOR, null)).andExpect(status().isForbidden());
        assign(admin, self, role(SystemRole.ADMINISTRADOR, foreign)).andExpect(status().isForbidden());
        assign(admin, stranger, role(SystemRole.AUXILIAR_AULICO, own)).andExpect(status().isForbidden());
        assign(admin, withoutRoles, role(SystemRole.AUXILIAR_AULICO, own)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("AUTH-RN-07: quita roles de su edificio, no de otros, y no deja a nadie sin roles")
    void revokesOnlyItsBuilding() throws Exception {
        String email = email("compartido");
        Long id = user(email).getId();
        Long mine = grant(email, SystemRole.AUXILIAR_AULICO, own);
        Long other = grant(email, SystemRole.AUXILIAR_AULICO, foreign);

        admin.perform(delete("/v1/users/{id}/role-assignments/{a}", id, other)).andExpect(status().isForbidden());
        admin.perform(delete("/v1/users/{id}/role-assignments/{a}", id, mine)).andExpect(status().isNoContent());

        Long single = userWith(SystemRole.AUXILIAR_AULICO, own);
        Long last = roleAssignmentRepository.findAllByUserId(single).getFirst().getId();
        admin.perform(delete("/v1/users/{id}/role-assignments/{a}", single, last)).andExpect(status().isUnprocessableEntity());
        mockMvc.perform(delete("/v1/users/{id}/role-assignments/{a}", single, last)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("AUTH-RN-07: desactiva y cierra sesiones solo de quien trabaja únicamente en sus edificios")
    void managesOnlyWholeUsers() throws Exception {
        Long mine = userWith(SystemRole.AUXILIAR_AULICO, own);
        Long shared = userWith(SystemRole.AUXILIAR_AULICO, own, foreign);
        Long global = userWith(SystemRole.ADMINISTRADOR, (Long) null);

        for (Long id : List.of(shared, global)) {
            disable(admin, id).andExpect(status().isForbidden());
            admin.perform(delete("/v1/users/{id}/sessions", id)).andExpect(status().isForbidden());
        }
        admin.perform(delete("/v1/users/{id}/sessions", mine)).andExpect(status().isNoContent());
        disable(admin, mine).andExpect(status().isOk());
    }
}
