package ar.edu.utn.frc.siga.unseenchanges.controller;

import ar.edu.utn.frc.siga.unseenchanges.dto.request.MarkSectionSeenRequestDto;
import ar.edu.utn.frc.siga.unseenchanges.dto.response.UnseenChangesDto;
import ar.edu.utn.frc.siga.unseenchanges.service.UnseenChangesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("${siga.api.base-path}/unseen-changes")
@RequiredArgsConstructor
@Tag(name = "Cambios sin ver", description = "Eventos que cambiaron desde la última visita a Asignaciones y a Eventos")
@PreAuthorize("isAuthenticated()")
public class UnseenChangesController {

    private final UnseenChangesService service;

    @GetMapping
    @Operation(summary = "Contar cambios sin ver",
               description = "Cada evento cuenta una vez, sin los cambios propios y hasta 100 (100 significa 100 o "
                       + "más). Un usuario con alcance por edificio cuenta los cambios de aula que salen de sus "
                       + "edificios o entran en ellos, y las modificaciones de eventos con aula ahí. Null si no puede "
                       + "ver la pantalla: allocations pide PERM_ALLOCATION_READ y events, PERM_CONFLICT_READ.")
    public ResponseEntity<UnseenChangesDto> count(Authentication authentication) {
        return ResponseEntity.ok(service.count(authentication.getName()));
    }

    @PostMapping("/seen")
    @Operation(summary = "Marcar una sección como vista",
               description = "Marca todo lo registrado hasta este momento, según el servidor. La marca nunca "
                       + "retrocede. 403 si el usuario no puede ver esa pantalla.")
    public ResponseEntity<Void> markSeen(Authentication authentication,
                                         @Valid @RequestBody MarkSectionSeenRequestDto request) {
        service.markSeen(authentication.getName(), request.section());
        return ResponseEntity.noContent().build();
    }
}
