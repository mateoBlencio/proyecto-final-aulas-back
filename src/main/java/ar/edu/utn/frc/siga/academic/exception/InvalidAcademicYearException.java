package ar.edu.utn.frc.siga.academic.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

public class InvalidAcademicYearException extends SigaAppException {

    public InvalidAcademicYearException(String detail) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "Carga de año académico inválida", detail);
    }
}
