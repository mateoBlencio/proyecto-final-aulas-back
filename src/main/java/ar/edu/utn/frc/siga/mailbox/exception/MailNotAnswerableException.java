package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailNotAnswerableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailNotAnswerableException() {
        super(HttpStatus.CONFLICT, "Correo fuera de Recibidos", "Pase el correo a Recibidos para poder responderlo.");
    }
}
