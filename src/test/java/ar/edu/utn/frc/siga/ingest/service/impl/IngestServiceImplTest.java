package ar.edu.utn.frc.siga.ingest.service.impl;

import ar.edu.utn.frc.siga.ingest.repository.ImportLogRepository;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.siga.academic.dto.response.AcademicPeriodResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SpecialtyResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.StudyPlanResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectCommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.service.AcademicPeriodService;
import ar.edu.utn.frc.siga.academic.service.CommissionService;
import ar.edu.utn.frc.siga.academic.service.SpecialtyService;
import ar.edu.utn.frc.siga.academic.service.StudyPlanService;
import ar.edu.utn.frc.siga.academic.service.SubjectCommissionService;
import ar.edu.utn.frc.siga.academic.service.SubjectService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.events.dto.request.CreateRecurringEventRequestDto;
import ar.edu.utn.frc.siga.events.dto.response.RecurringEventResponseDto;
import ar.edu.utn.frc.siga.events.model.EventType;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.OccurrenceBoardService;
import ar.edu.utn.frc.siga.allocation.exception.AllocationConflictException;
import ar.edu.utn.frc.siga.audit.internal.AuditDescriptionProbe;
import ar.edu.utn.frc.siga.common.dto.FindOrCreateResult;
import ar.edu.utn.frc.siga.common.security.SystemScope;
import ar.edu.utn.frc.siga.ingest.ExcelTestWorkbooks;
import ar.edu.utn.frc.siga.ingest.ExcelTestWorkbooks.DataRow;
import ar.edu.utn.frc.siga.allocation.dto.response.EventOverlapDto;
import ar.edu.utn.frc.siga.allocation.exception.ReallocationConflictException;
import ar.edu.utn.frc.siga.ingest.dto.ImportPreviewDto;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.mapper.ExcelRowMapper;
import ar.edu.utn.frc.siga.ingest.source.impl.ExcelIngestSource;
import ar.edu.utn.frc.siga.ingest.validator.ExcelTemplateValidator;
import ar.edu.utn.frc.siga.space.dto.response.BuildingResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
@DisplayName("IngestServiceImpl")
class IngestServiceImplTest {

    @Mock
    private SpecialtyService specialtyService;
    @Mock
    private StudyPlanService studyPlanService;
    @Mock
    private SubjectService subjectService;
    @Mock
    private AcademicPeriodService academicPeriodService;
    @Mock
    private CommissionService commissionService;
    @Mock
    private SubjectCommissionService subjectCommissionService;
    @Mock
    private AcademicEventService academicEventService;
    @Mock
    private AllocationService allocationService;

    @Mock
    private OccurrenceBoardService occurrenceBoardService;
    @Mock
    private BuildingService buildingService;
    @Mock
    private ClassroomService classroomService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private IngestServiceImpl service;

    @BeforeEach
    void setUp() {
        IngestRowResolver rowResolver = new IngestRowResolver(specialtyService, studyPlanService, subjectService,
            academicPeriodService, commissionService, subjectCommissionService,
            buildingService, classroomService);
        IngestRowBatchProcessor batchProcessor = new IngestRowBatchProcessor(rowResolver, academicEventService);
        ExcelIngestSource excelSource = new ExcelIngestSource(new ExcelTemplateValidator(), new ExcelRowMapper());
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new IngestServiceImpl(List.of(excelSource), batchProcessor, allocationService,
            occurrenceBoardService, mock(ImportLogRepository.class), transactionManager);
    }

    @Test
    @DisplayName("fila válida: busca catálogo y encadena find-or-create de período/find de comisión/materia-comisión con las claves correctas")
    void cadenaCompletaDeResolucion() {
        stubHappyPath(DataRow.defaultRow());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isEqualTo(1);
        assertThat(result.periodsCreated()).isEqualTo(1);

        verify(specialtyService).findBySpecialtyCode(1);
        verify(studyPlanService).findByPlanCodeAndSpecialtyCode(1, 1);
        verify(subjectService).findByCodeAndStudyPlan(100, 1, 1);
        verify(academicPeriodService).findOrCreate(2026, TermType.ANUAL);
        verify(commissionService).findByCourseAndPeriod("6301", 2026, 0);
        verify(subjectCommissionService).findBySubjectAndCommission(10L, 20L);
        verify(buildingService).findByName("Edificio Central");
        verify(classroomService).findByRoomNumberAndBuilding(105, 5L);

        ArgumentCaptor<List<CreateRecurringEventRequestDto>> eventCaptor =
            ArgumentCaptor.forClass(List.class);
        verify(academicEventService).findOrCreateRecurringEvents(eventCaptor.capture());
        CreateRecurringEventRequestDto eventDto = eventCaptor.getValue().getFirst();
        assertThat(eventDto.subjectId()).isEqualTo(10L);
        assertThat(eventDto.commissionId()).isEqualTo(20L);
        assertThat(eventDto.dayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(eventDto.startDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(eventDto.endDate()).isEqualTo(LocalDate.of(2026, 11, 30));

        ArgumentCaptor<AllocationCommand> allocationCaptor = ArgumentCaptor.forClass(AllocationCommand.class);
        verify(allocationService).reallocate(allocationCaptor.capture());
        AllocationItem item = allocationCaptor.getValue().items().getFirst();
        assertThat(item.target()).isEqualTo(new AllocationTarget.Event(1L));
        assertThat(item.classroomId()).isEqualTo(5L);
        assertThat(allocationCaptor.getValue().observation()).isEqualTo("Importado de Excel");
    }

    @Test
    @DisplayName("IngestCache dedupea: dos filas de la misma especialidad → findBySpecialtyCode se llama una sola vez")
    void cacheDedupeaEspecialidadRepetida() {
        SpecialtyResponseDto specialty = new SpecialtyResponseDto(1, "Ingeniería en Sistemas", "Ing. Sist.");
        when(specialtyService.findBySpecialtyCode(1)).thenReturn(specialty);
        stubRestOfChain(specialty, 100, "Análisis Matemático", 20L,
            "6301", 30L, 105, 5L, 1L);
        stubForSecondSubject(specialty);

        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026)
            .withValidDataRow()
            .withDataRow(DataRow.defaultRow().toBuilder().subjectCode(101).subjectName("Álgebra").build())
            .toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isEqualTo(2);
        verify(specialtyService, times(1)).findBySpecialtyCode(1);
    }

    @Test
    @DisplayName("IMP-RN-01: dictado desconocido → la fila queda afuera con su problema y no se busca en el catálogo")
    void dictadoDesconocido() {
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026)
            .withDataRow(DataRow.defaultRow().toBuilder().termType("Trimestre Fantasma").build())
            .toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.totalRows()).isEqualTo(1);
        assertThat(result.importedRows()).isZero();
        assertThat(result.issues()).containsExactly(
            ImportIssueDto.error(7, "Dictado", "Trimestre Fantasma", "No es un dictado conocido"));
        verify(specialtyService, never()).findBySpecialtyCode(any());
    }

    @Test
    @DisplayName("Durac[min] vacía → duración se calcula como fin - inicio")
    void duracionConFallbackFinInicio() {
        stubHappyPath(DataRow.defaultRow().toBuilder().durationMinutes(null).build());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        service.ingestFile(file);

        ArgumentCaptor<List<CreateRecurringEventRequestDto>> eventCaptor =
            ArgumentCaptor.forClass(List.class);
        verify(academicEventService).findOrCreateRecurringEvents(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getFirst().durationMinutes()).isEqualTo(90);
    }

    @Test
    @DisplayName("fila vacía corta el procesamiento: las filas siguientes no se procesan")
    void filaVaciaCortaElProcesamiento() {
        stubHappyPath(DataRow.defaultRow());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026)
            .withValidDataRow()
            .withEmptyRow()
            .withDataRow(DataRow.defaultRow().toBuilder().subjectCode(999).build())
            .toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isEqualTo(1);
        verify(subjectService, times(1)).findByCodeAndStudyPlan(any(), any(), any());
    }

    @Test
    @DisplayName("catálogo no encontrado (p. ej. materia inexistente) → saltea la fila y la reporta, no aborta el import")
    void materiaInexistenteSalteaFilaYLaReporta() {
        SpecialtyResponseDto specialty = new SpecialtyResponseDto(1, "Ingeniería en Sistemas", "Ing. Sist.");
        when(specialtyService.findBySpecialtyCode(1)).thenReturn(specialty);
        StudyPlanResponseDto plan = new StudyPlanResponseDto(1L, 1, specialty, true);
        when(studyPlanService.findByPlanCodeAndSpecialtyCode(1, 1)).thenReturn(plan);
        when(subjectService.findByCodeAndStudyPlan(100, 1, 1))
            .thenThrow(ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException.of("Subject", 100));
        AcademicPeriodResponseDto period = new AcademicPeriodResponseDto(2026, 0,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 30));
        when(academicPeriodService.findOrCreate(2026, TermType.ANUAL)).thenReturn(new FindOrCreateResult<>(period, false));
        when(commissionService.findByCourseAndPeriod("6301", 2026, 0))
            .thenReturn(new CommissionResponseDto(20L, "6301", period, null));
        when(buildingService.findByName("Edificio Central"))
            .thenReturn(new BuildingResponseDto(5L, "Edificio Central", true, null));
        when(classroomService.findByRoomNumberAndBuilding(105, 5L)).thenReturn(
            new ClassroomResponseDto(5L, 105, 40, 5L, "Edificio Central", 1L, "Aula", null, true));

        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isZero();
        assertThat(result.skippedRows()).hasSize(1);
        assertThat(result.skippedRows().getFirst().message()).contains("La materia 100 no existe en el plan 1");
        verify(allocationService, never()).reallocate(any());
    }

    @Test
    @DisplayName("aula resuelta en un edificio distinto al informado → importa igual pero reporta la advertencia")
    void aulaEnEdificioDistintoReportaWarning() {
        stubHappyPath(DataRow.defaultRow());
        ClassroomResponseDto classroomEnOtroEdificio = new ClassroomResponseDto(5L, 105, 40,
            7L, "Otro Edificio", 1L, "Aula", null, true);
        when(classroomService.findByRoomNumberAndBuilding(105, 5L)).thenReturn(classroomEnOtroEdificio);
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isEqualTo(1);
        assertThat(result.skippedRows()).isEmpty();
        assertThat(result.rowWarnings()).hasSize(1);
        assertThat(result.rowWarnings().getFirst().message()).contains("Otro Edificio");
    }

    @Test
    @DisplayName("período ya existía → no cuenta como creado")
    void periodoExistenteNoSumaAPeriodsCreated() {
        stubHappyPath(DataRow.defaultRow(), false);
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.periodsCreated()).isZero();
    }

    @Test
    @DisplayName("el log de inicio muestra el nombre real del archivo subido")
    void logDeInicioMuestraElNombreRealDelArchivo() {
        stubHappyPath(DataRow.defaultRow());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow()
            .toMultipartFile("planilla-2026.xlsx");

        Logger logger = (Logger) LoggerFactory.getLogger(IngestServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            service.ingestFile(file);
        } finally {
            logger.detachAppender(appender);
        }

        String startLog = appender.list.getFirst().getFormattedMessage();
        assertThat(startLog).contains("planilla-2026.xlsx");
    }


    @Test
    @DisplayName("la escritura y la asignación van en una transacción que se confirma, y la caché se invalida después del commit")
    void commitSeguidoDeInvalidacionDeCache() {
        stubHappyPath(DataRow.defaultRow());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        service.ingestFile(file);

        InOrder order = inOrder(transactionManager, occurrenceBoardService);
        order.verify(transactionManager).commit(any());
        order.verify(occurrenceBoardService).invalidateCache();
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    @DisplayName("el catálogo se resuelve antes de abrir la transacción; eventos y asignación van dentro, antes del commit")
    void resolucionFueraDeLaTransaccionYEscrituraDentro() {
        stubHappyPath(DataRow.defaultRow());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        service.ingestFile(file);

        InOrder order = inOrder(classroomService, transactionManager, academicEventService, allocationService);
        order.verify(classroomService).findByRoomNumberAndBuilding(105, 5L);
        order.verify(transactionManager).getTransaction(any());
        order.verify(academicEventService).findOrCreateRecurringEvents(any());
        order.verify(allocationService).reallocate(any());
        order.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("si reallocate lanza, la excepción se propaga, la transacción hace rollback y no se invalida la caché")
    void reallocateQueFallaPropagaYNoInvalidaCache() {
        stubHappyPath(DataRow.defaultRow());
        when(allocationService.reallocate(any())).thenThrow(new AllocationConflictException("solape"));
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        assertThatThrownBy(() -> service.ingestFile(file))
            .isInstanceOf(AllocationConflictException.class)
            .hasMessageContaining("solape");

        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
        verify(occurrenceBoardService, never()).invalidateCache();
    }

    @Test
    @DisplayName("IMP-RN-01: si otra persona ocupa el aula entre la revisión y la asignación, se revisa de nuevo y no se pierde la importación")
    void carreraPerdidaSeRevisaDeNuevo() {
        stubHappyPath(DataRow.defaultRow());
        when(allocationService.reallocate(any())).thenThrow(new ReallocationConflictException(List.of(), Map.of()));
        when(allocationService.findOverlaps(any())).thenReturn(List.of(),
            List.of(new EventOverlapDto(1L, 5L, 9L, false, LocalDate.of(2026, 10, 16))));
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.importedRows()).isZero();
        assertThat(result.issues()).containsExactly(
            ImportIssueDto.error(7, "Aula", "105", "El aula ya está ocupada por otra clase el 16/10/2026"));
        verify(allocationService, times(1)).reallocate(any());
    }

    @Test
    @DisplayName("IMP-RN-02: la revisión previa deshace todas sus transacciones, no asigna aulas y no toca el tablero")
    void revisionPreviaNoGuarda() {
        stubHappyPath(DataRow.defaultRow());
        when(transactionManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile("h.xlsx");

        ImportPreviewDto preview = service.preview(file);

        assertThat(preview.importableRows()).isEqualTo(1);
        assertThat(preview.fileName()).isEqualTo("h.xlsx");
        ArgumentCaptor<TransactionStatus> statuses = ArgumentCaptor.forClass(TransactionStatus.class);
        verify(transactionManager, times(2)).commit(statuses.capture());
        assertThat(statuses.getAllValues()).allMatch(TransactionStatus::isRollbackOnly);
        verify(allocationService, never()).reallocate(any());
        verify(occurrenceBoardService, never()).invalidateCache();
    }

    @Test
    @DisplayName("reallocate corre con SystemScope activo y lo deja desactivado al terminar")
    void reallocateCorreConSystemScopeActivo() {
        stubHappyPath(DataRow.defaultRow());
        AtomicBoolean scopeActiveDuringReallocate = new AtomicBoolean(false);
        when(allocationService.reallocate(any())).thenAnswer(inv -> {
            scopeActiveDuringReallocate.set(SystemScope.isActive());
            return List.of();
        });
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile();

        service.ingestFile(file);

        assertThat(scopeActiveDuringReallocate).isTrue();
        assertThat(SystemScope.isActive()).isFalse();
    }

    @Test
    @DisplayName("sin asignaciones pendientes (mismo evento con dos aulas) no se llama reallocate y se advierte cada fila")
    void sinAsignacionesPendientesNoLlamaReallocate() {
        stubHappyPath(DataRow.defaultRow());
        ClassroomResponseDto otraAula = new ClassroomResponseDto(6L, 106, 40, 5L, "Edificio Central", 1L, "Aula", null, true);
        when(classroomService.findByRoomNumberAndBuilding(106, 5L)).thenReturn(otraAula);
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026)
            .withValidDataRow()
            .withDataRow(DataRow.defaultRow().toBuilder().roomNumber(106).build())
            .toMultipartFile();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isEqualTo(2);
        assertThat(result.rowWarnings()).hasSize(2);
        assertThat(result.rowWarnings()).allSatisfy(w -> assertThat(w.message()).contains("la misma clase en otra aula"));
        verify(allocationService, never()).reallocate(any());
        verify(transactionManager).commit(any());
        verify(occurrenceBoardService).invalidateCache();
    }

    /** Runs the import through the real audit aspect and returns the description seen when the allocation runs. */
    private String descriptionDuringImport(String filename) {
        stubHappyPath(DataRow.defaultRow());
        AuditDescriptionProbe probe = new AuditDescriptionProbe();
        when(allocationService.reallocate(any())).thenAnswer(inv -> {
            probe.peek();
            return List.of();
        });
        MockMultipartFile file = ExcelTestWorkbooks.validTemplate(2026).withValidDataRow().toMultipartFile(filename);

        probe.audited(service).ingestFile(file);

        return probe.peeked();
    }

    @Test
    @DisplayName("la descripción de la operación lleva el nombre del archivo importado")
    void descriptionCarriesFilename() {
        assertThat(descriptionDuringImport("planilla-2026.xlsx"))
            .isEqualTo("Importación de eventos desde archivo planilla-2026.xlsx");
    }

    @Test
    @DisplayName("los caracteres de control del nombre de archivo se reemplazan por espacio en la descripción")
    void descriptionReplacesControlCharactersInFilename() {
        assertThat(descriptionDuringImport("a\nb.xlsx"))
            .isEqualTo("Importación de eventos desde archivo a b.xlsx");
    }

    @Test
    @DisplayName("un nombre de archivo larguísimo deja la descripción en 255 caracteres como máximo")
    void descriptionIsTruncatedForLongFilename() {
        assertThat(descriptionDuringImport("x".repeat(300) + ".xlsx")).hasSize(255).endsWith("…");
    }

    private void stubHappyPath(DataRow row) {
        stubHappyPath(row, true);
    }

    private void stubHappyPath(DataRow row, boolean created) {
        SpecialtyResponseDto specialty = new SpecialtyResponseDto(row.specialtyCode(), "Ingeniería en Sistemas", "Ing. Sist.");
        when(specialtyService.findBySpecialtyCode(row.specialtyCode())).thenReturn(specialty);

        StudyPlanResponseDto plan = new StudyPlanResponseDto(1L, row.studyPlanCode(), specialty, true);
        when(studyPlanService.findByPlanCodeAndSpecialtyCode(row.studyPlanCode(), row.specialtyCode()))
            .thenReturn(plan);

        SubjectResponseDto subject = new SubjectResponseDto(10L, row.subjectCode(), row.subjectName(),
            row.termType(), plan, true, null);
        when(subjectService.findByCodeAndStudyPlan(row.subjectCode(), row.studyPlanCode(), row.specialtyCode()))
            .thenReturn(subject);

        AcademicPeriodResponseDto period = new AcademicPeriodResponseDto(2026, 0,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 30));
        when(academicPeriodService.findOrCreate(2026, TermType.ANUAL))
            .thenReturn(new FindOrCreateResult<>(period, created));

        CommissionResponseDto commission = new CommissionResponseDto(20L, row.courseCode(), period, null);
        when(commissionService.findByCourseAndPeriod(row.courseCode(), 2026, 0))
            .thenReturn(commission);

        SubjectCommissionResponseDto subjectCommission = new SubjectCommissionResponseDto(10L, null, 20L,
            commission, row.enrolledCount(), true, true);
        when(subjectCommissionService.findBySubjectAndCommission(10L, 20L))
            .thenReturn(subjectCommission);

        BuildingResponseDto building = new BuildingResponseDto(5L, row.buildingName(), true, null);
        when(buildingService.findByName(row.buildingName())).thenReturn(building);

        ClassroomResponseDto classroom = new ClassroomResponseDto(5L, (Integer) row.roomNumber(), 40,
            5L, row.buildingName(), 1L, "Aula", null, true);
        when(classroomService.findByRoomNumberAndBuilding((Integer) row.roomNumber(), 5L))
            .thenReturn(classroom);

        RecurringEventResponseDto event = new RecurringEventResponseDto(1L, EventType.RECURRING,
            row.enrolledCount(), LocalTime.of(18, 30), 90L, DayOfWeek.MONDAY,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 30), subject, commission);
        when(academicEventService.findOrCreateRecurringEvents(any())).thenAnswer(inv -> {
                java.util.List<CreateRecurringEventRequestDto> reqs = inv.getArgument(0);
                return reqs.stream().map(r -> new FindOrCreateResult<>(event.id(), true)).toList();
            });
    }

    private void stubRestOfChain(SpecialtyResponseDto specialty, int subjectCode, String subjectName,
            long subjectId, String courseCode, long commissionId, int roomNumber,
            long buildingId, long eventId) {
        StudyPlanResponseDto plan = new StudyPlanResponseDto(1L, 1, specialty, true);
        when(studyPlanService.findByPlanCodeAndSpecialtyCode(1, 1)).thenReturn(plan);

        SubjectResponseDto subject = new SubjectResponseDto(subjectId, subjectCode, subjectName, "Anual", plan, true, null);
        when(subjectService.findByCodeAndStudyPlan(subjectCode, 1, 1)).thenReturn(subject);

        AcademicPeriodResponseDto period = new AcademicPeriodResponseDto(2026, 0,
            LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 30));
        when(academicPeriodService.findOrCreate(2026, TermType.ANUAL)).thenReturn(new FindOrCreateResult<>(period, true));

        CommissionResponseDto commission = new CommissionResponseDto(commissionId, courseCode, period, null);
        when(commissionService.findByCourseAndPeriod(courseCode, 2026, 0))
            .thenReturn(commission);

        SubjectCommissionResponseDto subjectCommission =
            new SubjectCommissionResponseDto(subjectId, null, commissionId, commission, 30, true, true);
        when(subjectCommissionService.findBySubjectAndCommission(subjectId, commissionId))
            .thenReturn(subjectCommission);

        BuildingResponseDto building = new BuildingResponseDto(buildingId, "Edificio Central", true, null);
        when(buildingService.findByName("Edificio Central")).thenReturn(building);

        ClassroomResponseDto classroom = new ClassroomResponseDto(buildingId, roomNumber, 40,
            buildingId, "Edificio Central", 1L, "Aula", null, true);
        when(classroomService.findByRoomNumberAndBuilding(roomNumber, buildingId)).thenReturn(classroom);

        RecurringEventResponseDto event = new RecurringEventResponseDto(eventId, EventType.RECURRING, 30,
            LocalTime.of(18, 30), 90L, DayOfWeek.MONDAY, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 11, 30),
            subject, commission);
        when(academicEventService.findOrCreateRecurringEvents(any())).thenAnswer(inv -> {
                java.util.List<CreateRecurringEventRequestDto> reqs = inv.getArgument(0);
                return reqs.stream().map(r -> new FindOrCreateResult<>(event.id(), true)).toList();
            });
    }

    private void stubForSecondSubject(SpecialtyResponseDto specialty) {
        StudyPlanResponseDto plan = new StudyPlanResponseDto(1L, 1, specialty, true);
        SubjectResponseDto subject = new SubjectResponseDto(21L, 101, "Álgebra", "Anual", plan, true, null);
        when(subjectService.findByCodeAndStudyPlan(101, 1, 1)).thenReturn(subject);

        SubjectCommissionResponseDto subjectCommission = new SubjectCommissionResponseDto(21L, null, 30L, null, 30, true, true);
        when(subjectCommissionService.findBySubjectAndCommission(21L, 30L))
            .thenReturn(subjectCommission);
    }
}
