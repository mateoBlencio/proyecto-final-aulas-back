package ar.edu.utn.frc.siga.mailbox.internal;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class MailHtml {

    static final Pattern INLINE_IMAGE = Pattern.compile("data:image/(png|jpe?g|gif|webp);base64,[A-Za-z0-9+/=\\s]+",
            Pattern.CASE_INSENSITIVE);

    private static final String REMOTE_SOURCE = "data-remote-src";
    private static final String NOT_SHOWN = "script, style, title, noscript, template, svg, math, object, iframe, "
            + "video, audio, select, textarea, button";
    private static final String QUOTE = ".gmail_quote_container, .gmail_quote, .moz-cite-prefix, #appendonsend, "
            + "#divRplyFwdMsg, blockquote[type=cite]";
    private static final Pattern CSS_FUNCTION = Pattern.compile("\\b(rgba?|hsla?|calc)\\([^()]*\\)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAIN_CSS_VALUE = Pattern.compile("[^()\\\\@<>{}]+");
    private static final Set<String> CSS_PROPERTIES = Set.of("clear", "color", "direction", "display", "float", "height",
            "letter-spacing", "line-height", "opacity", "overflow", "overflow-wrap", "table-layout", "vertical-align",
            "visibility", "white-space", "width", "word-break", "word-wrap", "max-height", "max-width", "min-height",
            "min-width", "box-sizing");
    private static final List<String> CSS_FAMILIES = List.of("background", "border", "font", "list-style", "margin",
            "padding", "text");
    private static final Safelist ALLOWED = Safelist.relaxed()
            .addTags("abbr", "address", "article", "aside", "big", "center", "del", "details", "figcaption", "figure",
                    "font", "footer", "header", "hr", "ins", "kbd", "main", "mark", "s", "samp", "section", "summary",
                    "tt", "var", "wbr")
            .addAttributes(":all", "style", "dir", "lang", "title", "align", "valign", "bgcolor", "width", "height")
            .addAttributes("font", "color", "face", "size")
            .addAttributes("hr", "color", "size", "noshade")
            .addAttributes("table", "border", "cellpadding", "cellspacing")
            .addAttributes("td", "nowrap")
            .addAttributes("th", "nowrap")
            .removeProtocols("a", "href", "ftp")
            .addProtocols("a", "href", "tel")
            .addProtocols("img", "src", "cid", "data")
            .addEnforcedAttribute("a", "target", "_blank")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer nofollow");

    private MailHtml() {
    }

    record Rendered(String html, String quoted, boolean remoteImages) {
    }

    static Rendered of(String source, Map<String, String> inlineImages) {
        Document mail = Jsoup.parse(source);
        mail.outputSettings().prettyPrint(false);
        mail.select(NOT_SHOWN).remove();
        Document quote = takeQuote(mail);
        Document body = clean(mail, inlineImages);
        if (quote == null) {
            return rendered(body, null);
        }
        Document quoted = clean(quote, inlineImages);
        if (isEmpty(body)) {
            body.body().append(quoted.body().html());
            return rendered(body, null);
        }
        return rendered(body, quoted);
    }

    static String ofText(String text) {
        return "<div style=\"white-space: pre-wrap\">" + HtmlUtils.htmlEscape(text) + "</div>";
    }

    private static Rendered rendered(Document body, Document quoted) {
        boolean remote = Stream.of(body, quoted).anyMatch(part -> part != null && !part.select(attribute()).isEmpty());
        return new Rendered(body.body().html(), quoted == null ? null : quoted.body().html(), remote);
    }

    private static String attribute() {
        return "[" + REMOTE_SOURCE + "]";
    }

    private static boolean isEmpty(Document mail) {
        return !mail.body().hasText() && mail.select("img").isEmpty();
    }

    private static Document takeQuote(Document mail) {
        Element start = mail.body().selectFirst(QUOTE);
        if (start == null) {
            return null;
        }
        List<Element> taken = new ArrayList<>(List.of(start));
        if (start.hasClass("moz-cite-prefix")) {
            Element cited = start.nextElementSibling();
            if (cited != null && cited.is("blockquote")) {
                taken.add(cited);
            }
        } else if (!start.id().isEmpty()) {
            taken.addAll(start.nextElementSiblings());
        }
        Document quote = Document.createShell("");
        quote.outputSettings().prettyPrint(false);
        taken.forEach(element -> quote.body().appendChild(element));
        return quote;
    }

    private static Document clean(Document mail, Map<String, String> inlineImages) {
        Document clean = new Cleaner(ALLOWED).clean(mail);
        clean.select("[style]").forEach(MailHtml::cleanStyle);
        clean.select("img").forEach(image -> cleanImage(image, inlineImages));
        return clean;
    }

    private static void cleanStyle(Element element) {
        String style = element.attr("style").lines().collect(Collectors.joining(" "));
        String safe = Stream.of(style.split(";")).map(MailHtml::safeDeclaration).filter(text -> !text.isEmpty())
                .collect(Collectors.joining("; "));
        if (safe.isEmpty()) {
            element.removeAttr("style");
        } else {
            element.attr("style", safe);
        }
    }

    private static String safeDeclaration(String declaration) {
        int colon = declaration.indexOf(':');
        if (colon < 0) {
            return "";
        }
        String property = declaration.substring(0, colon).strip().toLowerCase(Locale.ROOT);
        String value = declaration.substring(colon + 1).strip();
        boolean known = CSS_PROPERTIES.contains(property)
                || CSS_FAMILIES.stream().anyMatch(family -> property.equals(family) || property.startsWith(family + "-"));
        boolean plain = PLAIN_CSS_VALUE.matcher(CSS_FUNCTION.matcher(value).replaceAll("0")).matches();
        return known && plain ? property + ": " + value : "";
    }

    private static void cleanImage(Element image, Map<String, String> inlineImages) {
        String source = image.attr("src").strip();
        String scheme = source.substring(0, source.indexOf(':') + 1).toLowerCase(Locale.ROOT);
        image.removeAttr("src");
        switch (scheme) {
            case "http:", "https:" -> image.attr(REMOTE_SOURCE, "https:" + source.substring(scheme.length()));
            case "cid:" -> embed(image, inlineImages.get(source.substring(scheme.length())));
            case "data:" -> embed(image, source);
            default -> image.remove();
        }
    }

    private static void embed(Element image, String data) {
        if (data == null || !INLINE_IMAGE.matcher(data).matches()) {
            image.remove();
        } else {
            image.attr("src", data);
        }
    }
}
