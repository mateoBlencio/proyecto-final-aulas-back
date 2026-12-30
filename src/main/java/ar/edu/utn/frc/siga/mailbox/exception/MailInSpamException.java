package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailInSpamException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailInSpamException() {
        super(HttpStatus.CONFLICT, "Correo en Spam", "Pase el correo a Recibidos para poder responderlo.");
    }
}
