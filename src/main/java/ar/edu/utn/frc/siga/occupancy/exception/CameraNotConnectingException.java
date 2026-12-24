package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import ar.edu.utn.frc.siga.cameracount.model.CameraProbeFailure;
import org.springframework.http.HttpStatus;

import java.io.Serial;

public class CameraNotConnectingException extends SigaAppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CameraNotConnectingException(CameraProbeFailure failure) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "La cámara no conecta",
                "No se pudo obtener imagen de la cámara. La URL no se guardó.");
        withProperty("code", "CAMERA_NOT_CONNECTING");
        withProperty("failure", failure);
    }
}
