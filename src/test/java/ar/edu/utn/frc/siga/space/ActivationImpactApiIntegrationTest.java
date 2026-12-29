package ar.edu.utn.frc.siga.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequest;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.repository.RoomRequestRepository;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.space.repository.ClassroomRepository;
import ar.edu.utn.frc.siga.testsupport.AbstractDeactivationIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayName("ESP-RN-05: impacto de desactivar y activar")
class ActivationImpactApiIntegrationTest extends AbstractDeactivationIntegrationTest {

    @Autowired
    private ClassroomRepository classroomRepository;
    @Autowired
    private RoomRequestRepository roomRequestRepository;

    private void deactivateBuilding(Building building) throws Exception {
        mockMvc.perform(delete("/v1/buildings/{id}/activation", building.getId())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("desactivar un edificio cuenta las aulas que se ofrecían, igual en la vista previa y en la baja")
    void countsClassroomsThatStopBeingOffered() throws Exception {
        Building building = testData.edificio();
        testData.aula(building);
        testData.aula(building);
        classroomRepository.softDelete(testData.aula(building));

        String impact = mockMvc.perform(get("/v1/buildings/{id}/deactivation-impact", building.getId()))
                .andExpect(jsonPath("$.classrooms").value(2))
                .andReturn().getResponse().getContentAsString();
        String applied = mockMvc.perform(delete("/v1/buildings/{id}/activation", building.getId()))
                .andReturn().getResponse().getContentAsString();

        assertThat(applied).isEqualTo(impact);
        mockMvc.perform(get("/v1/buildings/{id}/deactivation-impact", building.getId()))
                .andExpect(jsonPath("$.classrooms").value(0));
    }

    @Test
    @DisplayName("desactivar un aula cuenta 1; si ya estaba desactivada, 0")
    void countsTheClassroomOnce() throws Exception {
        Classroom classroom = testData.aula(testData.edificio());

        classroomImpact(classroom).andExpect(jsonPath("$.classrooms").value(1));
        deactivateClassroom(classroom).andExpect(jsonPath("$.classrooms").value(1));
        deactivateClassroom(classroom).andExpect(jsonPath("$.classrooms").value(0));
    }

    @Test
    @DisplayName("cada pedido afectado trae su comisión y el número y edificio del aula que pide")
    void affectedRequestsAreReadable() throws Exception {
        Building building = testData.edificio();
        Classroom classroom = testData.aula(building);
        var sc = testData.materiaYComision();
        RoomRequest request = testData.solicitudDeAula(RoomRequestType.ONE_TIME_ROOM_CHANGE, sc.subjectId());
        testData.itemDePedido(request, sc.commissionId(), futureMonday(), RoomRequestStatus.NEW)
                .addPreference(classroom.getId());
        roomRequestRepository.save(request);
        String courseCode = jdbc.queryForObject("select codigo_curso from comision where id_comision = ?", String.class,
                sc.commissionId());

        classroomImpact(classroom)
                .andExpect(jsonPath("$.affectedRoomRequests").value(1))
                .andExpect(jsonPath("$.visibleRoomRequests[0].commissionCode").value(courseCode))
                .andExpect(jsonPath("$.visibleRoomRequests[0].classrooms.length()").value(1))
                .andExpect(jsonPath("$.visibleRoomRequests[0].classrooms[0].id").value(classroom.getId()))
                .andExpect(jsonPath("$.visibleRoomRequests[0].classrooms[0].roomNumber").value(classroom.getRoomNumber()))
                .andExpect(jsonPath("$.visibleRoomRequests[0].classrooms[0].buildingName").value(building.getName()));
    }

    @Test
    @DisplayName("activar un edificio: vuelven sus aulas activas y las clases que perdieron el aula siguen sin una")
    void activatingABuilding() throws Exception {
        Building building = testData.edificio();
        Classroom first = testData.aula(building);
        testData.aula(building);
        Classroom deactivated = testData.aula(building);
        allocatedOccurrence(first, futureMonday());
        Long reallocated = allocatedOccurrence(first, futureMonday().plusWeeks(1));
        allocatedOccurrence(deactivated, futureMonday());
        deactivateClassroom(deactivated).andExpect(status().isOk());
        deactivateBuilding(building);
        allocate(reallocated, testData.aula(testData.edificio())).andExpect(status().isCreated());

        mockMvc.perform(get("/v1/buildings/{id}/activation-impact", building.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classrooms").value(2))
                .andExpect(jsonPath("$.stillDeactivated").value(1))
                .andExpect(jsonPath("$.classesWithoutRoom").value(1));
    }

    @Test
    @DisplayName("activar un edificio que ya está activo no cambia nada; 404 si no existe")
    void activatingAnActiveBuilding() throws Exception {
        Building building = testData.edificio();
        testData.aula(building);

        mockMvc.perform(get("/v1/buildings/{id}/activation-impact", building.getId()))
                .andExpect(jsonPath("$.classrooms").value(0))
                .andExpect(jsonPath("$.stillDeactivated").value(0))
                .andExpect(jsonPath("$.classesWithoutRoom").value(0));
        mockMvc.perform(get("/v1/buildings/{id}/activation-impact", 999_999_999L)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("activar un aula: si su edificio sigue desactivado, no vuelve a ofrecerse")
    void activatingAClassroom() throws Exception {
        Building building = testData.edificio();
        Classroom classroom = testData.aula(building);
        allocatedOccurrence(classroom, futureMonday());
        deactivateClassroom(classroom).andExpect(status().isOk());

        mockMvc.perform(get("/v1/classrooms/{id}/activation-impact", classroom.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classrooms").value(1))
                .andExpect(jsonPath("$.stillDeactivated").value(0))
                .andExpect(jsonPath("$.classesWithoutRoom").value(1));

        deactivateBuilding(building);
        mockMvc.perform(get("/v1/classrooms/{id}/activation-impact", classroom.getId()))
                .andExpect(jsonPath("$.classrooms").value(0))
                .andExpect(jsonPath("$.stillDeactivated").value(1));
    }

    @Test
    @DisplayName("el impacto de activar un aula de otro edificio responde 404 a un auxiliar")
    void activationImpactOutOfScope() throws Exception {
        Classroom classroom = testData.aula(testData.edificio());

        String url = "/v1/classrooms/{id}/activation-impact";
        mockMvcAsScoped("auxiliar.ajeno@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING,
                testData.edificio().getId()).perform(get(url, classroom.getId())).andExpect(status().isNotFound());
        mockMvcAsScoped("auxiliar.propio@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING,
                classroom.getBuilding().getId()).perform(get(url, classroom.getId())).andExpect(status().isOk());
    }
}
