package ar.edu.utn.frc.siga.ingest.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.allocation.dto.response.EventOverlapDto;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.common.dto.FindOrCreateResult;
import ar.edu.utn.frc.siga.events.dto.request.CreateRecurringEventRequestDto;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportedRow;
import ar.edu.utn.frc.siga.ingest.dto.RowDto;
import ar.edu.utn.frc.siga.ingest.service.impl.IngestRowBatchProcessor.RowWork;
import ar.edu.utn.frc.siga.ingest.service.impl.IngestRowBatchProcessor.WrittenBatch;
import ar.edu.utn.frc.siga.space.dto.response.BuildingResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("IngestRowBatchProcessor")
class IngestRowBatchProcessorTest {

    private static final LocalDate DAY = LocalDate.of(2026, 10, 16);

    @Mock
    private IngestRowResolver rowResolver;
    @Mock
    private AcademicEventService academicEventService;

    private IngestRowBatchProcessor processor() {
        return new IngestRowBatchProcessor(rowResolver, academicEventService);
    }

    @Test
    @DisplayName("IMP-RN-01: resolve conserva las filas válidas y junta los problemas de las otras, sin escribir eventos")
    void resolveKeepsValidRowsAndCollectsIssues() {
        ImportIssueDto unreadable = ImportIssueDto.error(7, "Día", "Lunardi", "No es un día de la semana");
        ImportIssueDto unknown = ImportIssueDto.error(8, "Materia", "999", "La materia 999 no existe en el plan 1");
        when(rowResolver.resolveRefs(anyInt(), any(), anyInt(), any(), any(), any())).thenAnswer(inv -> {
            if (inv.<Integer>getArgument(0) == 8) {
                inv.<List<ImportIssueDto>>getArgument(5).add(unknown);
                return Optional.empty();
            }
            return Optional.of(refs(5L, 50L));
        });

        IngestRowBatchProcessor.ResolvedBatch batch = processor().resolve(List.of(
                new ImportedRow(7, null, List.of(unreadable)), new ImportedRow(8, row()), new ImportedRow(9, row())), 2026);

        assertThat(batch.issues()).containsExactly(unreadable, unknown);
        assertThat(batch.work()).extracting(RowWork::rowNum).containsExactly(9);
        verifyNoInteractions(academicEventService);
    }

    @Test
    @DisplayName("write cuenta solo los eventos creados y arma una asignación por evento")
    void writeCountsCreatedEvents() {
        when(academicEventService.findOrCreateRecurringEvents(any())).thenReturn(List.of(
                new FindOrCreateResult<>(1L, true), new FindOrCreateResult<>(2L, false), new FindOrCreateResult<>(3L, true)));

        WrittenBatch written = processor().write(List.of(work(7, 50L), work(8, 51L), work(9, 52L)));

        assertThat(written.eventsCreated()).isEqualTo(2);
        assertThat(written.warnings()).isEmpty();
        assertThat(written.allocations()).containsExactly(item(1L, 50L), item(2L, 51L), item(3L, 52L));
    }

    @Test
    @DisplayName("un aula de otro edificio se usa igual y avisa en Nombre Edificio")
    void classroomFromAnotherBuildingWarns() {
        stubEvents(1L);

        WrittenBatch written = processor().write(List.of(new RowWork(7, row(), refs(7L, 50L))));

        assertThat(written.warnings()).containsExactly(ImportIssueDto.warning(7, "Nombre Edificio", "Edificio Central",
                "El aula 105 es de Edificio Real: se usa ese edificio"));
        assertThat(written.allocations()).containsExactly(item(1L, 50L));
    }

    @Test
    @DisplayName("ING-01: la misma clase con dos aulas se carga sin aula y avisa en cada fila; otra clase sí se asigna")
    void sameEventWithSeveralClassrooms() {
        stubEvents(1L, 1L, 1L, 2L);

        WrittenBatch written = processor().write(List.of(work(7, 5L), work(8, 5L), work(9, 7L), work(10, 9L)));

        assertThat(written.warnings()).containsExactly(
                ImportIssueDto.warning(7, "Aula", "105", "La fila 9 pone la misma clase en otra aula: se carga sin aula"),
                ImportIssueDto.warning(8, "Aula", "105", "La fila 9 pone la misma clase en otra aula: se carga sin aula"),
                ImportIssueDto.warning(9, "Aula", "105", "Las filas 7, 8 ponen la misma clase en otra aula: se carga sin aula"));
        assertThat(written.allocations()).containsExactly(item(2L, 9L));
    }

    @Test
    @DisplayName("ING-01: dos filas iguales con la misma aula arman un solo item y no avisan")
    void repeatedRow() {
        stubEvents(1L, 1L);

        WrittenBatch written = processor().write(List.of(work(7, 5L), work(8, 5L)));

        assertThat(written.warnings()).isEmpty();
        assertThat(written.allocations()).containsExactly(item(1L, 5L));
    }

    @Test
    @DisplayName("sin filas válidas no llama al alta de eventos")
    void nothingToWrite() {
        WrittenBatch written = processor().write(List.of());

        assertThat(processor().reject(written, List.of())).isEmpty();
        verifyNoInteractions(academicEventService);
    }

    @Test
    @DisplayName("IMP-RN-01: entre dos filas superpuestas queda afuera la de abajo, venga como venga el par")
    void lowerRowLoses() {
        stubEvents(1L, 2L);
        WrittenBatch written = processor().write(List.of(work(7, 5L), work(8, 5L)));

        for (EventOverlapDto overlap : List.of(new EventOverlapDto(1L, 5L, 2L, true, DAY),
                new EventOverlapDto(2L, 5L, 1L, true, DAY))) {
            assertThat(processor().reject(written, List.of(overlap))).containsExactly(
                    ImportIssueDto.error(8, "Aula", "105", "Se superpone con la fila 7"));
        }
    }

    @Test
    @DisplayName("IMP-RN-01: la fila que choca con una clase cargada queda afuera y no arrastra a la que chocaba con ella")
    void rejectedRowDoesNotRejectOthers() {
        stubEvents(1L, 2L);
        WrittenBatch written = processor().write(List.of(work(7, 5L), work(8, 5L)));

        assertThat(processor().reject(written, List.of(new EventOverlapDto(1L, 5L, 2L, true, DAY),
                new EventOverlapDto(1L, 5L, 90L, false, DAY)))).containsExactly(
                ImportIssueDto.error(7, "Aula", "105", "El aula ya está ocupada por otra clase el 16/10/2026"));
    }

    @Test
    @DisplayName("IMP-RN-01: una clase suspendida queda afuera en vez de frenar la planilla")
    void suspendedClassIsRejected() {
        stubEvents(1L, 2L);
        WrittenBatch written = processor().write(List.of(work(7, 5L), work(8, 6L)));
        when(academicEventService.findSuspendedIds(any())).thenReturn(Set.of(2L));

        assertThat(processor().reject(written, List.of())).containsExactly(
                ImportIssueDto.error(8, "Aula", "105", "La clase está suspendida y no recibe aula"));
        verify(academicEventService).findSuspendedIds(Set.of(1L, 2L));
    }

    private void stubEvents(long... ids) {
        lenient().when(academicEventService.findOrCreateRecurringEvents(any())).thenReturn(
                LongStream.of(ids).mapToObj(id -> new FindOrCreateResult<>(id, true)).toList());
    }

    private static AllocationItem item(long eventId, long classroomId) {
        return new AllocationItem(new AllocationTarget.Event(eventId), classroomId);
    }

    private static RowWork work(int rowNum, long classroomId) {
        return new RowWork(rowNum, row(), refs(5L, classroomId));
    }

    private static RowDto row() {
        return new RowDto("6301", 1, "105", "Edificio Central", DayOfWeek.MONDAY, "Anual",
                LocalTime.of(18, 0), LocalTime.of(19, 30), null, 1, 1, 100, "Materia", 30);
    }

    private static IngestRowResolver.ResolvedRefs refs(long classroomBuildingId, long classroomId) {
        return new IngestRowResolver.ResolvedRefs(
                new SubjectResponseDto(10L, 100, "Materia", "Anual", null, true, null),
                new CommissionResponseDto(20L, "6301", null, null),
                new BuildingResponseDto(5L, "Edificio Central", true, null),
                new ClassroomResponseDto(classroomId, 105, 40, classroomBuildingId, "Edificio Real", 1L, "Aula", null, true),
                new CreateRecurringEventRequestDto(30, LocalTime.of(18, 0), 90, DayOfWeek.MONDAY, null, null, 10L, 20L));
    }
}
