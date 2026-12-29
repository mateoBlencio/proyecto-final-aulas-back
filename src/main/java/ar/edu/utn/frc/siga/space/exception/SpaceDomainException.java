package ar.edu.utn.frc.siga.space.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;
import java.util.List;
import java.util.Map;

public class SpaceDomainException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public SpaceDomainException(String message) {
        super(HttpStatus.BAD_REQUEST, "Space domain error", message);
    }

    public SpaceDomainException(String message, String field, String fieldMessage) {
        this(message);
        withProperty("errors", Map.of(field, List.of(fieldMessage)));
    }
}
