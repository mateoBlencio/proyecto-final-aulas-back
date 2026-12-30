package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.mailbox.dto.request.ForwardedMailDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailAttachmentDto;
import ar.edu.utn.frc.siga.mailbox.exception.MailAttachmentsTooLargeException;
import ar.edu.utn.frc.siga.notification.api.NotificationAttachment;
import ar.edu.utn.frc.siga.notification.api.SentMailContent;
import org.assertj.core.api.InstanceOfAssertFactories;
import java.util.Optional;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.MailThreadAction;
import ar.edu.utn.frc.siga.mailbox.dto.MailReception;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailMessageDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadSummaryDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;
import ar.edu.utn.frc.siga.mailbox.exception.MailNotAnswerableException;
import ar.edu.utn.frc.siga.mailbox.exception.MailNotSentException;
import ar.edu.utn.frc.siga.mailbox.exception.MailboxUnavailableException;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationResult;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import ar.edu.utn.frc.siga.notification.api.SentMail;
import ar.edu.utn.frc.siga.notification.api.SentMailQuery;
import ar.edu.utn.frc.siga.notification.api.SentMailStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("SOL-RN-13: casilla de correo de Solicitudes")
class MailboxServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-09-10T12:00:00Z");
    private static final String SUBJECT = "Propuesta de aula — Química — pedido #214";

    private final FakeInbox inbox = new FakeInbox();
    private final SentMailQuery sentMails = mock(SentMailQuery.class);
    private final NotificationSender sender = mock(NotificationSender.class);
    private final MailDraftService drafts = mock(MailDraftService.class);
    private MailboxServiceImpl service;

    @BeforeEach
    void setUp() {
        MailboxProperties properties = new MailboxProperties();
        properties.setAddress("casilla@frc.utn.edu.ar");
        service = new MailboxServiceImpl(inbox, sentMails, sender, drafts, properties, Clock.fixed(NOW, ZoneOffset.UTC));
        when(sentMails.findSince(any(), any())).thenReturn(List.of(
                sent(1, SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T10:00:00Z")));
        when(sentMails.contents(any())).thenReturn(Map.of(1L,
                new SentMailContent("Le proponemos el aula 201.", null, null, List.of(), List.of())));
        when(sender.send(any())).thenReturn(new NotificationResult(1, 0));
    }

    @Test
    @DisplayName("junta la propuesta enviada y la respuesta del docente en una conversación, con su pedido")
    void joinsProposalAndReply() {
        inbox.receive(1, "Re: " + SUBJECT, "Graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "No me alcanza.");

        MailThreadSummaryDto thread = only(list(MailFolder.INBOX));

        assertThat(thread.itemId()).isEqualTo(214L);
        assertThat(thread.messageCount()).isEqualTo(2);
        assertThat(thread.unread()).isTrue();
        assertThat(thread.awaitsReply()).isTrue();
        assertThat(thread.preview()).isEqualTo("No me alcanza.");
        assertThat(service.thread(thread.id()).messages()).extracting(MailMessageDto::body)
                .containsExactly("Le proponemos el aula 201.", "No me alcanza.");
    }

    @Test
    @DisplayName("un correo sin número de pedido en el asunto no se vincula a ninguno")
    void doesNotGuessTheRequest() {
        inbox.receive(1, "Consulta por el pedido 214", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Hola");

        assertThat(only(list(MailFolder.INBOX)).itemId()).isNull();
    }

    @Test
    @DisplayName("Recibidos trae solo conversaciones con un correo entrante; Enviados, las que tienen uno saliente")
    void foldersSplitByDirection() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Hola");

        assertThat(list(MailFolder.INBOX).threads()).extracting(MailThreadSummaryDto::subject).containsExactly("Consulta");
        assertThat(list(MailFolder.SENT).threads()).extracting(MailThreadSummaryDto::subject).containsExactly(SUBJECT);
    }

    @Test
    @DisplayName("busca en asunto, nombre y correo, sin distinguir tildes ni mayúsculas")
    void searches() {
        inbox.receive(1, "Consulta por una charla", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Hola");
        inbox.receive(2, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T15:00:00Z", true, "Hola");

        assertThat(service.list(MailFolder.INBOX, "QUIMICA", MailFilter.NONE, 0, 25).threads()).hasSize(1);
        assertThat(service.list(MailFolder.INBOX, "otro@", MailFilter.NONE, 0, 25).threads()).hasSize(1);
        assertThat(service.list(MailFolder.INBOX, "nada", MailFilter.NONE, 0, 25).threads()).isEmpty();
    }

    @Test
    @DisplayName("ordena por el último correo y pagina")
    void sortsAndPaginates() {
        inbox.receive(1, "Vieja", "a@frc.utn.edu.ar", "2026-09-01T14:00:00Z", true, "1");
        inbox.receive(2, "Nueva", "b@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "2");

        MailboxDto first = service.list(MailFolder.INBOX, null, MailFilter.NONE, 0, 1);

        assertThat(first.threads()).extracting(MailThreadSummaryDto::subject).containsExactly("Nueva");
        assertThat(first.totalThreads()).isEqualTo(2);
        assertThat(service.list(MailFolder.INBOX, null, MailFilter.NONE, 1, 1).threads())
                .extracting(MailThreadSummaryDto::subject).containsExactly("Vieja");
    }

    @Test
    @DisplayName("sin recepción configurada muestra lo enviado y lo avisa")
    void worksWithoutReception() {
        inbox.configured = false;

        assertThat(list(MailFolder.INBOX).reception()).isEqualTo(MailReception.NOT_CONFIGURED);
        assertThat(list(MailFolder.SENT).threads()).hasSize(1);
    }

    @Test
    @DisplayName("si la casilla no responde, lo enviado sigue a la vista y no se reintenta en cada pedido")
    void survivesAnOutage() {
        inbox.failing = true;

        assertThat(list(MailFolder.SENT).reception()).isEqualTo(MailReception.UNAVAILABLE);
        assertThat(list(MailFolder.SENT).threads()).hasSize(1);
        assertThat(inbox.reads).isEqualTo(1);
    }

    @Test
    @DisplayName("marcar como leída avisa a la casilla y se ve en el listado siguiente")
    void marksSeen() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "Hola");
        String id = only(list(MailFolder.INBOX)).id();

        service.apply(List.of(id), MailThreadAction.READ);

        assertThat(only(list(MailFolder.INBOX)).unread()).isFalse();
        assertThat(list(MailFolder.INBOX).unreadThreads()).isZero();
    }

    @Test
    @DisplayName("responder encola el correo al docente, en el mismo hilo y con el autor")
    void replies() {
        inbox.receive(1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "No me alcanza.");
        String id = only(list(MailFolder.INBOX)).id();

        service.send(mail(id, null, "graciela@frc.utn.edu.ar", "Re: " + SUBJECT, "<p>Le buscamos <strong>otra</strong>.</p>"),
                List.of(), "admin@frc.utn.edu.ar");

        ArgumentCaptor<NotificationRequest> request = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(sender).send(request.capture());
        assertThat(request.getValue().template()).isEqualTo(NotificationTemplate.MAILBOX_MESSAGE);
        assertThat(request.getValue().recipients().getFirst().email()).isEqualTo("graciela@frc.utn.edu.ar");
        assertThat(request.getValue().model()).containsEntry("asunto", "Re: " + SUBJECT)
                .containsEntry("contenido", "<p style=\"margin:0 0 12px 0;\">Le buscamos <strong>otra</strong>.</p>");
        assertThat(request.getValue().inReplyTo()).isEqualTo("<m1@x>");
        assertThat(request.getValue().requestedBy()).isEqualTo("admin@frc.utn.edu.ar");
    }

    @Test
    @DisplayName("con los envíos apagados avisa que el correo no salió")
    void tellsWhenNothingWasQueued() {
        when(sender.send(any())).thenReturn(new NotificationResult(0, 1));

        assertThatThrownBy(() -> service.send(
                mail(null, null, "docente@frc.utn.edu.ar", "Aviso", "Texto"), List.of(), "admin@frc.utn.edu.ar"))
                .isInstanceOf(MailNotSentException.class);
    }

    @Test
    @DisplayName("una conversación que no existe responde 404 y no envía nada")
    void unknownThread() {
        assertThatThrownBy(() -> service.send(
                mail("nada", null, "x@example.com", "Hola", "Hola"), List.of(), "admin@frc.utn.edu.ar"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(sender, never()).send(any());
    }

    @Test
    @DisplayName("el detalle informa si el envío quedó pendiente o falló, y quién lo escribió")
    void showsDelivery() {
        when(sentMails.findSince(any(), any())).thenReturn(List.of(new SentMail(1L, NotificationTemplate.MAILBOX_MESSAGE,
                "Docente", "docente@frc.utn.edu.ar", "Aviso", NOW, SentMailStatus.FAILED, "admin@frc.utn.edu.ar", false)));

        MailThreadDto thread = service.thread(only(list(MailFolder.SENT)).id());

        assertThat(thread.messages().getFirst().delivery()).isEqualTo(SentMailStatus.FAILED);
        assertThat(thread.messages().getFirst().authorEmail()).isEqualTo("admin@frc.utn.edu.ar");
    }

    @Test
    @DisplayName("una respuesta en Spam no figura en Recibidos: se ve en Spam y la conversación la avisa")
    void announcesARepliedMailInSpam() {
        inbox.receive(MailFolder.SPAM, 1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "Acepto.");

        assertThat(list(MailFolder.INBOX).threads()).isEmpty();
        assertThat(list(MailFolder.INBOX).unreadThreads()).isZero();
        assertThat(list(MailFolder.INBOX).unreadSpam()).isEqualTo(1);
        MailThreadSummaryDto spam = only(list(MailFolder.SPAM));
        MailThreadSummaryDto conversation = only(list(MailFolder.SENT));
        assertThat(spam.id()).isNotEqualTo(conversation.id());
        assertThat(service.thread(conversation.id()).spamThreadId()).isEqualTo(spam.id());
        assertThat(service.thread(conversation.id()).messages()).hasSize(1);
        assertThat(service.thread(spam.id()).folder()).isEqualTo(MailFolder.SPAM);
        assertThat(service.thread(spam.id()).spamThreadId()).isNull();
    }

    @Test
    @DisplayName("No es spam pasa el correo a Recibidos y se suma a su conversación")
    void rescuesFromSpam() {
        inbox.receive(MailFolder.SPAM, 1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "Acepto.");

        service.apply(List.of(only(list(MailFolder.SPAM)).id()), MailThreadAction.RESTORE);

        assertThat(list(MailFolder.SPAM).threads()).isEmpty();
        assertThat(only(list(MailFolder.INBOX)).messageCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("marcar como spam mueve lo recibido; lo que envió SIGA queda en Enviados")
    void movesToSpam() {
        inbox.receive(1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Gane dinero");

        service.apply(List.of(only(list(MailFolder.INBOX)).id()), MailThreadAction.SPAM);

        assertThat(list(MailFolder.INBOX).threads()).isEmpty();
        assertThat(only(list(MailFolder.SPAM)).messageCount()).isEqualTo(1);
        assertThat(only(list(MailFolder.SENT)).messageCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("desde Spam no se responde")
    void doesNotReplyFromSpam() {
        inbox.receive(MailFolder.SPAM, 1, "Premio", "x@example.com", "2026-09-09T14:00:00Z", false, "Clic");
        String id = only(list(MailFolder.SPAM)).id();

        assertThatThrownBy(() -> service.send(
                mail(id, null, "x@example.com", "Hola", "Hola"), List.of(), "admin@frc.utn.edu.ar")).isInstanceOf(MailNotAnswerableException.class);
        verify(sender, never()).send(any());
    }

    @Test
    @DisplayName("si alguna conversación ya no está, aplica el cambio a las demás; si no queda ninguna, 404")
    void appliesToWhatRemains() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "Hola");

        service.apply(List.of("nada", only(list(MailFolder.INBOX)).id()), MailThreadAction.READ);

        assertThat(only(list(MailFolder.INBOX)).unread()).isFalse();
        assertThatThrownBy(() -> service.apply(List.of("nada"), MailThreadAction.READ))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("archivar saca la conversación de Recibidos y una respuesta nueva la trae de vuelta entera")
    void archives() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-08T14:00:00Z", true, "Hola");
        String id = only(list(MailFolder.INBOX)).id();

        service.apply(List.of(id), MailThreadAction.ARCHIVE);

        assertThat(list(MailFolder.INBOX).threads()).isEmpty();
        assertThat(only(list(MailFolder.ARCHIVE)).id()).isEqualTo(id);
        assertThat(service.thread(id).folder()).isEqualTo(MailFolder.ARCHIVE);

        inbox.receive(2, "Re: Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", false, "¿Novedades?");
        service.apply(List.of("nada", id), MailThreadAction.READ);

        assertThat(list(MailFolder.ARCHIVE).threads()).isEmpty();
        assertThat(only(list(MailFolder.INBOX)).messageCount()).isEqualTo(2);

        service.apply(List.of(id), MailThreadAction.ARCHIVE);

        assertThat(only(list(MailFolder.ARCHIVE)).messageCount()).isEqualTo(2);
        assertThat(inbox.moved).hasSize(2);
    }

    @Test
    @DisplayName("eliminar pasa lo recibido a la Papelera y se puede restaurar; lo que envió SIGA queda en Enviados")
    void trashesAndRestores() {
        inbox.receive(1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Hola");

        service.apply(List.of(only(list(MailFolder.INBOX)).id()), MailThreadAction.TRASH);

        assertThat(list(MailFolder.INBOX).threads()).isEmpty();
        assertThat(only(list(MailFolder.SENT)).messageCount()).isEqualTo(1);
        String trashed = only(list(MailFolder.TRASH)).id();
        assertThatThrownBy(() -> service.send(
                mail(trashed, null, "x@example.com", "Hola", "Hola"), List.of(), "admin@frc.utn.edu.ar"))
                .isInstanceOf(MailNotAnswerableException.class);

        service.apply(List.of(trashed), MailThreadAction.RESTORE);

        assertThat(list(MailFolder.TRASH).threads()).isEmpty();
        assertThat(only(list(MailFolder.INBOX)).messageCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("destacar marca el último recibido y quitar la marca limpia toda la conversación")
    void stars() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-08T14:00:00Z", true, "Hola");
        inbox.receive(2, "Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Hola");
        String id = only(list(MailFolder.INBOX)).id();

        service.apply(List.of(id), MailThreadAction.STAR);

        assertThat(only(list(MailFolder.STARRED)).starred()).isTrue();
        assertThat(inbox.mails).filteredOn(StoredMail::starred).hasSize(1);

        service.apply(List.of(id), MailThreadAction.UNSTAR);

        assertThat(list(MailFolder.STARRED).threads()).isEmpty();
        assertThat(only(list(MailFolder.INBOX)).starred()).isFalse();
    }

    @Test
    @DisplayName("busca también en el texto de lo recibido y de lo que envió SIGA")
    void searchesTexts() {
        inbox.receive(1, "Consulta", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Necesito el proyector grande");

        assertThat(service.list(MailFolder.INBOX, "Proyector grande", MailFilter.NONE, 0, 25).threads()).hasSize(1);
        assertThat(service.list(MailFolder.INBOX, "proyector chico", MailFilter.NONE, 0, 25).threads()).isEmpty();
        assertThat(service.list(MailFolder.SENT, "proponemos 201", MailFilter.NONE, 0, 25).threads()).hasSize(1);
    }

    @Test
    @DisplayName("filtra por no leídas, sin responder, con adjuntos, con pedido y fechas, y cuenta lo filtrado")
    void filters() {
        inbox.receive(1, "Re: " + SUBJECT, "graciela@frc.utn.edu.ar", "2026-09-05T14:00:00Z", true, "Hola");
        inbox.receive(2, "Planilla", "otro@frc.utn.edu.ar", "2026-09-10T02:30:00Z", false, "Va el adjunto");

        assertThat(subjects(new MailFilter(true, false, false, false, null, null))).containsExactly("Planilla");
        assertThat(subjects(new MailFilter(false, true, false, false, null, null))).containsExactly("Planilla");
        assertThat(subjects(new MailFilter(false, false, true, false, null, null))).containsExactly("Planilla");
        assertThat(subjects(new MailFilter(false, false, false, true, null, null))).containsExactly(SUBJECT);
        LocalDate ninth = LocalDate.of(2026, 9, 9);
        assertThat(subjects(new MailFilter(false, false, false, false, ninth, ninth)))
                .as("las 02:30 UTC del 10 son las 23:30 del 9 en Córdoba").containsExactly("Planilla", SUBJECT);
        assertThat(subjects(new MailFilter(false, false, false, false, ninth.plusDays(1), null))).isEmpty();
        assertThat(service.list(MailFolder.INBOX, null, new MailFilter(true, false, false, false, null, null), 0, 25)
                .totalThreads()).isEqualTo(1);
    }

    @Test
    @DisplayName("envía copias y archivos, y descarta el borrador recién cuando el correo quedó en cola")
    void sendsCopiesAndFiles() {
        NewMailRequestDto mail = new NewMailRequestDto(null, null, 7L, "docente@frc.utn.edu.ar",
                List.of("cc@frc.utn.edu.ar"), List.of("cco@frc.utn.edu.ar"), "Propuesta de aula — Química — pedido #214", "Hola");
        when(sentMails.findSince(any(), any())).thenReturn(List.of(
                sent(1, SUBJECT, "docente@frc.utn.edu.ar", "2026-09-09T10:00:00Z")));

        service.send(mail, List.of(new MailFile("aulas.pdf", "application/pdf", new byte[]{1})), "admin@frc.utn.edu.ar");

        NotificationRequest request = sentRequest();
        assertThat(request.cc()).containsExactly("cc@frc.utn.edu.ar");
        assertThat(request.bcc()).containsExactly("cco@frc.utn.edu.ar");
        assertThat(request.attachments()).extracting(NotificationAttachment::name).containsExactly("aulas.pdf");
        verify(drafts).delete(7L, "admin@frc.utn.edu.ar");

        when(sender.send(any())).thenReturn(new NotificationResult(0, 1));
        assertThatThrownBy(() -> service.send(mail, List.of(), "admin@frc.utn.edu.ar"))
                .isInstanceOf(MailNotSentException.class);
        verify(drafts, times(1)).delete(any(), any());
    }

    @Test
    @DisplayName("reenviar agrega el correo original y, si se pide, sus adjuntos")
    void forwards() {
        inbox.receive(1, "Planilla", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Va el adjunto");
        MailThreadDto thread = service.thread(only(list(MailFolder.INBOX)).id());
        ForwardedMailDto original = new ForwardedMailDto(thread.id(), thread.messages().getFirst().id(), true);
        when(sentMails.findSince(any(), any())).thenReturn(List.of(
                sent(1, "Rv: Planilla", "docente@frc.utn.edu.ar", "2026-09-09T10:00:00Z")));

        service.send(mail(null, original, "docente@frc.utn.edu.ar", "Rv: Planilla", "Te lo paso"), List.of(),
                "admin@frc.utn.edu.ar");

        NotificationRequest request = sentRequest();
        assertThat(request.attachments()).extracting(NotificationAttachment::name).containsExactly("lista.pdf");
        assertThat(request.inReplyTo()).isNull();
        assertThat((List<?>) request.model().get("citado")).asInstanceOf(InstanceOfAssertFactories.list(String.class))
                .contains("De: Docente <otro@frc.utn.edu.ar>", "Fecha: 9 de septiembre de 2026, 11:00", "Va el adjunto");
    }

    @Test
    @DisplayName("más de 10 MB en total no se envía")
    void rejectsTooMuch() {
        MailFile half = new MailFile("a.zip", "application/zip", new byte[6 * 1024 * 1024]);

        assertThatThrownBy(() -> service.send(mail(null, null, "docente@frc.utn.edu.ar", "Aviso", "Texto"),
                List.of(half, half), "admin@frc.utn.edu.ar")).isInstanceOf(MailAttachmentsTooLargeException.class);
        verify(sender, never()).send(any());
    }

    @Test
    @DisplayName("un adjunto solo se baja desde un correo de esa conversación")
    void downloadsOwnAttachments() {
        inbox.receive(1, "Planilla", "otro@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Va el adjunto");
        inbox.receive(2, "Privado", "x@frc.utn.edu.ar", "2026-09-09T14:00:00Z", true, "Otro adjunto");
        MailThreadSummaryDto thread = list(MailFolder.INBOX).threads().stream()
                .filter(t -> t.subject().equals("Planilla")).findFirst().orElseThrow();

        assertThat(thread.withAttachments()).isTrue();
        assertThat(service.attachment(thread.id(), "INBOX-1", 0).name()).isEqualTo("lista.pdf");
        assertThatThrownBy(() -> service.attachment(thread.id(), "INBOX-2", 0))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.attachment(thread.id(), "INBOX-1", 1))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private NotificationRequest sentRequest() {
        ArgumentCaptor<NotificationRequest> request = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(sender).send(request.capture());
        return request.getValue();
    }

    private static NewMailRequestDto mail(String threadId, ForwardedMailDto forwarded, String to, String subject,
                                          String body) {
        return new NewMailRequestDto(threadId, forwarded, null, to, null, null, subject, body);
    }

    private List<String> subjects(MailFilter filter) {
        return service.list(MailFolder.INBOX, null, filter, 0, 25).threads().stream()
                .map(MailThreadSummaryDto::subject).toList();
    }

    private MailboxDto list(MailFolder folder) {
        return service.list(folder, null, MailFilter.NONE, 0, 25);
    }

    private static MailThreadSummaryDto only(MailboxDto mailbox) {
        assertThat(mailbox.threads()).hasSize(1);
        return mailbox.threads().getFirst();
    }

    private static SentMail sent(long id, String subject, String email, String at) {
        return new SentMail(id, NotificationTemplate.ROOM_REQUEST_RESOLVED, "Graciela Montoya", email, subject,
                Instant.parse(at), SentMailStatus.SENT, null, false);
    }

    private static final class FakeInbox implements InboxReader {
        private final List<StoredMail> mails = new ArrayList<>();
        private final Map<MailKey, MailContent> contents = new HashMap<>();
        private boolean configured = true;
        private boolean failing;
        private int reads;
        private final List<MailKey> moved = new ArrayList<>();

        void receive(long uid, String subject, String email, String at, boolean seen, String text) {
            receive(MailFolder.INBOX, uid, subject, email, at, seen, text);
        }

        void receive(MailFolder place, long uid, String subject, String email, String at, boolean seen, String text) {
            MailKey key = new MailKey(place.name(), uid);
            mails.add(new StoredMail(place, key, "<m" + uid + "@x>", false, "Docente", email, subject, Instant.parse(at), seen, false, text.contains("adjunto"), List.of()));
            contents.put(key, new MailContent(text, text.contains("adjunto")
                    ? List.of(new MailAttachmentDto("lista.pdf", 2)) : List.of()));
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }

        @Override
        public InboxContent recent(Set<MailFolder> wanted) {
            reads++;
            if (failing) {
                throw new MailboxUnavailableException(null);
            }
            return new InboxContent(wanted, mails.stream().filter(mail -> wanted.contains(mail.place())).toList());
        }

        @Override
        public Map<MailKey, MailContent> contents(Collection<MailKey> keys) {
            Map<MailKey, MailContent> found = new HashMap<>(contents);
            found.keySet().retainAll(keys);
            return found;
        }

        @Override
        public void markSeen(Collection<MailKey> keys, boolean seen) {
            mails.replaceAll(m -> keys.contains(m.key())
                    ? new StoredMail(m.place(), m.key(), m.messageId(), m.outgoing(), m.name(), m.email(), m.subject(), m.sentAt(), seen, m.starred(), m.attachments(), m.cc())
                    : m);
        }

        @Override
        public void move(Collection<MailKey> keys, MailFolder target) {
            moved.addAll(keys);
            mails.replaceAll(m -> keys.contains(m.key())
                    ? new StoredMail(target, new MailKey(target.name(), m.key().uid() + 1000), m.messageId(), m.outgoing(),
                            m.name(), m.email(), m.subject(), m.sentAt(), m.seen(), m.starred(), m.attachments(), m.cc())
                    : m);
        }

        @Override
        public Optional<MailFile> attachment(MailKey key, int index) {
            return index < contents.get(key).attachments().size()
                    ? Optional.of(new MailFile("lista.pdf", "application/pdf", new byte[]{1, 2})) : Optional.empty();
        }

        @Override
        public Set<MailKey> search(List<String> words) {
            return mails.stream().map(StoredMail::key).filter(key -> words.stream()
                    .map(word -> word.toLowerCase(Locale.ROOT)).allMatch(contents.get(key).text().toLowerCase(Locale.ROOT)::contains)).collect(Collectors.toSet());
        }

        @Override
        public void markStarred(Collection<MailKey> keys, boolean starred) {
            mails.replaceAll(m -> keys.contains(m.key()) ? new StoredMail(m.place(), m.key(), m.messageId(),
                    m.outgoing(), m.name(), m.email(), m.subject(), m.sentAt(), m.seen(), starred, m.attachments(), m.cc()) : m);
        }
    }
}
