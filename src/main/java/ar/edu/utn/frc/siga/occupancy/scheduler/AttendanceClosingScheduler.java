package ar.edu.utn.frc.siga.occupancy.scheduler;

import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCloser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "siga.occupancy.closing", name = "enabled", havingValue = "true")
public class AttendanceClosingScheduler {

    private final AttendanceCloser closer;

    @Scheduled(fixedDelayString = "${siga.occupancy.closing.interval}")
    public void run() {
        try {
            closer.closeFinished();
        } catch (RuntimeException e) {
            log.error("Falló el cierre de la asistencia de las clases; se reintenta en el próximo ciclo", e);
        }
    }
}
