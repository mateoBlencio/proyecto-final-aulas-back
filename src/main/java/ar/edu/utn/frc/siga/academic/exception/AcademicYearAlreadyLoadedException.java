package ar.edu.utn.frc.siga.academic.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

public class AcademicYearAlreadyLoadedException extends SigaAppException {

    public AcademicYearAlreadyLoadedException(int year) {
        super(HttpStatus.CONFLICT, "Año académico ya cargado",
                "Los tres períodos de " + year + " ya existen. Para cambiar sus fechas, editá cada período.");
    }
}
