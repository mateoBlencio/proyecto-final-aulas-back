package ar.edu.utn.frc.siga.common.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/** Avatar collections the frontend can draw. */
public enum AvatarStyle {
    PLANETS, CONSTELLATION, SHAPES, WAVES, GLASS, SQUIRCLES, PATCHWORK, LANDSCAPE, SKYLINE, CATS, DOGS, BEARS, JONNA,
    OPEN_PEEPS, SHADOWS, SLICE, SHAPE_GRID;

    private static final List<AvatarStyle> OFFERED = List.of(PLANETS, JONNA, SHADOWS, SLICE, SHAPE_GRID);

    /** The variants of each collection that the frontend offers. */
    public static final List<String> SEEDS = IntStream.rangeClosed(1, 24).mapToObj(n -> "p" + n).toList();

    /** The collections a user can choose from; the others only draw avatars saved before they were retired. */
    public static List<AvatarStyle> offered() {
        return OFFERED;
    }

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
