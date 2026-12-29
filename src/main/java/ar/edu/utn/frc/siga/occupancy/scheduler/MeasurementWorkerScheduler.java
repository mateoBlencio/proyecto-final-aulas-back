package ar.edu.utn.frc.siga.occupancy.scheduler;

import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementWorker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = {"siga.occupancy.worker.enabled", "siga.camera-count.enabled"}, havingValue = "true")
public class MeasurementWorkerScheduler {

    private final MeasurementWorker worker;

    @Scheduled(fixedDelayString = "${siga.occupancy.worker.interval}")
    public void run() {
        try {
            worker.runCycle();
        } catch (RuntimeException e) {
            log.error("Falló el ciclo del worker de mediciones de cámara; se reintenta en el próximo", e);
        }
    }
}
