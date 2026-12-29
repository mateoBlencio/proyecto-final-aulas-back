package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailNotSentException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailNotSentException() {
        super(HttpStatus.CONFLICT, "Correo no enviado",
                "El envío de correos está deshabilitado. Habilítelo en Configuración para poder enviar.");
    }
}
