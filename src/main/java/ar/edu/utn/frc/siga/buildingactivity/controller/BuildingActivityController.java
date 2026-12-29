package ar.edu.utn.frc.siga.buildingactivity.controller;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.buildingactivity.dto.BuildingActivityCriteria;
import ar.edu.utn.frc.siga.buildingactivity.dto.request.MarkSeenRequestDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.BuildingActivityDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.UnseenCountDto;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import ar.edu.utn.frc.siga.buildingactivity.service.BuildingActivityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;

@RestController
@RequestMapping("${siga.api.base-path}/building-activity")
@RequiredArgsConstructor
@Tag(name = "Movimientos por edificio", description = "Cambios de aula de Subsecretaría agrupados por edificio")
@PreAuthorize("hasAuthority('PERM_BUILDING_ACTIVITY_READ')")
public class BuildingActivityController {

    private final BuildingActivityService service;

    @GetMapping
    @Operation(summary = "Listar movimientos",
               description = "Un renglón por materia, día, horario y aulas de cada operación, dentro de los edificios del "
                       + "usuario. UPCOMING tiene alguna clase por terminar y ordena por la próxima; PAST y TAKEN_OVER, "
                       + "de lo más nuevo a lo más viejo. 'sort' acepta date, time, subject, commission, from, to y author "
                       + "(otro campo da 400). Si una clase se vuelve a mover, queda solo en el "
                       + "último renglón. from/to filtran por fecha del movimiento; 'q' busca en clase, número de aula, "
                       + "docente y autor.")
    public ResponseEntity<Page<BuildingActivityDto>> find(
            Authentication authentication,
            @RequestParam BuildingActivityTab tab,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) Long buildingId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) AllocationSource source,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) Boolean seen,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(service.find(authentication.getName(),
                new BuildingActivityCriteria(tab, q, buildingId, from, to, source, actor, seen), pageable));
    }

    @GetMapping("/unseen-count")
    @Operation(summary = "Contar movimientos no vistos",
               description = "Renglones sin ver de cada pestaña y su suma. Lo hecho por el propio usuario cuenta como visto.")
    public ResponseEntity<UnseenCountDto> unseenCount(Authentication authentication) {
        return ResponseEntity.ok(service.countUnseen(authentication.getName()));
    }

    @PostMapping("/seen")
    @Operation(summary = "Marcar movimientos como vistos",
               description = "Marca los renglones de 'ids' (hasta 200) o todos los de la pestaña 'tab', nunca ambos (400). "
                       + "Ignora los que no existen o están fuera del alcance.")
    public ResponseEntity<Void> markSeen(Authentication authentication, @Valid @RequestBody MarkSeenRequestDto request) {
        service.markSeen(authentication.getName(), request);
        return ResponseEntity.noContent().build();
    }
}
