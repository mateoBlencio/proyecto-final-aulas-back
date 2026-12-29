package ar.edu.utn.frc.siga.common.search;

import java.util.Arrays;

public final class LikePatterns {

    private LikePatterns() {}

    public static String escape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public static String containing(String text) {
        return "%" + escape(text) + "%";
    }

    /** One pattern per word, for {@link #everyWord}; null when the text has no words. */
    public static String[] words(String text) {
        return text == null || text.isBlank() ? null
                : Arrays.stream(text.strip().split("\\s+")).map(LikePatterns::containing).toArray(String[]::new);
    }

    /** SQL condition: every word is in some of the columns, ignoring case and accents. {@code param} takes {@link #words}. */
    public static String everyWord(String param, String... columns) {
        return "public.unaccent(lower(concat_ws(' ', " + String.join(", ", columns) + ")))"
                + " LIKE ALL (ARRAY(SELECT public.unaccent(lower(w)) FROM unnest(CAST(:" + param + " AS text[])) w))";
    }
}
