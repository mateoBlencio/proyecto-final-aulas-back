package ar.edu.utn.frc.siga.common.util;

import org.springframework.web.util.HtmlUtils;

import java.util.Locale;
import java.util.Set;

public final class HtmlText {

    private static final Set<String> HIDDEN = Set.of("style", "script", "head", "title");
    private static final Set<String> PARAGRAPHS = Set.of("p", "h1", "h2", "h3", "h4", "blockquote", "ul", "ol", "table");
    private static final Set<String> LINES = Set.of("div", "tr", "li");

    private HtmlText() {
    }

    public static String of(String html) {
        String lower = html.toLowerCase(Locale.ROOT);
        StringBuilder text = new StringBuilder();
        int position = 0;
        while (position < html.length()) {
            int open = html.indexOf('<', position);
            if (open < 0) {
                appendText(text, html.substring(position));
                break;
            }
            appendText(text, html.substring(position, open));
            if (html.startsWith("<!--", open)) {
                position = after(html, "-->", open);
                continue;
            }
            int close = html.indexOf('>', open);
            if (close < 0) {
                break;
            }
            String name = tagName(lower, open);
            if (HIDDEN.contains(name) && lower.charAt(open + 1) != '/') {
                position = after(lower, ">", after(lower, "</" + name, close));
                continue;
            }
            appendBreak(text, name);
            position = close + 1;
        }
        return text.toString().replaceAll(" ?\n ?", "\n").strip();
    }

    private static int after(String html, String mark, int from) {
        int found = html.indexOf(mark, from);
        return found < 0 ? html.length() : found + mark.length();
    }

    private static String tagName(String lower, int open) {
        int start = lower.charAt(open + 1) == '/' ? open + 2 : open + 1;
        int end = start;
        while (end < lower.length() && Character.isLetterOrDigit(lower.charAt(end))) {
            end++;
        }
        return lower.substring(start, end);
    }

    private static void appendText(StringBuilder text, String raw) {
        String collapsed = HtmlUtils.htmlUnescape(raw.replaceAll("\\s+", " ")).replace('\u00a0', ' ');
        boolean startsLine = text.isEmpty() || Character.isWhitespace(text.charAt(text.length() - 1));
        text.append(startsLine ? collapsed.stripLeading() : collapsed);
    }

    private static void appendBreak(StringBuilder text, String tag) {
        if (tag.equals("br")) {
            text.append('\n');
        } else if (PARAGRAPHS.contains(tag)) {
            ensureNewlines(text, 2);
        } else if (LINES.contains(tag)) {
            ensureNewlines(text, 1);
        } else if (tag.equals("td") || tag.equals("th")) {
            appendText(text, " ");
        }
    }

    private static void ensureNewlines(StringBuilder text, int wanted) {
        while (!text.isEmpty() && text.charAt(text.length() - 1) == ' ') {
            text.setLength(text.length() - 1);
        }
        int present = 0;
        while (present < text.length() && text.charAt(text.length() - 1 - present) == '\n') {
            present++;
        }
        if (!text.isEmpty()) {
            text.append("\n".repeat(Math.max(0, wanted - present)));
        }
    }
}
