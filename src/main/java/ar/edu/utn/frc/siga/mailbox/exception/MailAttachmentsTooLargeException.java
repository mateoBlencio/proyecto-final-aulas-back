package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailAttachmentsTooLargeException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailAttachmentsTooLargeException() {
        super(HttpStatus.CONTENT_TOO_LARGE, "Adjuntos demasiado grandes", "Los adjuntos pueden sumar hasta 10 MB por correo.");
    }
}
