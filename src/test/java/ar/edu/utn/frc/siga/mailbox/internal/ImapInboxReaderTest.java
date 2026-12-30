package ar.edu.utn.frc.siga.mailbox.internal;

import java.nio.charset.StandardCharsets;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailAttachmentDto;
import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("SOL-RN-13: lectura de la casilla por IMAP")
class ImapInboxReaderTest {

    private FakeImapServer server;
    private MailboxProperties properties;
    private ImapInboxReader reader;

    @BeforeEach
    void setUp() throws IOException {
        server = new FakeImapServer("MOVE UIDPLUS");
        server.deliver("INBOX", 77, "graciela@frc.utn.edu.ar", "=?UTF-8?Q?Re:_Qu=C3=ADmica?=", "No me alcanza.");
        properties = new MailboxProperties();
        properties.setAddress("casilla@frc.utn.edu.ar");
        properties.getImap().setHost("127.0.0.1");
        properties.getImap().setPort(server.port());
        properties.getImap().setSsl(false);
        properties.getImap().setUsername("casilla");
        properties.getImap().setPassword("prueba");
        reader = new ImapInboxReader(properties, Clock.fixed(Instant.parse("2026-09-10T12:00:00Z"), ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() throws IOException {
        server.close();
    }

    @Test
    @DisplayName("lee remitente, asunto, fecha y si está sin leer")
    void readsEnvelopes() {
        List<StoredMail> mails = mails(MailFolder.INBOX);

        assertThat(mails).hasSize(1);
        StoredMail mail = mails.getFirst();
        assertThat(mail.name()).isEqualTo("Graciela Montoya");
        assertThat(mail.email()).isEqualTo("graciela@frc.utn.edu.ar");
        assertThat(mail.subject()).isEqualTo("Re: Química");
        assertThat(mail.sentAt()).isEqualTo(Instant.parse("2026-09-09T17:32:00Z"));
        assertThat(mail.seen()).isFalse();
        assertThat(mail.outgoing()).isFalse();
        assertThat(mail.key()).isEqualTo(new MailKey("INBOX", 77));
    }

    @Test
    @DisplayName("leer el texto no marca el correo como leído")
    void readsContentWithoutMarkingIt() {
        MailKey key = new MailKey("INBOX", 77);

        assertThat(reader.contents(List.of(key)).get(key).text()).isEqualTo("No me alcanza.");
        assertThat(server.commands).noneMatch(c -> c.contains("STORE")).anyMatch(c -> c.contains("EXAMINE"));
    }

    @Test
    @DisplayName("marca como leído solo cuando se pide")
    void storesTheSeenFlag() {
        reader.markSeen(List.of(new MailKey("INBOX", 77)), true);

        assertThat(server.commands).anyMatch(c -> c.contains("STORE") && c.contains("+FLAGS") && c.contains("\\Seen"));
    }

    @Test
    @DisplayName("sin host no hay recepción; con el servidor caído avisa que no está disponible")
    void reportsConfigurationAndOutage() throws IOException {
        server.close();
        assertThatThrownBy(() -> mails(MailFolder.INBOX)).isInstanceOf(MailboxUnavailableException.class);

        properties.getImap().setHost("");
        assertThat(reader.isConfigured()).isFalse();
    }

    @Test
    @DisplayName("marcar como leído no borra lo que otro programa dejó marcado para eliminar")
    void markingAsSeenDoesNotExpunge() {
        server.deliver("INBOX", 78, "otro@frc.utn.edu.ar", "Consulta", "Hola").flags.add("\\Deleted");

        reader.markSeen(List.of(new MailKey("INBOX", 77)), true);

        assertThat(server.uids("INBOX")).containsExactly(77L, 78L);
    }

    @Test
    @DisplayName("encuentra Spam por el atributo del servidor aunque el nombre no lo diga")
    void findsSpamBySpecialUse() {
        server.folder("Filtrados", "\\HasNoChildren \\Junk").deliver("Filtrados", 5, "graciela@frc.utn.edu.ar", "Re: Aula", "Sí");

        InboxContent content = reader.recent(Set.of(MailFolder.INBOX, MailFolder.SPAM));

        assertThat(content.folders()).containsExactlyInAnyOrder(MailFolder.INBOX, MailFolder.SPAM);
        assertThat(content.mails()).filteredOn(mail -> mail.place() == MailFolder.SPAM)
                .extracting(StoredMail::key).containsExactly(new MailKey("Filtrados", 5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Junk", "spam", "INBOX/Spam", "Correo no deseado", "Junk E-mail"})
    @DisplayName("sin atributo, encuentra Spam por los nombres habituales")
    void findsSpamByName(String name) {
        server.folder(name, "\\HasNoChildren");

        assertThat(reader.recent(Set.of(MailFolder.SPAM)).folders()).containsExactly(MailFolder.SPAM);
    }

    @Test
    @DisplayName("el nombre configurado manda sobre la detección, y sin carpeta de Spam no la ofrece")
    void prefersTheConfiguredFolder() {
        server.folder("Junk", "\\Junk").folder("Cuarentena", "\\HasNoChildren")
                .deliver("Cuarentena", 9, "graciela@frc.utn.edu.ar", "Aula", "Sí");
        properties.getImap().setSpamFolder("Cuarentena");

        assertThat(mails(MailFolder.SPAM)).hasSize(1);

        properties.getImap().setSpamFolder("No existe");
        assertThat(reader.recent(Set.of(MailFolder.SPAM)).folders()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MOVE UIDPLUS", "UIDPLUS", ""})
    @DisplayName("mover pasa solo el correo pedido y no elimina lo que otro programa marcó para borrar")
    void movesOnlyWhatWasAsked(String capabilities) throws IOException {
        server.close();
        server = new FakeImapServer(capabilities);
        properties.getImap().setPort(server.port());
        server.folder("Junk", "\\Junk").deliver("Junk", 5, "graciela@frc.utn.edu.ar", "Rescatado", "Sí");
        server.deliver("Junk", 6, "otro@frc.utn.edu.ar", "Marcado por otro", "No").flags.add("\\Deleted");

        reader.move(List.of(new MailKey("Junk", 5)), MailFolder.INBOX);

        assertThat(server.subjects("INBOX")).containsExactly("Rescatado");
        assertThat(server.subjects("Junk")).contains("Marcado por otro");
        assertThat(mails(MailFolder.SPAM)).isEmpty();
        assertThat(mails(MailFolder.INBOX)).extracting(StoredMail::subject).containsExactly("Rescatado");
    }

    @Test
    @DisplayName("un correo que la casilla se manda a sí misma figura como recibido")
    void selfMailIsIncoming() {
        server.deliver("INBOX", 80, "casilla@frc.utn.edu.ar", "Nota", "Recordar");

        assertThat(mails(MailFolder.INBOX)).filteredOn(mail -> mail.subject().equals("Nota"))
                .extracting(StoredMail::outgoing).containsExactly(false);
    }

    @Test
    @DisplayName("archivar crea la carpeta si la casilla no la tiene; la Papelera no se inventa")
    void createsTheArchiveOnly() {
        assertThat(reader.recent(Set.of(MailFolder.ARCHIVE, MailFolder.TRASH)).folders())
                .containsExactly(MailFolder.ARCHIVE);
        assertThat(server.folders()).containsExactly("INBOX");

        reader.move(List.of(new MailKey("INBOX", 77)), MailFolder.ARCHIVE);

        assertThat(server.uids("INBOX")).isEmpty();
        assertThat(server.uids("Archive")).hasSize(1);
        assertThat(mails(MailFolder.ARCHIVE)).hasSize(1);
        assertThatThrownBy(() -> reader.move(List.of(new MailKey("Archive", 100)), MailFolder.TRASH))
                .isInstanceOf(MailboxUnavailableException.class);
        assertThat(server.uids("Archive")).hasSize(1);
    }

    @Test
    @DisplayName("destacar se guarda en la casilla y se lee de ahí")
    void starsInTheMailbox() {
        reader.markStarred(List.of(new MailKey("INBOX", 77)), true);
        assertThat(mails(MailFolder.INBOX)).extracting(StoredMail::starred).containsExactly(true);

        reader.markStarred(List.of(new MailKey("INBOX", 77)), false);
        assertThat(mails(MailFolder.INBOX)).extracting(StoredMail::starred).containsExactly(false);
    }

    @Test
    @DisplayName("busca en el texto de los correos de todas las carpetas, con todas las palabras")
    void searchesBodies() {
        server.folder("Junk", "\\Junk").deliver("Junk", 5, "x@example.com", "Aula", "El proyector no anda");
        server.deliver("INBOX", 78, "otro@frc.utn.edu.ar", "Aula", "Pido un proyector para la química");

        assertThat(reader.search(List.of("proyector")))
                .containsExactlyInAnyOrder(new MailKey("INBOX", 78), new MailKey("Junk", 5));
        assertThat(reader.search(List.of("proyector", "química"))).containsExactly(new MailKey("INBOX", 78));
        assertThat(reader.search(List.of("inexistente"))).isEmpty();
    }

    @Test
    @DisplayName("sabe qué correos traen adjuntos sin bajarlos")
    void knowsAttachments() {
        server.deliver("INBOX", 78, "otro@frc.utn.edu.ar", "casilla@frc.utn.edu.ar", "Lista", "Va la lista", "lista.pdf");

        assertThat(mails(MailFolder.INBOX)).extracting(StoredMail::attachments).containsExactly(false, true);
        assertThat(server.commands).noneMatch(command -> command.contains("BODY.PEEK"));
    }

    @Test
    @DisplayName("baja un adjunto de la casilla sin marcar el correo como leído")
    void downloadsAttachments() {
        server.deliver("INBOX", 78, "otro@frc.utn.edu.ar", "casilla@frc.utn.edu.ar", "Lista", "Va la lista", "lista.pdf");
        MailKey key = new MailKey("INBOX", 78);

        assertThat(reader.contents(List.of(key)).get(key).attachments()).extracting(MailAttachmentDto::name)
                .containsExactly("lista.pdf");
        MailFile file = reader.attachment(key, 0).orElseThrow();

        assertThat(file.name()).isEqualTo("lista.pdf");
        assertThat(file.contentType()).isEqualTo("application/pdf");
        assertThat(new String(file.content(), StandardCharsets.UTF_8)).isEqualTo("contenido");
        assertThat(reader.attachment(key, 1)).isEmpty();
        assertThat(server.commands).noneMatch(command -> command.contains("STORE"));
    }

    private List<StoredMail> mails(MailFolder folder) {
        return reader.recent(Set.of(folder)).mails();
    }
}
