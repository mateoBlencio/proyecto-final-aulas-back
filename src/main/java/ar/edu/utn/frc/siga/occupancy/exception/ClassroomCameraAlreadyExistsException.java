package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class ClassroomCameraAlreadyExistsException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ClassroomCameraAlreadyExistsException(Long classroomId) {
        super(HttpStatus.CONFLICT, "El aula ya tiene cámara",
                "El aula " + classroomId + " ya tiene una cámara cargada.");
        withProperty("code", "CAMERA_ALREADY_EXISTS");
    }
}
