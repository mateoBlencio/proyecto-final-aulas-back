package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.util.HtmlText;
import ar.edu.utn.frc.siga.mailbox.exception.InvalidMailBodyException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

final class OutgoingHtml {

    private static final int MAX_TEXT = 10_000;
    private static final Safelist ALLOWED = new Safelist()
            .addTags("p", "br", "strong", "b", "em", "i", "ul", "ol", "li", "a")
            .addAttributes("a", "href")
            .addProtocols("a", "href", "http", "https", "mailto");

    private OutgoingHtml() {
    }

    static String clean(String html) {
        return parse(html).body().html();
    }

    static String forMail(String html) {
        Document mail = parse(html);
        String text = HtmlText.of(mail.body().html());
        if (text.isBlank()) {
            throw new InvalidMailBodyException("Escriba el mensaje.");
        }
        if (text.length() > MAX_TEXT) {
            throw new InvalidMailBodyException("El mensaje puede tener hasta 10000 caracteres.");
        }
        for (Element paragraph : mail.select("p")) {
            paragraph.attr("style", "margin:0 0 12px 0;");
            if (paragraph.childNodeSize() == 0) {
                paragraph.appendElement("br");
            }
        }
        mail.select("li > p").attr("style", "margin:0;");
        mail.select("ul, ol").attr("style", "margin:0 0 12px 0;padding-left:24px;");
        mail.select("a").attr("style", "color:#2f58cd;");
        return mail.body().html();
    }

    private static Document parse(String html) {
        Document clean = new Cleaner(ALLOWED).clean(Jsoup.parse(html == null ? "" : html));
        clean.outputSettings().prettyPrint(false).escapeMode(Entities.EscapeMode.xhtml);
        clean.select("a:not([href])").unwrap();
        return clean;
    }
}
