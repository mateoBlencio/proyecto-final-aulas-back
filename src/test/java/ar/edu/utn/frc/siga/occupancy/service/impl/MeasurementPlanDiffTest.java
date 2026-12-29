package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementPlanDiff.DesiredMeasurement;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementPlanDiff.Result;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.PlannedSlot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MeasurementPlanDiff")
class MeasurementPlanDiffTest {

    private static final Instant NOW = Instant.parse("2026-12-28T09:00:00Z");
    private static final Instant START = Instant.parse("2026-12-28T11:00:00Z");

    private static Instant at(Instant base, int minutes) {
        return base.plus(minutes, ChronoUnit.MINUTES);
    }

    private static List<PlannedSlot> twoSlots(Instant start) {
        return List.of(
                new PlannedSlot(1, 2, at(start, 20), at(start, 100), at(start, 30), at(start, 60)),
                new PlannedSlot(2, 2, at(start, 20), at(start, 100), at(start, 70), at(start, 100)));
    }

    private static DesiredMeasurement desired(long occurrence, long classroom, List<PlannedSlot> slots) {
        return new DesiredMeasurement(occurrence, occurrence, classroom, slots);
    }

    private static CameraMeasurement row(long occurrence, long classroom, PlannedSlot slot, MeasurementStatus status) {
        return CameraMeasurement.builder().occurrenceId(occurrence).classOccurrenceId(occurrence)
                .classroomId(classroom).segment(slot.segment()).segmentCount(slot.segmentCount())
                .windowStart(slot.windowStart()).windowEnd(slot.windowEnd()).scheduledAt(slot.scheduledAt()).segmentEnd(slot.segmentEnd())
                .status(status).build();
    }

    private static CameraMeasurement pending(long occurrence, long classroom, PlannedSlot slot) {
        return row(occurrence, classroom, slot, MeasurementStatus.PENDING);
    }

    @Test
    @DisplayName("filas con la misma firma y todos los tramos: nada que crear ni descartar")
    void sameSignatureAndAllSegmentsChangesNothing() {
        List<PlannedSlot> slots = twoSlots(START);
        List<CameraMeasurement> existing = slots.stream().map(s -> pending(1, 5, s)).toList();

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), existing, NOW);

        assertThat(result.toCreate()).isEmpty();
        assertThat(result.toDiscard()).isEmpty();
    }

    @Test
    @DisplayName("sin filas existentes crea todos los tramos con los datos del par")
    void createsEverySegmentWhenNothingExists() {
        Result result = MeasurementPlanDiff.diff(List.of(new DesiredMeasurement(1L, 9L, 5L, twoSlots(START))),
                List.of(), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).hasSize(2)
                .allSatisfy(created -> {
                    assertThat(created.getOccurrenceId()).isEqualTo(1L);
                    assertThat(created.getClassOccurrenceId()).isEqualTo(9L);
                    assertThat(created.getClassroomId()).isEqualTo(5L);
                    assertThat(created.getStatus()).isEqualTo(MeasurementStatus.PENDING);
                })
                .extracting(CameraMeasurement::getSegment).containsExactly(1, 2);
    }

    @Test
    @DisplayName("mismo par con otra firma (hora movida): descarta las viejas y crea las nuevas")
    void changedSignatureReplacesTheRows() {
        List<CameraMeasurement> old = twoSlots(START).stream().map(s -> pending(1, 5, s)).toList();
        List<PlannedSlot> moved = twoSlots(at(START, 60));

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, moved)), old, NOW);

        assertThat(result.toDiscard()).containsExactlyInAnyOrderElementsOf(old);
        assertThat(result.toCreate()).extracting(CameraMeasurement::getScheduledAt)
                .containsExactly(moved.get(0).scheduledAt(), moved.get(1).scheduledAt());
    }

    @Test
    @DisplayName("par que ya no está entre los deseados: descarta sus filas")
    void rowsOfAnUndesiredPairAreDiscarded() {
        List<PlannedSlot> slots = twoSlots(START);
        CameraMeasurement staleOtherClassroom = pending(1, 5, slots.get(0));
        CameraMeasurement kept = pending(2, 6, slots.get(0));

        Result result = MeasurementPlanDiff.diff(List.of(desired(2, 6, List.of(slots.get(0)))),
                List.of(staleOtherClassroom, kept), NOW);

        assertThat(result.toDiscard()).containsExactly(staleOtherClassroom);
        assertThat(result.toCreate()).isEmpty();
    }

    @Test
    @DisplayName("cambiar el aula de la ocurrencia descarta las del aula vieja y crea las del aula nueva")
    void classroomChangeMovesTheRows() {
        List<PlannedSlot> slots = twoSlots(START);
        List<CameraMeasurement> inOld = slots.stream().map(s -> pending(1, 5, s)).toList();

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 6, slots)), inOld, NOW);

        assertThat(result.toDiscard()).containsExactlyInAnyOrderElementsOf(inOld);
        assertThat(result.toCreate()).extracting(CameraMeasurement::getClassroomId).containsOnly(6L);
        assertThat(result.toCreate()).hasSize(2);
    }

    @Test
    @DisplayName("sin pares deseados descarta todas las pendientes futuras")
    void noDesiredPairsDiscardsEverything() {
        List<CameraMeasurement> existing = twoSlots(START).stream().map(s -> pending(1, 5, s)).toList();

        Result result = MeasurementPlanDiff.diff(List.of(), existing, NOW);

        assertThat(result.toDiscard()).containsExactlyInAnyOrderElementsOf(existing);
        assertThat(result.toCreate()).isEmpty();
    }

    @Test
    @DisplayName("un tramo con scheduledAt <= now no se crea, con scheduledAt = now tampoco")
    void segmentsNotAfterNowAreNotCreated() {
        List<PlannedSlot> slots = List.of(
                new PlannedSlot(1, 3, START, at(START, 90), at(START, 10), at(START, 30)),
                new PlannedSlot(2, 3, START, at(START, 90), at(START, 30), at(START, 60)),
                new PlannedSlot(3, 3, START, at(START, 90), at(START, 60), at(START, 90)));

        Result atFirst = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), List.of(), at(START, 10));

        assertThat(atFirst.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2, 3);
        assertThat(MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), List.of(), at(START, 9)).toCreate())
                .extracting(CameraMeasurement::getSegment).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("firma igual con un tramo faltante: crea solo ese tramo")
    void sameSignatureWithMissingSegmentCreatesOnlyThatOne() {
        List<PlannedSlot> slots = twoSlots(START);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)),
                List.of(pending(1, 5, slots.get(0))), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("una fila vencida con firma vieja no se descarta ni se recrea y ocupa su tramo")
    void pastRowWithOldSignatureIsLeftAloneAndKeepsItsSegment() {
        List<PlannedSlot> oldSlots = twoSlots(START);
        CameraMeasurement past = pending(1, 5, oldSlots.get(0));
        CameraMeasurement future = pending(1, 5, oldSlots.get(1));
        List<PlannedSlot> newSlots = twoSlots(at(START, 5));
        Instant now = at(START, 40);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, newSlots)), List.of(past, future), now);

        assertThat(result.toDiscard()).containsExactly(future);
        assertThat(result.toDiscard()).doesNotContain(past);
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("una fila vencida de un par que ya no se desea tampoco se descarta")
    void pastRowOfAnUndesiredPairIsNotDiscarded() {
        CameraMeasurement past = pending(1, 5, twoSlots(START).get(0));

        Result result = MeasurementPlanDiff.diff(List.of(), List.of(past), at(START, 40));

        assertThat(result.toDiscard()).isEmpty();
    }

    @Test
    @DisplayName("las filas DISCARDED existentes se ignoran: el tramo se vuelve a crear")
    void discardedRowsAreIgnored() {
        List<PlannedSlot> slots = twoSlots(START);
        CameraMeasurement discarded = row(1, 5, slots.get(0), MeasurementStatus.DISCARDED);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), List.of(discarded), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(1, 2);
    }

    @Test
    @DisplayName("un espejo con dos aulas genera filas independientes por aula con el mismo id de clase")
    void mirrorPairsAreIndependent() {
        List<PlannedSlot> slots = twoSlots(START);
        List<DesiredMeasurement> pairs = List.of(
                new DesiredMeasurement(1L, 1L, 5L, slots),
                new DesiredMeasurement(2L, 1L, 6L, slots));

        Result result = MeasurementPlanDiff.diff(pairs, List.of(), NOW);

        assertThat(result.toCreate()).hasSize(4);
        assertThat(result.toCreate()).extracting(CameraMeasurement::getClassOccurrenceId).containsOnly(1L);
        assertThat(result.toCreate()).extracting(CameraMeasurement::getClassroomId)
                .containsExactlyInAnyOrder(5L, 5L, 6L, 6L);
    }

    @ParameterizedTest
    @EnumSource(value = MeasurementStatus.class, names = {"MEASURED", "IN_PROGRESS", "LOST"})
    @DisplayName("un tramo ya tomado (medido, en curso o perdido) ocupa su lugar: no se crea de nuevo")
    void takenSegmentIsNotCreatedAgain(MeasurementStatus status) {
        List<PlannedSlot> slots = twoSlots(START);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)),
                List.of(row(1, 5, slots.get(0), status)), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("una fila medida de un par que ya no se desea no se descarta")
    void measuredRowOfAnUndesiredPairIsKept() {
        CameraMeasurement measured = row(1, 5, twoSlots(START).get(0), MeasurementStatus.MEASURED);

        Result result = MeasurementPlanDiff.diff(List.of(), List.of(measured), NOW);

        assertThat(result.toDiscard()).isEmpty();
    }

    @Test
    @DisplayName("una fila medida con otra firma no se descarta y su tramo queda ocupado")
    void measuredRowWithOtherSignatureIsKeptAndOccupiesItsSegment() {
        CameraMeasurement measured = row(1, 5, twoSlots(START).get(0), MeasurementStatus.MEASURED);
        List<PlannedSlot> moved = twoSlots(at(START, 5));

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, moved)), List.of(measured), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("una pendiente reprogramada a futuro con la misma firma ocupa su tramo")
    void rescheduledPendingRowKeepsItsSegment() {
        List<PlannedSlot> slots = twoSlots(START);
        CameraMeasurement rescheduled = pending(1, 5, slots.get(0));
        rescheduled.retry(at(NOW, 5), MeasurementFailure.NO_SIGNAL);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), List.of(rescheduled), NOW);

        assertThat(result.toDiscard()).isEmpty();
        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegment).containsExactly(2);
    }

    @Test
    @DisplayName("las filas nuevas llevan el fin de tramo del tramo planificado")
    void createdRowsCarryTheSegmentEnd() {
        List<PlannedSlot> slots = twoSlots(START);

        Result result = MeasurementPlanDiff.diff(List.of(desired(1, 5, slots)), List.of(), NOW);

        assertThat(result.toCreate()).extracting(CameraMeasurement::getSegmentEnd)
                .containsExactly(at(START, 60), at(START, 100));
    }
}
