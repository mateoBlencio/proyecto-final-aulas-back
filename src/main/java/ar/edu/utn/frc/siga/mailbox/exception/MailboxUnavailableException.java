package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailboxUnavailableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailboxUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "Casilla no disponible",
                "No se pudo conectar con la casilla de correo. Reintente en unos minutos.", cause);
    }
}
