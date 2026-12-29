package ar.edu.utn.frc.siga.space;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.space.model.ClassroomResource;
import ar.edu.utn.frc.siga.space.model.ClassroomType;
import ar.edu.utn.frc.siga.space.model.PermissionMode;
import ar.edu.utn.frc.siga.space.model.ResourceType;
import ar.edu.utn.frc.siga.space.model.ResourceValueKind;
import ar.edu.utn.frc.siga.space.repository.ClassroomRepository;
import ar.edu.utn.frc.siga.space.repository.ClassroomResourceRepository;
import ar.edu.utn.frc.siga.space.repository.ResourceTypeRepository;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Import(IntegrationTestData.class)
@DisplayName("Classroom listado con características (integración)")
class ClassroomListApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private IntegrationTestData testData;

    @Autowired
    private ClassroomRepository classroomRepository;

    @Autowired
    private ClassroomResourceRepository classroomResourceRepository;

    @Autowired
    private ResourceTypeRepository resourceTypeRepository;

    private MockMvc auxiliarMockMvc;

    @BeforeEach
    void setUpAuxiliar() {
        auxiliarMockMvc = mockMvcAsAuxiliar("auxiliar@frc.utn.edu.ar");
    }

    @Test
    @DisplayName("GET listado expone recursos, columnas derivadas, observaciones y estado")
    void list_exposesFeatureColumns() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        Classroom classroom = testData.aula(building, tipo, 50);
        classroom.setObservations("Sin ventanas");
        classroomRepository.save(classroom);
        testData.recursoDeAula(classroom, testData.tipoRecurso("Cantidad de PC", ResourceValueKind.COUNT), 25);
        testData.recursoDeAula(classroom,
                testData.tipoRecurso("Proyector", ResourceValueKind.BOOLEAN), 1);
        testData.recursoDeAula(classroom,
                testData.tipoRecurso("Aire acondicionado", ResourceValueKind.BOOLEAN), 0);

        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(classroom.getId().intValue()))
                .andExpect(jsonPath("$.content[0].resources.length()").value(3))
                .andExpect(jsonPath("$.content[0].resources[?(@.name == 'Cantidad de PC')].quantity").value(org.hamcrest.Matchers.hasItem(25)))
                .andExpect(jsonPath("$.content[0].observations").value("Sin ventanas"))
                .andExpect(jsonPath("$.content[0].enabled").value(true))
                .andExpect(jsonPath("$.content[0].permissionMode").value("ALL"))
                .andExpect(jsonPath("$.content[0].allowedDisplay").value("Todas"));
    }

    @Test
    @DisplayName("includeDeactivated=true incluye las no habilitadas con enabled=false")
    void list_includeDeactivated_showsDisabledClassrooms() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        Classroom classroom = testData.aula(building, tipo, 30);
        classroom.deactivate();
        classroomRepository.save(classroom);

        mockMvc.perform(get("/v1/classrooms")
                        .param("buildingId", String.valueOf(building.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == " + classroom.getId() + ")]").isEmpty());

        mockMvc.perform(get("/v1/classrooms")
                        .param("buildingId", String.valueOf(building.getId()))
                        .param("includeDeactivated", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == " + classroom.getId() + ")].enabled").value(false));
    }

    @Test
    @DisplayName("SUBSET con una materia permitida muestra su nombre en allowedDisplay")
    void list_subsetSingleSubject_showsResolvedName() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        Classroom classroom = testData.aula(building, tipo, 40);
        classroom.setPermissionMode(PermissionMode.SUBSET);
        classroomRepository.save(classroom);
        IntegrationTestData.SubjectAndCommission sc = testData.materiaYComision();
        testData.permisoDeAula(classroom, sc.subjectId());

        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].permissionMode").value("SUBSET"))
                .andExpect(jsonPath("$.content[0].allowedDisplay").value("Materia-IT"))
                .andExpect(jsonPath("$.content[0].permissionTargets[0].targetId").value(sc.subjectId().intValue()))
                .andExpect(jsonPath("$.content[0].permissionTargets[0].name").value("Materia-IT"))
                .andExpect(jsonPath("$.content[0].permissionTargets[0].specialtyName")
                        .value(org.hamcrest.Matchers.startsWith("Especialidad-")))
                .andExpect(jsonPath("$.content[0].permissionTargets[0].specialtyCode").isNumber())
                .andExpect(jsonPath("$.content[0].permissionTargets[0].studyPlanCode").isNumber());
    }

    @Test
    @DisplayName("sort=resources ordena por cantidad total de recursos en todas las páginas, y sin equipamiento cuenta 0")
    void list_sortByResources_ordersByTotalQuantity() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        ResourceType computers = testData.tipoRecurso("Cantidad de PC", ResourceValueKind.COUNT);
        ResourceType projector = testData.tipoRecurso("Proyector", ResourceValueKind.BOOLEAN);
        Classroom many = testData.aula(building, tipo, 50);
        testData.recursoDeAula(many, computers, 25);
        testData.recursoDeAula(many, projector, 1);
        Classroom none = testData.aula(building, tipo, 50);
        ResourceType retired = testData.tipoRecurso("Televisor " + IntegrationTestData.nextSeq(), ResourceValueKind.COUNT);
        testData.recursoDeAula(none, retired, 500);
        retired.deactivate();
        resourceTypeRepository.save(retired);
        Classroom one = testData.aula(building, tipo, 50);
        testData.recursoDeAula(one, projector, 9);
        ClassroomResource removed = testData.recursoDeAula(one, computers, 90);
        removed.deactivate();
        classroomResourceRepository.save(removed);
        Classroom alsoNone = testData.aula(building, tipo, 50);
        int[] ascending = {none.getId().intValue(), alsoNone.getId().intValue(), one.getId().intValue(), many.getId().intValue()};
        int[] descending = {many.getId().intValue(), one.getId().intValue(), none.getId().intValue(), alsoNone.getId().intValue()};

        for (int page = 0; page < 4; page++) {
            byResources(building, "asc", page).andExpect(jsonPath("$.content[0].id").value(ascending[page]))
                    .andExpect(jsonPath("$.page.totalElements").value(4));
            byResources(building, "desc", page).andExpect(jsonPath("$.content[0].id").value(descending[page]));
        }
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "aula").param("sort", "resources,desc"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "proyector").param("sort", "resources,asc"))
                .andExpect(jsonPath("$.content[*].id").value(contains(one.getId().intValue(), many.getId().intValue())));
    }

    private ResultActions byResources(Building building, String direction, int page) throws Exception {
        return mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                .param("sort", "resources," + direction).param("size", "1").param("page", String.valueOf(page)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("sort por campo no permitido responde 400")
    void list_invalidSort_returns400() throws Exception {
        mockMvc.perform(get("/v1/classrooms").param("sort", "capacidad"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("AUXILIAR_AULICO puede leer el listado")
    void list_auxiliarRole_allowed() throws Exception {
        auxiliarMockMvc.perform(get("/v1/classrooms"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("q busca sin acentos y con errores de tipeo en observaciones y recursos, combinado con otros filtros")
    void list_q_matchesObservationsAndResourcesTolerantly() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        Classroom conProyector = testData.aula(building, tipo, 50);
        conProyector.setObservations("Ventilación deficiente");
        classroomRepository.save(conProyector);
        testData.recursoDeAula(conProyector, testData.tipoRecurso("Proyector", ResourceValueKind.BOOLEAN), 1);
        Classroom otra = testData.aula(building, tipo, 40);

        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "ventilacion"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(conProyector.getId().intValue()));
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "proyctor ventilacion"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "proyector").param("capacityMax", "45"))
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("q", "  "))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    @Test
    @DisplayName("ESP-RN-03: resourceTypeIds devuelve solo las aulas que tienen todo el equipamiento pedido")
    void list_resourceTypeIds_requiresEveryResource() throws Exception {
        Building building = testData.edificio();
        ClassroomType tipo = testData.tipoAulaPorDefecto();
        ResourceType proyector = testData.tipoRecurso("Proyector " + IntegrationTestData.nextSeq(), ResourceValueKind.BOOLEAN);
        ResourceType pcs = testData.tipoRecurso("Cantidad de PC " + IntegrationTestData.nextSeq(), ResourceValueKind.COUNT);
        Classroom completa = testData.aula(building, tipo, 50);
        testData.recursoDeAula(completa, proyector, 1);
        testData.recursoDeAula(completa, pcs, 20);
        Classroom sinPcs = testData.aula(building, tipo, 40);
        testData.recursoDeAula(sinPcs, proyector, 1);
        testData.recursoDeAula(sinPcs, pcs, 0);
        testData.aula(building, tipo, 30);

        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("resourceTypeIds", String.valueOf(proyector.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mockMvc.perform(get("/v1/classrooms").param("buildingId", String.valueOf(building.getId()))
                        .param("resourceTypeIds", proyector.getId() + "," + pcs.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(completa.getId().intValue()));
    }
}
