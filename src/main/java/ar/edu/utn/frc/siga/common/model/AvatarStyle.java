package ar.edu.utn.frc.siga.common.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Locale;

/** Avatar collections the frontend can draw. */
public enum AvatarStyle {
    PLANETS, CONSTELLATION, SHAPES, WAVES, GLASS, SQUIRCLES, PATCHWORK, LANDSCAPE, SKYLINE, CATS, DOGS, BEARS, JONNA,
    OPEN_PEEPS;

    @JsonValue
    public String id() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** Null for an unknown id, so that request validation reports the field. */
    @JsonCreator
    static AvatarStyle fromId(String id) {
        return Arrays.stream(values()).filter(style -> style.id().equals(id)).findFirst().orElse(null);
    }
}
