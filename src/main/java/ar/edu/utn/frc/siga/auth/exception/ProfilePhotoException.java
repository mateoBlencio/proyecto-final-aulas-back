package ar.edu.utn.frc.siga.auth.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class ProfilePhotoException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    private ProfilePhotoException(HttpStatus status, String title, String detail) {
        super(status, title, detail);
    }

    public static ProfilePhotoException missingFile() {
        return invalid("Elegí una imagen para subir.");
    }

    public static ProfilePhotoException unsupportedFormat() {
        return invalid("La foto tiene que ser una imagen JPEG o PNG.");
    }

    public static ProfilePhotoException unreadable() {
        return invalid("No se pudo leer la imagen. Probá con otro archivo JPEG o PNG.");
    }

    public static ProfilePhotoException tooManyPixels() {
        return invalid("La imagen tiene demasiados píxeles. El máximo es de 25 megapíxeles.");
    }

    public static ProfilePhotoException tooLarge() {
        return new ProfilePhotoException(HttpStatus.CONTENT_TOO_LARGE, "Foto demasiado grande",
                "La foto no puede superar los 2 MB.");
    }

    public static ProfilePhotoException notFound() {
        return new ProfilePhotoException(HttpStatus.NOT_FOUND, "Foto no encontrada",
                "El usuario no tiene foto de perfil.");
    }

    private static ProfilePhotoException invalid(String detail) {
        return new ProfilePhotoException(HttpStatus.BAD_REQUEST, "Foto inválida", detail);
    }
}
