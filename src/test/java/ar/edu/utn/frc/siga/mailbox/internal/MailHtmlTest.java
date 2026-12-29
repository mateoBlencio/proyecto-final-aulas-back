package ar.edu.utn.frc.siga.mailbox.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SOL-RN-13: HTML seguro de un correo de la casilla")
class MailHtmlTest {

    private static final String PIXEL = "data:image/png;base64,iVBORw0KGgo=";

    private static String clean(String html) {
        return MailHtml.of(html, Map.of()).html();
    }

    @Test
    @DisplayName("conserva formato, colores y tablas")
    void keepsFormatting() {
        String html = clean("<table width=\"600\" bgcolor=\"#ffffff\"><tr><td style=\"color: #1636b8; padding: 8px\">"
                + "<b>Hola</b> <i>Ana</i></td></tr></table>");

        assertThat(html).contains("<b>Hola</b>", "<i>Ana</i>", "bgcolor=\"#ffffff\"", "color: #1636b8", "padding: 8px");
    }

    @ParameterizedTest
    @DisplayName("quita todo lo que puede ejecutar código, cargar algo o mandar datos")
    @ValueSource(strings = {
            "<script>robar()</script>",
            "<img src=x onerror=robar()>",
            "<svg onload=robar()><script>robar()</script></svg>",
            "<iframe src=\"https://robar.example\"></iframe>",
            "<object data=\"https://robar.example\"></object><embed src=\"https://robar.example\">",
            "<form action=\"https://robar.example\"><input name=clave><button>robar</button></form>",
            "<meta http-equiv=refresh content=\"0;url=https://robar.example\">",
            "<base href=\"https://robar.example\"><link rel=stylesheet href=\"https://robar.example\">",
            "<style>@import url(https://robar.example)</style>",
            "<a href=\"javascript:robar()\">",
            "<a href=\"java&#10;script:robar()\">",
            "<a href=\"data:text/html,robar()\">",
            "<div style=\"background: url(https://robar.example)\">",
            "<div style=\"background: u\\72l(https://robar.example)\">",
            "<div style=\"width: expression(robar())\">",
            "<div style=\"background-image: image-set('https://robar.example' 1x)\">",
            "<img src=\"data:image/svg+xml;base64,robar\">",
            "<table background=\"https://robar.example\"><tr><td background=\"https://robar.example\">",
            "<math><mtext><style><img src=x onerror=robar()></style></mtext></math>",
            "<video poster=\"https://robar.example\" src=\"https://robar.example\"></video>",
            "<img srcset=\"https://robar.example 1x\">"
    })
    void removesActiveContent(String attack) {
        assertThat(clean("<p>Antes</p>" + attack + "</a></div>")).contains("Antes")
                .doesNotContain("robar(", "https://robar", "javascript", "onerror", "<style", "<form", "<svg", "expression");
    }

    @Test
    @DisplayName("un enlace web o de correo se abre afuera, sin dar referencia de SIGA")
    void linksOpenOutside() {
        String html = clean("<a href=\"https://utn.edu.ar/x\" onclick=\"robar()\" target=\"_top\">sitio</a>"
                + "<a href=\"mailto:a@utn.edu.ar\">correo</a>");

        assertThat(html).contains("href=\"https://utn.edu.ar/x\"", "href=\"mailto:a@utn.edu.ar\"")
                .doesNotContain("_top", "onclick");
        assertThat(html.split("target=\"_blank\"", -1)).hasSize(3);
        assertThat(html.split("rel=\"noopener noreferrer nofollow\"", -1)).hasSize(3);
    }

    @Test
    @DisplayName("una imagen remota sale sin src, para que nada la cargue hasta que se pida")
    void remoteImagesAreInert() {
        MailHtml.Rendered mail = MailHtml.of("<img src=\"http://img.example/a.png\" alt=\"Logo\" width=\"80\">", Map.of());

        assertThat(mail.remoteImages()).isTrue();
        assertThat(mail.html()).contains("data-remote-src=\"https://img.example/a.png\"", "alt=\"Logo\"", "width=\"80\"")
                .doesNotContain(" src=");
    }

    @Test
    @DisplayName("quien escribe el correo no puede inventar una imagen remota por su cuenta")
    void ignoresForgedMarker() {
        MailHtml.Rendered mail = MailHtml.of("<img data-remote-src=\"https://robar.example\">", Map.of());

        assertThat(mail.remoteImages()).isFalse();
        assertThat(mail.html()).doesNotContain("robar");
    }

    @Test
    @DisplayName("una imagen incluida en el correo se muestra; si no vino, se quita")
    void inlinesEmbeddedImages() {
        MailHtml.Rendered mail = MailHtml.of("<img src=\"cid:logo@x\"><img src=\"cid:falta\" alt=\"nada\">",
                Map.of("logo@x", PIXEL));

        assertThat(mail.remoteImages()).isFalse();
        assertThat(mail.html()).contains("src=\"" + PIXEL + "\"").doesNotContain("cid:", "nada");
    }

    @Test
    @DisplayName("separa el texto citado de Gmail, Thunderbird y Outlook")
    void splitsQuotes() {
        String gmail = "<div>Confirmo.</div><div class=\"gmail_quote\"><div>El lunes escribió:</div><blockquote>Aula 201"
                + "</blockquote></div>";
        String thunderbird = "<p>Confirmo.</p><div class=\"moz-cite-prefix\">El lunes escribió:</div>"
                + "<blockquote type=\"cite\">Aula 201</blockquote>";
        String outlook = "<div>Confirmo.</div><div id=\"divRplyFwdMsg\">De: SIGA</div><div>Aula 201</div>";

        for (String source : new String[] {gmail, thunderbird, outlook}) {
            MailHtml.Rendered mail = MailHtml.of(source, Map.of());
            assertThat(mail.html()).contains("Confirmo.").doesNotContain("Aula 201");
            assertThat(mail.quoted()).contains("Aula 201");
        }
    }

    @Test
    @DisplayName("si todo es una cita no deja el correo vacío")
    void keepsFullyQuoted() {
        MailHtml.Rendered mail = MailHtml.of("<div class=\"gmail_quote\">Aula 201</div>", Map.of());

        assertThat(mail.html()).contains("Aula 201");
        assertThat(mail.quoted()).isNull();
    }
}
