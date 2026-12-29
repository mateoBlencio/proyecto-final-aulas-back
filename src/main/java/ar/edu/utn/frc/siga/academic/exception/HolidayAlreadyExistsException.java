package ar.edu.utn.frc.siga.academic.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

public class HolidayAlreadyExistsException extends SigaAppException {

    public HolidayAlreadyExistsException(String description) {
        super(HttpStatus.CONFLICT, "Fecha ya cargada",
                description == null ? "Ese día ya es feriado." : "Ese día ya es feriado: " + description + ".");
    }
}
