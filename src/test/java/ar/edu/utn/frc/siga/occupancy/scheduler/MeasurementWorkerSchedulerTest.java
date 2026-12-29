package ar.edu.utn.frc.siga.occupancy.scheduler;

import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("MeasurementWorkerScheduler: solo existe con el worker y el conteo encendidos")
class MeasurementWorkerSchedulerTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(MeasurementWorker.class, () -> mock(MeasurementWorker.class))
            .withUserConfiguration(MeasurementWorkerScheduler.class);

    @ParameterizedTest(name = "worker=''{0}'', conteo=''{1}''")
    @CsvSource({"true, true, 1", "true, false, 0", "false, true, 0", "'', true, 0", "false, '', 0"})
    void existsOnlyWithBothFlagsOn(String worker, String cameraCount, int beans) {
        runner.withPropertyValues("siga.occupancy.worker.enabled=" + worker,
                        "siga.camera-count.enabled=" + cameraCount)
                .run(context -> assertThat(context).hasNotFailed()
                        .getBeans(MeasurementWorkerScheduler.class).hasSize(beans));
    }
}
