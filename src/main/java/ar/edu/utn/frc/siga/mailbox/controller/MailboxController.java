package ar.edu.utn.frc.siga.mailbox.controller;

import ar.edu.utn.frc.siga.common.util.DateRanges;
import ar.edu.utn.frc.siga.mailbox.dto.MailFilter;
import ar.edu.utn.frc.siga.mailbox.dto.MailFolder;
import ar.edu.utn.frc.siga.mailbox.dto.request.MailThreadActionRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.request.NewMailRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailThreadDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailboxDto;
import ar.edu.utn.frc.siga.mailbox.internal.MailFile;
import ar.edu.utn.frc.siga.mailbox.internal.MailboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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

    @GetMapping("/threads/{id}/attachments")
    @Operation(summary = "Descargar un adjunto",
               description = "index es la posición en attachments del correo. 409 si supera los 25 MB.")
    public ResponseEntity<byte[]> downloadMailAttachment(@PathVariable String id, @RequestParam String messageId,
                                                         @RequestParam @Min(0) int index) {
        MailFile file = mailboxService.attachment(id, messageId, index);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.content());
    }

    @PostMapping(path = "/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Enviar, responder o reenviar un correo",
               description = "threadId responde dentro de esa conversación; forwarded agrega el correo original. body admite "
                       + "negrita, cursiva, listas y enlaces: el resto del HTML se descarta. Los adjuntos suman hasta 10 MB. "
                       + "draftId descarta ese borrador al enviar. 409 si el envío de correos está deshabilitado.")
    public ResponseEntity<MailThreadDto> sendMail(@Valid @RequestPart("mail") NewMailRequestDto dto,
                                                  @RequestPart(name = "files", required = false) List<MultipartFile> files,
                                                  Principal principal) throws IOException {
        List<MailFile> attached = new ArrayList<>();
        for (MultipartFile file : files == null ? List.<MultipartFile>of() : files) {
            attached.add(MailFile.uploaded(file.getOriginalFilename(), file.getContentType(), file.getBytes()));
        }
        MailThreadDto thread = mailboxService.send(dto, attached, principal.getName());
        log.info("Correo encolado desde la casilla: thread={}, adjuntos={}", thread.id(), attached.size());
        return ResponseEntity.status(HttpStatus.CREATED).body(thread);
    }
}
