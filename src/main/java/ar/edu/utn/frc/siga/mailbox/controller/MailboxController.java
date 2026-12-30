package ar.edu.utn.frc.siga.mailbox.controller;

import ar.edu.utn.frc.siga.common.util.DateRanges;
import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.request.MailThreadActionRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.request.ReplyRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;
import ar.edu.utn.frc.siga.mailbox.internal.MailboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.LocalDate;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/mailbox")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PERM_MAILBOX_USE')")
@Tag(name = "Casilla de correo", description = "Conversaciones con docentes de la casilla institucional")
public class MailboxController {

    private final MailboxService mailboxService;

    @GetMapping("/threads")
    @Operation(summary = "Listar conversaciones",
               description = "Conversaciones por asunto y correo, de la más nueva a la más vieja. INBOX trae las que tienen "
                       + "un correo recibido, SENT las que tienen uno enviado y SPAM lo que apartó el filtro del correo. "
                       + "STARRED, ARCHIVE y TRASH traen lo destacado, lo archivado y lo eliminado. "
                       + "folders dice qué carpetas existen en la casilla. itemId sale del número de pedido del asunto. "
                       + "reception avisa si la casilla no está configurada o no responde: en ese caso solo llegan los "
                       + "correos que envió SIGA. q busca en asunto, nombre, correo y texto. "
                       + "from y to filtran por el día de alguno de sus correos.")
    public ResponseEntity<MailboxDto> listMailThreads(
            @RequestParam(defaultValue = "INBOX") MailFolder folder,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "false") boolean awaitsReply,
            @RequestParam(defaultValue = "false") boolean withAttachments,
            @RequestParam(defaultValue = "false") boolean withRequest,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(50) int size) {
        log.debug("GET /v1/mailbox/threads: folder={}, page={}", folder, page);
        DateRanges.requireNotBefore(to, from);
        MailFilter filter = new MailFilter(unread, awaitsReply, withAttachments, withRequest, from, to);
        return ResponseEntity.ok(mailboxService.list(folder, q, filter, page, size));
    }

    @GetMapping("/threads/{id}")
    @Operation(summary = "Leer una conversación",
               description = "Correos del más viejo al más nuevo, en texto plano y con la cita aparte. No la marca como leída. "
                       + "spamThreadId apunta a los correos de la misma conversación que cayeron en Spam. "
                       + "delivery y authorEmail solo vienen en los correos que envió SIGA.")
    public ResponseEntity<MailThreadDto> readMailThread(@PathVariable String id) {
        log.debug("GET /v1/mailbox/threads/{}", id);
        return ResponseEntity.ok(mailboxService.thread(id));
    }

    @PostMapping("/threads/actions")
    @Operation(summary = "Aplicar un cambio a varias conversaciones",
               description = "READ y UNREAD marcan leído y no leído; STAR y UNSTAR, destacado. ARCHIVE, SPAM, TRASH y RESTORE "
                       + "mueven lo recibido; RESTORE lo devuelve a Recibidos. Nada se elimina definitivamente. "
                       + "Los cambios se ven también en el correo institucional. 404 si no queda ninguna de las pedidas.")
    public ResponseEntity<Void> applyToMailThreads(@Valid @RequestBody MailThreadActionRequestDto dto) {
        mailboxService.apply(dto.ids(), dto.action());
        log.info("Casilla de correo: {} sobre {} conversaciones", dto.action(), dto.ids().size());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/threads/{id}/replies")
    @Operation(summary = "Responder una conversación", description = "409 si el envío de correos está deshabilitado.")
    public ResponseEntity<MailThreadDto> replyMailThread(@PathVariable String id, @Valid @RequestBody ReplyRequestDto dto,
                                                         Principal principal) {
        MailThreadDto thread = mailboxService.reply(id, dto.body(), principal.getName());
        log.info("Respuesta encolada desde la casilla: thread={}", id);
        return ResponseEntity.status(HttpStatus.CREATED).body(thread);
    }

    @PostMapping("/messages")
    @Operation(summary = "Enviar un correo nuevo", description = "409 si el envío de correos está deshabilitado.")
    public ResponseEntity<MailThreadDto> sendMail(@Valid @RequestBody NewMailRequestDto dto, Principal principal) {
        MailThreadDto thread = mailboxService.send(dto, principal.getName());
        log.info("Correo nuevo encolado desde la casilla: thread={}", thread.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(thread);
    }
}
