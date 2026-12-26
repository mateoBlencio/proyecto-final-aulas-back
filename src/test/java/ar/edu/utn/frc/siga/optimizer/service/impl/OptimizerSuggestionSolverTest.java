package ar.edu.utn.frc.siga.optimizer.service.impl;
import ai.timefold.solver.core.api.solver.SolverManager;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ar.edu.utn.frc.siga.optimizer.config.OptimizerConfiguration;
import ar.edu.utn.frc.siga.optimizer.config.OptimizerProperties;
import ar.edu.utn.frc.siga.optimizer.config.OptimizerSettings;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerEvent;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerOccupancy;
import ar.edu.utn.frc.siga.optimizer.model.OptimizerRoom;
import ar.edu.utn.frc.siga.optimizer.model.ScheduleSolution;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;
import java.util.stream.IntStream;

@DisplayName("Sugerencias de aula con el solver real")
class OptimizerSuggestionSolverTest {

    private static final LocalDate DATE = LocalDate.of(2026, 3, 2);
    private static final LocalTime FROM = LocalTime.of(10, 0);
    private static final LocalTime TO = LocalTime.of(12, 0);

    private static SolverManager<ScheduleSolution> solverManager;
    private static OptimizerServiceImpl service;

    @BeforeAll
    static void setUp() {
        OptimizerSettings settings = new OptimizerSettings() {
            @Override
            public long getUnimprovedSecondsLimit() {
                return 0;
            }

            @Override
            public long getSolverSecondsSpentLimit() {
                return 5;
            }

            @Override
            public int getWeight(SettingKey key) {
                return 1000;
            }
        };
        OptimizerProperties properties = new OptimizerProperties();
        properties.setParallelSolverCount("1");
        properties.setEnvironmentMode(EnvironmentMode.PHASE_ASSERT);
        OptimizerConfiguration configuration = new OptimizerConfiguration();
        solverManager = configuration.scheduleSolverManager(
                configuration.scheduleSolverFactory(properties, settings), properties);
        service = new OptimizerServiceImpl(solverManager, settings);
    }

    @AfterAll
    static void tearDown() {
        solverManager.close();
    }

    private static OptimizerEvent event(String id, int enrolled) {
        return new OptimizerEvent(id, "k", enrolled, FROM, TO, Set.of(DATE, DATE.plusWeeks(1)));
    }

    private static OptimizerRoom room(long id, int capacity) {
        return new OptimizerRoom(id, capacity, 10L);
    }

    @Test
    @DisplayName("SOL-RN-08: una clase recibe las mejores aulas libres en orden, sin repetir")
    void singleEvent_ranksFreeRooms() {
        List<OptimizerRoom> rooms = List.of(room(1, 100), room(2, 32), room(3, 30), room(4, 60), room(5, 31));
        List<OptimizerOccupancy> occupancy = List.of(
                new OptimizerOccupancy(3L, DATE.plusWeeks(1), LocalTime.of(11, 0), LocalTime.of(13, 0)));

        List<List<Long>> result = service.suggest(List.of(event("e", 30)), rooms, occupancy, 3, 2);

        assertThat(result).containsExactly(List.of(5L), List.of(2L), List.of(4L));
    }

    @Test
    @DisplayName("SOL-RN-08: pedir una sola da la primera de las que se piden juntas")
    void limitOne_isTheFirstOfMany() {
        List<OptimizerRoom> rooms = List.of(room(1, 100), room(2, 32), room(3, 45));

        assertThat(service.suggest(List.of(event("e", 30)), rooms, List.of(), 1, 2)).containsExactly(List.of(2L));
        assertThat(service.suggest(List.of(event("e", 30)), rooms, List.of(), 5, 2)).hasSize(3)
                .first().isEqualTo(List.of(2L));
    }

    @Test
    @DisplayName("SOL-RN-08: sin aulas libres no hay sugerencias")
    void singleEvent_noFreeRoom_isEmpty() {
        List<OptimizerOccupancy> occupancy = List.of(new OptimizerOccupancy(1L, DATE, FROM, TO));

        assertThat(service.suggest(List.of(event("e", 30)), List.of(room(1, 100)), occupancy, 3, 2)).isEmpty();
    }

    @Test
    @DisplayName("SOL-RN-08: un pedido de dos aulas recibe pares que no comparten ninguna")
    void twoEvents_returnsDisjointPairs() {
        List<OptimizerRoom> rooms = IntStream.rangeClosed(1, 5).mapToObj(i -> room(i, 30)).toList();

        List<List<Long>> result = service.suggest(
                List.of(event("e-0", 20), event("e-1", 20)), rooms, List.of(), 2, 2);

        assertThat(result).hasSize(2).allSatisfy(pair -> assertThat(pair).hasSize(2).doesNotHaveDuplicates());
        assertThat(result.stream().flatMap(List::stream).toList()).hasSize(4).doesNotHaveDuplicates();
    }
}
