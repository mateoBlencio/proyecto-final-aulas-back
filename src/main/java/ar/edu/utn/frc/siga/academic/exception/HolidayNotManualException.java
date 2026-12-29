package ar.edu.utn.frc.siga.academic.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

public class HolidayNotManualException extends SigaAppException {

    public HolidayNotManualException() {
        super(HttpStatus.CONFLICT, "Feriado de SysAcad", "Los feriados de SysAcad no se quitan desde SIGA.");
    }
}
