package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class InvalidMailBodyException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidMailBodyException(String detail) {
        super(HttpStatus.BAD_REQUEST, "Mensaje inválido", detail);
    }
}
