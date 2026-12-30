package ar.edu.utn.frc.siga.mailbox.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class MailAttachmentNotReadableException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public MailAttachmentNotReadableException() {
        super(HttpStatus.CONFLICT, "Adjunto demasiado grande", "El archivo supera los 25 MB. Ábralo desde el correo institucional.");
    }
}
