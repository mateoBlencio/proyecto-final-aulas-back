package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class CameraEncryptionUnavailableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CameraEncryptionUnavailableException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "Cifrado de cámaras no disponible",
                "Este entorno no tiene configurada la clave para guardar la URL de las cámaras.");
        withProperty("code", "CAMERA_ENCRYPTION_UNAVAILABLE");
    }
}
