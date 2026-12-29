package ar.edu.utn.frc.siga.occupancy.dto.request;

import ar.edu.utn.frc.siga.cameracount.client.RtspUrls;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ClassroomCameraRequestDto(
        @Schema(description = "rtsp(s)://usuario:clave@host[:puerto]/ruta. Los caracteres especiales de la clave "
                + "van codificados (@ como %40).")
        @NotBlank
        @Size(max = 2048)
        @Pattern(regexp = "(?i)rtsps?://[^\\s:/@]+:[^\\s/@]+@[^\\s/@]+/\\S+",
                message = "debe tener la forma rtsp://usuario:clave@host[:puerto]/ruta")
        String rtspUrl,
        @Schema(description = "Guarda la cámara como no verificada si el servicio de conteo no puede probarla. "
                + "Omitido equivale a false.")
        Boolean allowUnverified,
        @Schema(description = "Contraseña de quien hace el cambio.")
        @NotBlank
        @Size(max = 72)
        String currentPassword
) {

    public boolean unverifiedAllowed() {
        return Boolean.TRUE.equals(allowUnverified);
    }

    @Override
    public String toString() {
        return "ClassroomCameraRequestDto[rtspUrl=" + RtspUrls.mask(rtspUrl)
                + ", allowUnverified=" + allowUnverified + "]";
    }
}
