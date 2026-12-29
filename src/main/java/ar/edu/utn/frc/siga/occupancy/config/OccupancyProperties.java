package ar.edu.utn.frc.siga.occupancy.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Base64;

@Slf4j
@Getter
@Setter
@ConfigurationProperties(prefix = "siga.occupancy")
public class OccupancyProperties {

    private static final int KEY_BYTES = 32;
    private static final String INVALID_KEY =
            "siga.occupancy.camera-url-key (CAMERA_URL_KEY) debe ser base64 de 32 bytes";

    private String cameraUrlKey;

    private boolean cameraUrlKeyRequired = true;

    private Planning planning = new Planning();

    private Worker worker = new Worker();

    @Getter
    @Setter
    public static class Planning {

        private int horizonDays = 2;
    }

    @Getter
    @Setter
    public static class Worker {

        private Duration lease = Duration.ofMinutes(5);

        private Duration unavailablePause = Duration.ofMinutes(2);

        private Duration unauthorizedPause = Duration.ofMinutes(10);
    }

    // Se valida acá y no con Bean Validation: el reporte de error de binding imprime el valor rechazado.
    @PostConstruct
    public void validate() {
        if (cameraUrlKey == null || cameraUrlKey.isBlank()) {
            if (cameraUrlKeyRequired) {
                throw new IllegalStateException("Falta siga.occupancy.camera-url-key (CAMERA_URL_KEY)");
            }
            log.warn("Sin CAMERA_URL_KEY: no se pueden cargar cámaras de aula en este entorno");
            return;
        }
        if (decodedKey().length != KEY_BYTES) {
            throw new IllegalStateException(INVALID_KEY);
        }
    }

    private byte[] decodedKey() {
        try {
            return Base64.getDecoder().decode(cameraUrlKey.trim());
        } catch (IllegalArgumentException e) {
            // Sin causa: el mensaje del decoder cita caracteres de la clave.
            throw new IllegalStateException(INVALID_KEY);
        }
    }
}
