package ar.edu.utn.frc.siga.common.dto;

import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import io.swagger.v3.oas.annotations.media.Schema;

/** Avatar chosen by a user. The frontend draws it; the same style and seed always give the same drawing. */
@Schema(description = "Avatar elegido. Nulo si no eligió uno; nunca viene junto con photoVersion.")
public record AvatarDto(AvatarStyle style, String seed) {

    /** Null without a style. */
    public static AvatarDto of(AvatarStyle style, String seed) {
        return style == null ? null : new AvatarDto(style, seed);
    }
}
