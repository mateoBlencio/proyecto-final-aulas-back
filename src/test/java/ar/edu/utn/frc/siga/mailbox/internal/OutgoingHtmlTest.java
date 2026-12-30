package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.exception.InvalidMailBodyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("SOL-RN-13: formato de los correos que se escriben en SIGA")
class OutgoingHtmlTest {

    @Test
    @DisplayName("conserva negrita, cursiva, listas y enlaces")
    void keepsBasicFormat() {
        assertThat(OutgoingHtml.clean("<p>Á <strong>a</strong> <em>b</em></p><ul><li><p>c</p></li></ul>"
                + "<p><a href=\"https://utn.edu.ar\">d</a></p>"))
                .isEqualTo("<p>Á <strong>a</strong> <em>b</em></p><ul><li><p>c</p></li></ul>"
                        + "<p><a href=\"https://utn.edu.ar\">d</a></p>");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<script>alert(1)</script>x", "<img src=x onerror=alert(1)>x", "<a href=\"javascript:alert(1)\">x</a>",
            "<p onclick=\"a()\" style=\"position:fixed\">x</p>", "<table><tr><td>x</td></tr></table>", "<iframe></iframe>x"})
    @DisplayName("descarta todo lo demás")
    void dropsTheRest(String html) {
        assertThat(OutgoingHtml.clean(html)).doesNotContain("script", "onerror", "onclick", "style", "<td", "iframe", "<a")
                .contains("x");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<p></p>", "<p><br></p>", "<script>hola</script>", "&nbsp;"})
    @DisplayName("un mensaje sin texto no se envía")
    void rejectsEmpty(String html) {
        assertThatThrownBy(() -> OutgoingHtml.forMail(html)).isInstanceOf(InvalidMailBodyException.class);
    }

    @Test
    @DisplayName("el límite de 10000 caracteres cuenta el texto, no las etiquetas")
    void limitsText() {
        assertThat(OutgoingHtml.forMail("<strong>" + "a".repeat(10_000) + "</strong>")).isNotBlank();
        assertThatThrownBy(() -> OutgoingHtml.forMail("a".repeat(10_001))).isInstanceOf(InvalidMailBodyException.class);
    }
}
