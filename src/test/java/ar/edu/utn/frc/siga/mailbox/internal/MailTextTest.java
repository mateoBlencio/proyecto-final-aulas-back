package ar.edu.utn.frc.siga.mailbox.internal;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SOL-RN-13: contenido de un correo de la casilla")
class MailTextTest {

    @Test
    @DisplayName("prefiere el texto plano y nombra los adjuntos sin leerlos")
    void prefersPlainTextAndListsAttachments() throws Exception {
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText("No me sirve el aula.", "UTF-8");
        MimeBodyPart html = new MimeBodyPart();
        html.setContent("<p>Versión HTML</p>", "text/html; charset=UTF-8");
        MimeMultipart alternative = new MimeMultipart("alternative", plain, html);
        MimeBodyPart body = new MimeBodyPart();
        body.setContent(alternative);
        MimeBodyPart attachment = new MimeBodyPart();
        attachment.setText("contenido");
        attachment.setFileName("inscriptos.csv");
        attachment.setDisposition("attachment");
        MimeMessage message = message();
        message.setContent(new MimeMultipart(body, attachment));
        message.saveChanges();

        MailContent content = MailText.contentOf(message);

        assertThat(content.text()).isEqualTo("No me sirve el aula.");
        assertThat(content.attachments()).containsExactly("inscriptos.csv");
    }

    @Test
    @DisplayName("un correo solo HTML se convierte a texto, sin estilos ni scripts")
    void convertsHtmlOnlyMail() throws Exception {
        MimeMessage message = message();
        message.setContent("<html><head><style>p{color:red}</style></head><body><p>Hola</p>"
                + "<script>alert(1)</script><p>Son 60 &lt;alumnos&gt;<br>Gracias</p></body></html>",
                "text/html; charset=UTF-8");
        message.saveChanges();

        assertThat(MailText.contentOf(message).text()).isEqualTo("Hola\n\nSon 60 <alumnos>\nGracias");
    }

    @Test
    @DisplayName("separa la respuesta del texto citado")
    void splitsQuotedText() {
        MailText.Split split = MailText.splitQuoted(
                "Confirmo.\n\nEl lun, 9 sept 2026 a las 10:00, SIGA (<a@frc.utn.edu.ar>)\nescribió:\n\n> Aula 201\n> Saludos");

        assertThat(split.body()).isEqualTo("Confirmo.");
        assertThat(split.quoted()).startsWith("El lun, 9 sept").contains("> Aula 201");
    }

    @Test
    @DisplayName("si todo el correo es una cita, no lo deja vacío")
    void keepsFullyQuotedMail() {
        MailText.Split split = MailText.splitQuoted("> Aula 201");

        assertThat(split.body()).isEqualTo("> Aula 201");
        assertThat(split.quoted()).isNull();
    }

    @Test
    @DisplayName("sin cita, el texto queda entero")
    void leavesPlainMailAlone() {
        assertThat(MailText.splitQuoted("El aula escribió historia.\nGracias").quoted()).isNull();
    }

    private static MimeMessage message() {
        return new MimeMessage(Session.getInstance(new Properties()));
    }
}
