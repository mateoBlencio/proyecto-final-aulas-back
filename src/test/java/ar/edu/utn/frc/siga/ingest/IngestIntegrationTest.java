package ar.edu.utn.frc.siga.ingest;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.academic.model.AcademicPeriod;
import ar.edu.utn.frc.siga.academic.model.Commission;
import ar.edu.utn.frc.siga.academic.model.StudyPlan;
import ar.edu.utn.frc.siga.academic.model.Subject;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.repository.AcademicPeriodRepository;
import ar.edu.utn.frc.siga.academic.repository.CommissionRepository;
import ar.edu.utn.frc.siga.academic.repository.SpecialtyRepository;
import ar.edu.utn.frc.siga.allocation.model.Allocation;
import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.events.model.Occurrence;
import ar.edu.utn.frc.siga.events.model.OccurrenceStatus;
import ar.edu.utn.frc.siga.events.repository.AcademicEventRepository;
import ar.edu.utn.frc.siga.allocation.repository.AllocationRepository;
import ar.edu.utn.frc.siga.events.repository.OccurrenceRepository;
import ar.edu.utn.frc.siga.ingest.ExcelTestWorkbooks.DataRow;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.space.repository.BuildingRepository;
import ar.edu.utn.frc.siga.space.repository.ClassroomRepository;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MvcResult;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(IntegrationTestData.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@DisplayName("Excel Import (integración)")
class IngestIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private SpecialtyRepository specialtyRepository;
    @Autowired
    private CommissionRepository commissionRepository;
    @Autowired
    private AcademicPeriodRepository academicPeriodRepository;
    @Autowired
    private BuildingRepository buildingRepository;
    @Autowired
    private ClassroomRepository classroomRepository;
    @Autowired
    private AcademicEventRepository eventRepository;
    @Autowired
    private OccurrenceRepository occurrenceRepository;
    @Autowired
    private AllocationRepository allocationRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private IntegrationTestData integrationTestData;

    private DataRow uniqueRow(String buildingName) {
        long seq = IntegrationTestData.nextSeq();
        int code = (int) seq;
        return DataRow.builder()
                .courseCode("6" + seq)
                .commissionNumber(1)
                .roomNumber(code)
                .buildingName(buildingName)
                .day("Lunes")
                .termType("Anual")
                .startTime(1830)
                .endTime(2000)
                .durationMinutes(null)
                .specialtyCode(code)
                .studyPlanCode(code)
                .subjectCode(code)
                .subjectName("Materia-IT-" + seq)
                .enrolledCount(5)
                .build();
    }

    private List<Integer> imports() {
        return jdbcTemplate.queryForList("SELECT eventos FROM importacion_planilla ORDER BY id_importacion",
                Integer.class);
    }

    private String uniqueBuilding() {
        return "Edificio-IT-" + IntegrationTestData.nextSeq();
    }

    private void seedCatalog(DataRow row) {
        var specialty = integrationTestData.especialidad(row.specialtyCode());
        var plan = integrationTestData.planDeEstudio(row.studyPlanCode(), specialty);
        Subject subject = integrationTestData.materia(row.subjectCode(), row.subjectName(), plan, row.termType());
        var building = integrationTestData.edificioConNombre(row.buildingName());
        integrationTestData.aulaConNumero((Integer) row.roomNumber(), building,
                integrationTestData.tipoAulaPorDefecto(), row.enrolledCount());

        int year = 2026;
        TermType termType = TermType.fromLabel(row.termType()).orElseThrow();
        AcademicPeriod period = integrationTestData.periodoAcademico(year, termType);
        Commission commission = integrationTestData.comision(row.courseCode(), period);
        integrationTestData.materiaComision(subject, commission, row.enrolledCount());
        integrationTestData.eventoRecurrente(subject.getId(), commission.getId(), DayOfWeek.MONDAY,
                LocalTime.of(18, 30), 90, termType.startDate(year), termType.endDate(year), row.enrolledCount());
    }

    @Test
    @DisplayName("POST /v1/imports: las revisiones de las asignaciones llevan la descripción con el nombre del archivo, no la del reallocate anidado")
    void importExcel_revisionsCarryFilenameDescription() throws Exception {
        DataRow row = uniqueRow(uniqueBuilding());
        seedCatalog(row);
        String filename = "planilla-auditoria-" + IntegrationTestData.nextSeq() + ".xlsx";

        mockMvc.perform(multipart("/v1/imports")
                        .file(ExcelTestWorkbooks.validTemplate().withDataRow(row).toMultipartFile(filename)))
                .andExpect(status().isOk());

        Classroom classroom = classroomRepository.findAllByRoomNumberAndDeletedAtIsNull((Integer) row.roomNumber()).getFirst();
        List<String> descriptions = jdbcTemplate.queryForList(
                "SELECT DISTINCT r.descripcion FROM revinfo r JOIN asignacion_aula_aud a ON a.rev = r.rev "
                        + "WHERE a.id_aula = ?", String.class, classroom.getId());
        assertThat(descriptions).containsExactly("Importación de eventos desde archivo " + filename);
    }

    @Test
    @DisplayName("POST /v1/imports importa 2 filas válidas y persiste toda la cadena académica y de asignación, incluidas fechas pasadas")
    void importExcel_validRows_persistsFullChain() throws Exception {
        DataRow row1 = uniqueRow(uniqueBuilding());
        DataRow row2 = uniqueRow(uniqueBuilding());
        seedCatalog(row1);
        seedCatalog(row2);

        long commissionsBefore = commissionRepository.count();
        long eventsBefore = eventRepository.count();

        var workbook = ExcelTestWorkbooks.validTemplate().withDataRow(row1).withDataRow(row2);
        mockMvc.perform(multipart("/v1/imports/preview").file(workbook.toMultipartFile())).andExpect(status().isOk());
        int importsBefore = imports().size();

        MvcResult result = mockMvc.perform(multipart("/v1/imports").file(workbook.toMultipartFile()))
                .andExpect(status().isOk())
                .andReturn();

        IngestResultDto response = objectMapper.readValue(
                result.getResponse().getContentAsString(), IngestResultDto.class);
        assertThat(response.processedRows()).isEqualTo(2);
        assertThat(imports()).as("la vista previa no cuenta").hasSize(importsBefore + 1).last().isEqualTo(2);

        assertThat(commissionRepository.count()).isEqualTo(commissionsBefore);
        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
        assertThat(academicPeriodRepository.findByYearAndSemester(2026, TermType.ANUAL.getSemester())).isPresent();

        Classroom classroom1 = classroomRepository.findAllByRoomNumberAndDeletedAtIsNull((Integer) row1.roomNumber()).getFirst();
        assertThat(classroom1.getCapacity()).isEqualTo(row1.enrolledCount());

        Long eventId1 = jdbcTemplate.queryForObject(
                "SELECT o.id_evento_academico FROM ocurrencia o " +
                        "JOIN asignacion_aula a ON a.id_ocurrencia = o.id_ocurrencia " +
                        "WHERE a.id_aula = ? LIMIT 1",
                Long.class, classroom1.getId());
        assert eventId1 != null;
        assertThat(eventRepository.existsById(eventId1)).isTrue();

        List<Occurrence> occurrences1 = occurrenceRepository.findByEvent_Id(eventId1);
        assertThat(occurrences1).isNotEmpty();
        assertThat(occurrences1).allSatisfy(o -> assertThat(o.getStatus()).isEqualTo(OccurrenceStatus.NEEDS_ROOM));
        assertThat(occurrences1).anySatisfy(o -> assertThat(o.getDate()).isBefore(LocalDate.now()));

        List<Allocation> allocations1 = allocationRepository.findByOccurrenceIdIn(
                occurrences1.stream().map(Occurrence::getId).toList());
        assertThat(allocations1).hasSameSizeAs(occurrences1);
        assertThat(allocations1).allSatisfy(a -> {
            assertThat(a.getSource()).isEqualTo(AllocationSource.IMPORTED);
            assertThat(a.getClassroomId()).isEqualTo(classroom1.getId());
        });
    }

    @Test
    @DisplayName("Reimportar el mismo archivo es idempotente: reusa entidades y asignaciones, sin duplicar")
    void importExcel_sameFileTwice_isIdempotent() throws Exception {
        DataRow row = uniqueRow(uniqueBuilding());
        seedCatalog(row);
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate().withDataRow(row).toMultipartFile();

        mockMvc.perform(multipart("/v1/imports").file(file)).andExpect(status().isOk());

        long specialtiesAfterFirst = specialtyRepository.count();
        long eventsAfterFirst = eventRepository.count();
        long occurrencesAfterFirst = occurrenceRepository.count();
        long allocationsAfterFirst = allocationRepository.count();
        long classroomsAfterFirst = classroomRepository.count();

        MvcResult second = mockMvc.perform(multipart("/v1/imports").file(file))
                .andExpect(status().isOk())
                .andReturn();

        IngestResultDto response = objectMapper.readValue(
                second.getResponse().getContentAsString(), IngestResultDto.class);
        assertThat(response.processedRows()).isEqualTo(1);
        assertThat(imports()).as("reimportar sin cambios también queda").endsWith(1, 1);

        assertThat(specialtyRepository.count()).isEqualTo(specialtiesAfterFirst);
        assertThat(eventRepository.count()).isEqualTo(eventsAfterFirst);
        assertThat(occurrenceRepository.count()).isEqualTo(occurrencesAfterFirst);
        assertThat(allocationRepository.count()).isEqualTo(allocationsAfterFirst);
        assertThat(classroomRepository.count()).isEqualTo(classroomsAfterFirst);
    }

    @Test
    @DisplayName("Header roto (hoja 'Hoja1' inexistente) responde 422 y no persiste nada")
    void importExcel_brokenHeader_returns422AndPersistsNothing() throws Exception {
        long eventsBefore = eventRepository.count();
        long classroomsBefore = classroomRepository.count();
        long buildingsBefore = buildingRepository.count();

        var workbook = ExcelTestWorkbooks.validTemplate()
                .withDataRow(uniqueRow(uniqueBuilding()))
                .renameSheet("OtraHoja");

        mockMvc.perform(multipart("/v1/imports").file(workbook.toMultipartFile()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Falta la hoja 'Hoja1'"));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
        assertThat(classroomRepository.count()).isEqualTo(classroomsBefore);
        assertThat(buildingRepository.count()).isEqualTo(buildingsBefore);
    }

    @Test
    @DisplayName("IMP-RN-01: una fila inválida no frena la importación: se informa y la válida se importa")
    void importExcel_secondRowInvalid_importsTheFirst() throws Exception {
        int year = 3104;
        DataRow validRow = uniqueRow(uniqueBuilding());
        SharedCatalog catalog = seedSharedCatalog(validRow, year);
        seedSubjectWithoutEvent(validRow, catalog.plan(), year);
        DataRow invalidRow = otherSubjectSameRoom(validRow).toBuilder().day("Marciano").endTime(700).build();
        long eventsBefore = eventRepository.count();

        mockMvc.perform(multipart("/v1/imports").file(ExcelTestWorkbooks.validTemplate(year)
                        .withDataRow(validRow).withDataRow(invalidRow).toMultipartFile()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.importedRows").value(1))
                .andExpect(jsonPath("$.issues[0].row").value(8))
                .andExpect(jsonPath("$.issues[0].column").value("Día"))
                .andExpect(jsonPath("$.issues[0].value").value("Marciano"))
                .andExpect(jsonPath("$.issues[0].severity").value("ERROR"))
                .andExpect(jsonPath("$.issues[1].value").value("07:00"))
                .andExpect(jsonPath("$.issues[1].message").value("Es anterior a la hora de inicio"));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
    }

    @Test
    @DisplayName("IMP-RN-02: la revisión previa informa lo mismo que después hace la importación y no guarda nada")
    void previewExcel_persistsNothing() throws Exception {
        int year = 3105;
        DataRow first = uniqueRow(uniqueBuilding());
        SharedCatalog catalog = seedSharedCatalog(first, year);
        seedSubjectWithoutEvent(first, catalog.plan(), year);
        DataRow overlapping = otherSubjectSameRoom(first).toBuilder().startTime(1900).endTime(2100).build();
        seedSubjectWithoutEvent(overlapping, catalog.plan(), year);
        DataRow otherTerm = first.toBuilder().termType("1 Cuat.").build();
        var file = ExcelTestWorkbooks.validTemplate(year).withDataRow(first).withDataRow(overlapping)
                .withDataRow(otherTerm).withBlankCell(6, 15).toMultipartFile("horarios.xlsx");
        long eventsBefore = eventRepository.count();
        long occurrencesBefore = occurrenceRepository.count();
        long revisionsBefore = revisions();

        mockMvc.perform(multipart("/v1/imports/preview").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("horarios.xlsx"))
                .andExpect(jsonPath("$.totalRows").value(3))
                .andExpect(jsonPath("$.importableRows").value(1))
                .andExpect(jsonPath("$.classrooms").value(1))
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].row").value(7))
                .andExpect(jsonPath("$.rows[0].subject").value(first.subjectName()))
                .andExpect(jsonPath("$.rows[0].enrolled").value(0))
                .andExpect(jsonPath("$.issues.length()").value(3))
                .andExpect(jsonPath("$.issues[0].severity").value("WARNING"))
                .andExpect(jsonPath("$.issues[1].message").value("Se superpone con la fila 7"))
                .andExpect(jsonPath("$.issues[2].column").value("Curso"));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
        assertThat(occurrenceRepository.count()).isEqualTo(occurrencesBefore);
        assertThat(revisions()).isEqualTo(revisionsBefore);
        assertThat(academicPeriodRepository.findByYearAndSemester(year, 1)).isEmpty();

        mockMvc.perform(multipart("/v1/imports").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedRows").value(1))
                .andExpect(jsonPath("$.issues.length()").value(3));
        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
    }

    private long revisions() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM revinfo", Long.class);
    }

    private record SharedCatalog(StudyPlan plan, Building building) {
    }

    /** Especialidad, plan, edificio, aula y período del año; sin materia ni evento, que los crea la importación. */
    private SharedCatalog seedSharedCatalog(DataRow row, int year) {
        var specialty = integrationTestData.especialidad(row.specialtyCode());
        StudyPlan plan = integrationTestData.planDeEstudio(row.studyPlanCode(), specialty);
        Building building = integrationTestData.edificioConNombre(row.buildingName());
        integrationTestData.aulaConNumero((Integer) row.roomNumber(), building,
                integrationTestData.tipoAulaPorDefecto(), row.enrolledCount());
        integrationTestData.periodoAcademico(year, TermType.ANUAL);
        return new SharedCatalog(plan, building);
    }

    /** Materia y comisión de la fila, sin evento: la importación lo crea. */
    private void seedSubjectWithoutEvent(DataRow row, StudyPlan plan, int year) {
        Subject subject = integrationTestData.materia(row.subjectCode(), row.subjectName(), plan, row.termType());
        AcademicPeriod period = integrationTestData.periodoAcademico(year, TermType.ANUAL);
        Commission commission = integrationTestData.comision(row.courseCode(), period);
        integrationTestData.materiaComision(subject, commission, row.enrolledCount());
    }

    private DataRow otherSubjectSameRoom(DataRow row) {
        long seq = IntegrationTestData.nextSeq();
        return row.toBuilder()
                .courseCode("6" + seq)
                .subjectCode((int) seq)
                .subjectName("Materia-IT-" + seq)
                .build();
    }

    private long allocationsInClassroom(Classroom classroom) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM asignacion_aula WHERE id_aula = ?", Long.class, classroom.getId());
        return count == null ? 0 : count;
    }

    @Test
    @DisplayName("IMP-RN-01: la fila que choca con una clase ya cargada queda afuera, no crea su evento y las demás se importan")
    void importExcel_allocationConflict_leavesTheRowOut() throws Exception {
        int year = 3101;
        DataRow blocker = uniqueRow(uniqueBuilding());
        SharedCatalog catalog = seedSharedCatalog(blocker, year);
        seedSubjectWithoutEvent(blocker, catalog.plan(), year);
        DataRow clashing = otherSubjectSameRoom(blocker);
        seedSubjectWithoutEvent(clashing, catalog.plan(), year);
        mockMvc.perform(multipart("/v1/imports")
                        .file(ExcelTestWorkbooks.validTemplate(year).withDataRow(blocker).toMultipartFile()))
                .andExpect(status().isOk());
        DataRow free = otherSubjectSameRoom(blocker).toBuilder().startTime(800).endTime(930).build();
        seedSubjectWithoutEvent(free, catalog.plan(), year);
        long eventsBefore = eventRepository.count();

        mockMvc.perform(multipart("/v1/imports").file(ExcelTestWorkbooks.validTemplate(year)
                        .withDataRow(clashing).withDataRow(free).toMultipartFile()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedRows").value(1))
                .andExpect(jsonPath("$.issues.length()").value(1))
                .andExpect(jsonPath("$.issues[0].row").value(7))
                .andExpect(jsonPath("$.issues[0].column").value("Aula"));

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
    }

    @Test
    @DisplayName("ING-ATOM: una fila con aula inexistente responde 200, queda en skippedRows y el resto se persiste")
    void importExcel_unknownClassroom_skipsRowAndPersistsTheRest() throws Exception {
        int year = 3102;
        DataRow valid = uniqueRow(uniqueBuilding());
        SharedCatalog catalog = seedSharedCatalog(valid, year);
        seedSubjectWithoutEvent(valid, catalog.plan(), year);
        DataRow unknownRoom = otherSubjectSameRoom(valid).toBuilder().roomNumber(((Integer) valid.roomNumber()) + 900_000).build();
        seedSubjectWithoutEvent(unknownRoom, catalog.plan(), year);
        long eventsBefore = eventRepository.count();

        MvcResult result = mockMvc.perform(multipart("/v1/imports")
                        .file(ExcelTestWorkbooks.validTemplate(year).withDataRow(valid).withDataRow(unknownRoom).toMultipartFile()))
                .andExpect(status().isOk())
                .andReturn();

        IngestResultDto response = objectMapper.readValue(
                result.getResponse().getContentAsString(), IngestResultDto.class);
        assertThat(response.processedRows()).isEqualTo(1);
        assertThat(response.skippedRows()).hasSize(1);
        assertThat(response.skippedRows().getFirst().row()).isEqualTo(8);
        assertThat(response.rowWarnings()).isEmpty();
        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        Classroom classroom = classroomRepository.findAllByRoomNumberAndDeletedAtIsNull((Integer) valid.roomNumber()).getFirst();
        assertThat(allocationsInClassroom(classroom)).isPositive();
    }

    @Test
    @DisplayName("ING-01: dos filas del mismo evento con aulas distintas responden 200 con una advertencia por fila y sin asignación")
    void importExcel_sameEventTwoClassrooms_warnsEachRowAndAllocatesNothing() throws Exception {
        int year = 3103;
        DataRow rowInFirstRoom = uniqueRow(uniqueBuilding());
        SharedCatalog catalog = seedSharedCatalog(rowInFirstRoom, year);
        seedSubjectWithoutEvent(rowInFirstRoom, catalog.plan(), year);
        int secondRoomNumber = ((Integer) rowInFirstRoom.roomNumber()) + 900_000;
        integrationTestData.aulaConNumero(secondRoomNumber, catalog.building(),
                integrationTestData.tipoAulaPorDefecto(), rowInFirstRoom.enrolledCount());
        DataRow rowInSecondRoom = rowInFirstRoom.toBuilder().roomNumber(secondRoomNumber).build();
        long eventsBefore = eventRepository.count();

        MvcResult result = mockMvc.perform(multipart("/v1/imports")
                        .file(ExcelTestWorkbooks.validTemplate(year)
                                .withDataRow(rowInFirstRoom).withDataRow(rowInSecondRoom).toMultipartFile()))
                .andExpect(status().isOk())
                .andReturn();

        IngestResultDto response = objectMapper.readValue(
                result.getResponse().getContentAsString(), IngestResultDto.class);
        assertThat(response.processedRows()).isEqualTo(2);
        assertThat(response.skippedRows()).isEmpty();
        assertThat(response.rowWarnings()).extracting(w -> w.row()).containsExactly(7, 8);
        assertThat(response.rowWarnings()).allSatisfy(w -> assertThat(w.message())
                .contains("la misma clase en otra aula").contains("se carga sin aula"));
        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        Classroom firstRoom = classroomRepository
                .findAllByRoomNumberAndDeletedAtIsNull((Integer) rowInFirstRoom.roomNumber()).getFirst();
        Classroom secondRoom = classroomRepository.findAllByRoomNumberAndDeletedAtIsNull(secondRoomNumber).getFirst();
        assertThat(allocationsInClassroom(firstRoom)).isZero();
        assertThat(allocationsInClassroom(secondRoom)).isZero();
    }
}
