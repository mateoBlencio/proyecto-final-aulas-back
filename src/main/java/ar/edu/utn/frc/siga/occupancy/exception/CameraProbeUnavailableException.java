package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class CameraProbeUnavailableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CameraProbeUnavailableException(SigaAppException cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "No se pudo probar la cámara",
                "El servicio de conteo no pudo probar la conexión. La URL no se guardó: se puede repetir el pedido "
                        + "con allowUnverified=true para guardarla sin verificar.",
                cause);
        withProperty("code", "CAMERA_PROBE_UNAVAILABLE");
        String retryAfter = cause.getHeaders().get("Retry-After");
        if (retryAfter != null) {
            withHeader("Retry-After", retryAfter);
        }
    }
}
