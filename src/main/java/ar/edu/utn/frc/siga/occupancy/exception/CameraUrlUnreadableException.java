package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class CameraUrlUnreadableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CameraUrlUnreadableException(Long classroomId) {
        super(HttpStatus.CONFLICT, "No se pudo leer la URL de la cámara",
                "La URL guardada no se puede descifrar con la clave actual. Volvé a cargarla editando la cámara "
                        + "del aula.");
        withProperty("code", "CAMERA_URL_UNREADABLE");
    }
}
