package ar.edu.utn.frc.siga.occupancy.scheduler;

import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "siga.occupancy.planning", name = "enabled", havingValue = "true")
public class MeasurementPlanningScheduler {

    private final MeasurementPlanningService planningService;

    @Scheduled(fixedDelayString = "${siga.occupancy.planning.interval}")
    public void run() {
        try {
            planningService.planHorizon();
        } catch (RuntimeException e) {
            log.error("Falló la planificación de mediciones de cámara; se reintenta en el próximo ciclo", e);
        }
    }
}
