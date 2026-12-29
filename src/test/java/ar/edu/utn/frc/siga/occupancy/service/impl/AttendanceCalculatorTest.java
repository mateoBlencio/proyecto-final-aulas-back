package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCalculator.ClassValue;
import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCalculator.RoomCounts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AttendanceCalculator")
class AttendanceCalculatorTest {

    private static Stream<Arguments> roomValues() {
        return Stream.of(
                Arguments.of(List.of(), null),
                Arguments.of(List.of(0), 0),
                Arguments.of(List.of(17), 17),
                Arguments.of(List.of(12, 30), 30),
                Arguments.of(List.of(10, 80, 20, 30), 80),
                Arguments.of(List.of(0, 0, 5), 5));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("roomValues")
    @DisplayName("el valor de un aula es la medición válida más alta")
    void roomValueIsTheHighestCount(List<Integer> counts, Integer expected) {
        assertThat(AttendanceCalculator.roomValue(counts)).isEqualTo(expected);
    }

    @Test
    @DisplayName("el orden de las mediciones y de las aulas no cambia el resultado")
    void inputOrderDoesNotMatter() {
        assertThat(AttendanceCalculator.roomValue(List.of(80, 30, 20, 10))).isEqualTo(80);
        assertThat(AttendanceCalculator.roomValue(List.of(20, 10, 30, 80))).isEqualTo(80);
        assertThat(AttendanceCalculator.classValue(List.of(room(2, 20, 30), room(3, 10, 15, 40))))
                .isEqualTo(AttendanceCalculator.classValue(List.of(room(3, 40, 15, 10), room(2, 30, 20))));
    }

    @Test
    @DisplayName("las aulas espejo se suman: el máximo de cada una, no el máximo del conjunto")
    void mirrorRoomsAreAddedUp() {
        ClassValue value = AttendanceCalculator.classValue(List.of(room(2, 20, 30), room(3, 10, 15, 40)));

        assertThat(value).isEqualTo(new ClassValue(70, 5, 5, false));
    }

    @Test
    @DisplayName("con un aula sin cámara queda el valor de la otra, parcial")
    void roomWithoutCameraMakesTheClassPartial() {
        ClassValue value = AttendanceCalculator.classValue(List.of(room(2, 30, 10), room(0)));

        assertThat(value).isEqualTo(new ClassValue(30, 2, 2, true));
    }

    @Test
    @DisplayName("con un aula planificada sin mediciones válidas queda parcial y suma sus planificadas")
    void roomWithoutValidCountsMakesTheClassPartial() {
        ClassValue value = AttendanceCalculator.classValue(List.of(room(2, 30, 10), room(2)));

        assertThat(value).isEqualTo(new ClassValue(30, 2, 4, true));
    }

    @Test
    @DisplayName("un aula con 1 válida de 2 planificadas no es parcial")
    void missingSampleDoesNotMakeTheClassPartial() {
        assertThat(AttendanceCalculator.classValue(List.of(room(2, 14))))
                .isEqualTo(new ClassValue(14, 1, 2, false));
    }

    @Test
    @DisplayName("sin ninguna válida el valor es null y no es parcial")
    void noValidCountsGivesNullAndNotPartial() {
        assertThat(AttendanceCalculator.classValue(List.of(room(2), room(2), room(0))))
                .isEqualTo(new ClassValue(null, 0, 4, false));
    }

    @Test
    @DisplayName("un aula en 0 y otra sin cámara dan 0 parcial, no null")
    void zeroIsAValue() {
        assertThat(AttendanceCalculator.classValue(List.of(room(2, 0, 0), room(0))))
                .isEqualTo(new ClassValue(0, 2, 2, true));
    }

    private static RoomCounts room(int planned, Integer... counts) {
        return new RoomCounts(planned, List.of(counts));
    }
}
