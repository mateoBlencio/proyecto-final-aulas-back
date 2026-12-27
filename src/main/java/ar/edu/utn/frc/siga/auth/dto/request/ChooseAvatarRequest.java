package ar.edu.utn.frc.siga.auth.dto.request;

import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ChooseAvatarRequest(
        @NotNull(message = "Elegí un estilo de la lista.") AvatarStyle style,
        @NotNull(message = "Falta la semilla del avatar.")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}",
                message = "Tiene que tener de 1 a 64 letras sin acento, números, guiones o guiones bajos.")
        String seed) {
}
