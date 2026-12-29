package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class ClassroomUnavailableForCameraException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ClassroomUnavailableForCameraException(Long classroomId) {
        super(HttpStatus.CONFLICT, "Aula no disponible",
                "El aula " + classroomId + " no está disponible: no se puede cargar ni editar su cámara.");
        withProperty("code", "CLASSROOM_UNAVAILABLE_FOR_CAMERA");
    }
}
