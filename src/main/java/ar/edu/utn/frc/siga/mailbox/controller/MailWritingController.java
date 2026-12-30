package ar.edu.utn.frc.siga.mailbox.controller;

import ar.edu.utn.frc.siga.mailbox.dto.request.CannedReplyRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.request.MailDraftRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.CannedReplyDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailDraftDto;
import ar.edu.utn.frc.siga.mailbox.internal.CannedReplyService;
import ar.edu.utn.frc.siga.mailbox.internal.MailDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/mailbox")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PERM_MAILBOX_USE')")
@Tag(name = "Casilla de correo", description = "Conversaciones con docentes de la casilla institucional")
public class MailWritingController {

    private final MailDraftService drafts;
    private final CannedReplyService cannedReplies;

    @GetMapping("/drafts")
    @Operation(summary = "Listar mis borradores", description = "Cada persona ve solo los suyos.")
    public ResponseEntity<List<MailDraftDto>> listMailDrafts(Principal principal) {
        return ResponseEntity.ok(drafts.list(principal.getName()));
    }

    @PostMapping("/drafts")
    @Operation(summary = "Guardar un borrador", description = "Guarda el texto y las direcciones; los archivos no.")
    public ResponseEntity<MailDraftDto> createMailDraft(@Valid @RequestBody MailDraftRequestDto dto, Principal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(drafts.create(dto, principal.getName()));
    }

    @PutMapping("/drafts/{id}")
    @Operation(summary = "Actualizar un borrador", description = "404 si no existe o es de otra persona.")
    public ResponseEntity<MailDraftDto> updateMailDraft(@PathVariable Long id, @Valid @RequestBody MailDraftRequestDto dto,
                                                        Principal principal) {
        return ResponseEntity.ok(drafts.update(id, dto, principal.getName()));
    }

    @DeleteMapping("/drafts/{id}")
    @Operation(summary = "Descartar un borrador")
    public ResponseEntity<Void> deleteMailDraft(@PathVariable Long id, Principal principal) {
        drafts.delete(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/canned-replies")
    @Operation(summary = "Listar respuestas predefinidas", description = "Compartidas por quienes usan la casilla.")
    public ResponseEntity<List<CannedReplyDto>> listCannedReplies() {
        return ResponseEntity.ok(cannedReplies.list());
    }

    @PostMapping("/canned-replies")
    @Operation(summary = "Crear una respuesta predefinida", description = "409 si ya hay una con ese nombre.")
    public ResponseEntity<CannedReplyDto> createCannedReply(@Valid @RequestBody CannedReplyRequestDto dto,
                                                            Principal principal) {
        CannedReplyDto created = cannedReplies.create(dto, principal.getName());
        log.info("Respuesta predefinida creada: id={}", created.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/canned-replies/{id}")
    @Operation(summary = "Editar una respuesta predefinida", description = "409 si ya hay otra con ese nombre.")
    public ResponseEntity<CannedReplyDto> updateCannedReply(@PathVariable Long id,
                                                            @Valid @RequestBody CannedReplyRequestDto dto,
                                                            Principal principal) {
        log.info("Respuesta predefinida editada: id={}", id);
        return ResponseEntity.ok(cannedReplies.update(id, dto, principal.getName()));
    }

    @DeleteMapping("/canned-replies/{id}")
    @Operation(summary = "Quitar una respuesta predefinida")
    public ResponseEntity<Void> deleteCannedReply(@PathVariable Long id) {
        cannedReplies.delete(id);
        log.info("Respuesta predefinida quitada: id={}", id);
        return ResponseEntity.noContent().build();
    }
}
