package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class DuplicateCannedReplyException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public DuplicateCannedReplyException() {
        super(HttpStatus.CONFLICT, "Respuesta repetida", "Ya hay una respuesta predefinida con ese nombre.");
    }
}
