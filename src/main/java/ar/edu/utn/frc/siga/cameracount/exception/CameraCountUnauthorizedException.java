package ar.edu.utn.frc.siga.cameracount.exception;

import org.springframework.modulith.NamedInterface;

import java.io.Serial;

@NamedInterface("api")
public class CameraCountUnauthorizedException extends CameraCountFailedException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CameraCountUnauthorizedException(String detail) {
        super(detail);
    }
}
