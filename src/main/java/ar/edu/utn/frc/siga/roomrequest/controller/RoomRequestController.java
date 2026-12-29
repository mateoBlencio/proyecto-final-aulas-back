package ar.edu.utn.frc.siga.roomrequest.controller;

import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestTrayCriteria;
import ar.edu.utn.frc.siga.roomrequest.dto.request.MarkItemsSeenRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto;
import ar.edu.utn.frc.siga.roomrequest.model.ClosureReason;
import ar.edu.utn.frc.siga.roomrequest.model.ItemOccurrence;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestTab;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestItemFilter;
import ar.edu.utn.frc.siga.roomrequest.dto.request.AssignRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CancelRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.ConfirmRoomRequestSuggestionDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.CreateRoomRequestDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.DeriveRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.ReopenRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.ReturnRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.TakeOverRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.request.SuggestRoomRequestItemDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.AllowedClassroomDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.CandidateBuildingDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemDetailDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemRowDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestItemStatusCountDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestResponseDto;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestSuggestionResponseDto;
import ar.edu.utn.frc.siga.roomrequest.model.AcademicScope;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestType;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestResolutionService;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestService;
import ar.edu.utn.frc.siga.roomrequest.service.RoomRequestSuggestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.util.List;
import java.util.Set;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/room-requests")
@RequiredArgsConstructor
@Tag(name = "Solicitudes de aula",
     description = "Alta pública de solicitudes de aula por docentes y bandeja de pedidos "
             + "para subsecretaría")
public class RoomRequestController {

    private final RoomRequestService roomRequestService;
    private final RoomRequestResolutionService roomRequestResolutionService;
    private final RoomRequestSuggestionService roomRequestSuggestionService;

    @PostMapping
    @Operation(summary = "Crear una solicitud de aula",
               description = "Registra una solicitud con sus pedidos y queda en estado NEW "
                       + "para que subsecretaría la analice. Endpoint público")
    public ResponseEntity<RoomRequestResponseDto> create(@Valid @RequestBody CreateRoomRequestDto dto) {
        log.debug("POST /v1/room-requests: teacherName={}, type={}, items={}",
                dto.requester().teacherName(), dto.type(), dto.items().size());
        RoomRequestResponseDto response = roomRequestService.create(dto);
        log.info("Solicitud de aula creada vía controller: id={}", response.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/items")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Listar pedidos de aula",
               description = "Listado paginado de pedidos. Filtra por tipo, "
                       + "estado, ámbito y materia; trae también los pedidos con fecha pasada "
                       + "salvo que se pida includePast=false. 'tab' trae una pestaña de la bandeja y no se combina con "
                       + "'statuses' (400): TO_RESOLVE son los NEW e IN_EVALUATION (para el auxiliar, los derivados a sus "
                       + "edificios y los IN_EVALUATION), DERIVED y NOTIFIED los de ese estado, RESOLVED los resueltos que "
                       + "todavía no ocurrieron y CLOSED los cancelados, los vencidos y los resueltos que ya ocurrieron. "
                       + "'q' busca cada palabra en docente, materia y comisión. Ordena por id, date, startTime, createdAt, derivedAt, decidedAt, "
                       + "referenceDate y closedOn.")
    public ResponseEntity<Page<RoomRequestItemRowDto>> findItems(
            @PageableDefault(size = 20, sort = {"date", "startTime"}, direction = Sort.Direction.ASC)  Pageable pageable,
            @RequestParam(required = false) Set<RoomRequestType> types,
            @RequestParam(required = false) Set<RoomRequestStatus> statuses,
            @RequestParam(required = false) AcademicScope scope,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false, defaultValue = "true") boolean includePast,
            @RequestParam(required = false) Boolean requiresSpecialAssignment,
            @RequestParam(required = false) Long derivedBuildingId,
            @RequestParam(required = false) Boolean partiallyResolved,
            @RequestParam(required = false) Boolean wasReturned,
            @RequestParam(required = false) RoomRequestTab tab,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) ItemOccurrence occurrence,
            @RequestParam(required = false) ClosureReason closureReason,
            @RequestParam(required = false) Boolean seen,
            Principal principal) {

        log.debug("GET /v1/room-requests/items: types={}, statuses={}, scope={}, subjectId={}, page={}",
                types, statuses, scope, subjectId, pageable.getPageNumber());
        RoomRequestItemFilter filter =
                RoomRequestItemFilter.of(types, statuses, scope, subjectId, dateFrom, dateTo, includePast,
                        requiresSpecialAssignment, derivedBuildingId, partiallyResolved, wasReturned)
                        .with(new RoomRequestTrayCriteria(tab, q, occurrence, closureReason, seen));
        Page<RoomRequestItemRowDto> page = roomRequestService.findItems(filter, pageable, principal.getName());
        log.info("Pedidos de aula listados vía controller: total={}", page.getTotalElements());
        return ResponseEntity.ok(page);
    }

    @GetMapping("/items/status-counts")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Contar pedidos de aula por estado",
               description = "Total de pedidos en cada estado; incluye los de fecha pasada "
                       + "salvo que se pida includePast=false.")
    public ResponseEntity<List<RoomRequestItemStatusCountDto>> countItemsByStatus(
            @RequestParam(required = false, defaultValue = "true") boolean includePast,
            @RequestParam(required = false) Boolean requiresSpecialAssignment,
            @RequestParam(required = false) Boolean partiallyResolved,
            Principal principal) {

        log.debug("GET /v1/room-requests/items/status-counts: includePast={}, requiresSpecialAssignment={}, "
                        + "partiallyResolved={}", includePast, requiresSpecialAssignment, partiallyResolved);
        List<RoomRequestItemStatusCountDto> counts = roomRequestService.countItemsByStatus(includePast,
                requiresSpecialAssignment, partiallyResolved, principal.getName());
        log.info("Pedidos de aula contados por estado vía controller: {}", counts);
        return ResponseEntity.ok(counts);
    }

    @GetMapping("/items/summary")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Resumir la bandeja de pedidos",
               description = "Total y sin ver de cada pestaña, y los grupos de la pestaña pedida: por vencimiento "
                       + "(WITHIN_ALERT_DAYS, NEXT_TWO_WEEKS, LATER) o, en CLOSED, por mes. Acepta los filtros del "
                       + "listado. Cada pedido está en una sola pestaña. Al auxiliar no le llega DERIVED.")
    public ResponseEntity<RoomRequestTraySummaryDto> summarizeItems(
            @RequestParam RoomRequestTab tab,
            @RequestParam(required = false) Set<RoomRequestType> types,
            @RequestParam(required = false) AcademicScope scope,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false, defaultValue = "true") boolean includePast,
            @RequestParam(required = false) Boolean requiresSpecialAssignment,
            @RequestParam(required = false) Long derivedBuildingId,
            @RequestParam(required = false) Boolean partiallyResolved,
            @RequestParam(required = false) Boolean wasReturned,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) ItemOccurrence occurrence,
            @RequestParam(required = false) ClosureReason closureReason,
            @RequestParam(required = false) Boolean seen,
            Principal principal) {
        log.debug("GET /v1/room-requests/items/summary: tab={}, types={}, q={}", tab, types, q);
        RoomRequestItemFilter filter = RoomRequestItemFilter.of(types, null, scope, subjectId, dateFrom, dateTo,
                        includePast, requiresSpecialAssignment, derivedBuildingId, partiallyResolved, wasReturned)
                .with(new RoomRequestTrayCriteria(tab, q, occurrence, closureReason, seen));
        return ResponseEntity.ok(roomRequestService.summarize(filter, principal.getName()));
    }

    @PostMapping("/items/seen")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Marcar pedidos como vistos",
               description = "Marca para el usuario los pedidos de 'ids' (hasta 200) o todos los de la pestaña 'tab', "
                       + "nunca ambos (400). Ignora los que no existen o no puede ver. Un pedido está sin ver desde que "
                       + "llega: su alta o, para el auxiliar, su derivación.")
    public ResponseEntity<Void> markItemsSeen(@Valid @RequestBody MarkItemsSeenRequestDto dto, Principal principal) {
        log.debug("POST /v1/room-requests/items/seen: ids={}, tab={}", dto.ids() == null ? 0 : dto.ids().size(), dto.tab());
        roomRequestService.markSeen(dto, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/items/{id}")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Buscar un pedido por id",
               description = "Detalle completo de un pedido, con la cabecera de su solicitud "
                       + "(incluido el contacto del docente). 404 si no existe.")
    public ResponseEntity<RoomRequestItemDetailDto> findItemById(@PathVariable Long id, Principal principal) {
        log.debug("GET /v1/room-requests/items/{}", id);
        return ResponseEntity.ok(roomRequestService.findItemById(id, principal.getName()));
    }

    @PostMapping("/items/{id}/assign")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Asignar aula(s) a un pedido",
               description = "Asigna una o más aulas y deja el pedido en IN_EVALUATION. Admite "
                       + "resolución parcial (menos aulas que classroomCount, con motivo obligatorio) "
                       + "y reasignación mientras el pedido no esté en NOTIFIED ni RESOLVED (hay que reabrirlo). Si alguna aula se superpone con otra "
                       + "asignación, el 409 (o el 400 si el solape entra en el margen y falta motivo) trae "
                       + "'classroomIds' con todas las aulas en conflicto.")
    public ResponseEntity<RoomRequestItemResponseDto> assignItem(@PathVariable Long id,
                                                                  @Valid @RequestBody AssignRoomRequestItemDto dto,
                                                                  Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/assign", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.assign(id, dto.classroomIds(), dto.reason(), principal.getName());
        log.info("Pedido de aula asignado vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/cancel")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Cancelar un pedido de aula",
               description = "Cancela el pedido desde NEW, DERIVED_TO_BUILDING, IN_EVALUATION o NOTIFIED. Un pedido "
                       + "RESOLVED (aceptado) no se cancela: primero hay que reabrirlo. Libera las aulas que tuviera "
                       + "asignadas; en un cambio regular, solo las de clases futuras.")
    public ResponseEntity<RoomRequestItemResponseDto> cancelItem(@PathVariable Long id,
                                                                  @Valid @RequestBody CancelRoomRequestItemDto dto,
                                                                  Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/cancel", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.cancel(id, dto.reason(), principal.getName());
        log.info("Pedido de aula cancelado vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/items/{id}/allowed-classrooms")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Aulas candidatas para resolver un pedido",
               description = "Aulas activas que cumplen los requisitos del pedido (computadoras, "
                       + "proyector), con disponibilidad ya calculada contra su fecha y horario. "
                       + "Lista vacía es una respuesta válida.")
    public ResponseEntity<List<AllowedClassroomDto>> findAllowedClassrooms(@PathVariable Long id, Principal principal) {
        log.debug("GET /v1/room-requests/items/{}/allowed-classrooms", id);
        List<AllowedClassroomDto> response = roomRequestResolutionService.findAllowedClassrooms(id, principal.getName());
        log.info("Aulas candidatas listadas vía controller: itemId={}, total={}", id, response.size());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/derive")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Derivar un pedido de aula a un edificio",
               description = "Deja el pedido en la cola de un edificio para que su auxiliar áulico "
                       + "lo resuelva. Solo desde NEW, y solo a edificios activos, con auxiliar "
                       + "áulico asignado.")
    public ResponseEntity<RoomRequestItemResponseDto> deriveItem(@PathVariable Long id,
                                                                  @Valid @RequestBody DeriveRoomRequestItemDto dto,
                                                                  Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/derive", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.derive(id, dto.buildingId(), principal.getName());
        log.info("Pedido de aula derivado vía controller: id={}, buildingId={}", id, dto.buildingId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/take-over")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Retomar un pedido derivado",
               description = "Subsecretaría saca el pedido de la cola del edificio sin cambiar su estado, aulas "
                       + "ni plazo. Desde IN_EVALUATION, NOTIFIED o RESOLVED (con fechas futuras), con motivo "
                       + "obligatorio. Avisa por mail a los auxiliares del edificio.")
    public ResponseEntity<RoomRequestItemResponseDto> takeOverItem(@PathVariable Long id,
                                                                    @Valid @RequestBody TakeOverRoomRequestItemDto dto,
                                                                    Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/take-over", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.takeOver(id, dto.reason(), principal.getName());
        log.info("Pedido de aula retomado vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/return")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Devolver un pedido derivado",
               description = "Saca el pedido de la cola de un edificio y lo vuelve a NEW. Solo "
                       + "desde DERIVED_TO_BUILDING, con motivo obligatorio.")
    public ResponseEntity<RoomRequestItemResponseDto> returnItem(@PathVariable Long id,
                                                                  @Valid @RequestBody ReturnRoomRequestItemDto dto,
                                                                  Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/return", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.returnItem(id, dto.reason(), principal.getName());
        log.info("Pedido de aula devuelto vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/notify")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Mandar al docente la propuesta de aulas",
               description = "Deja el pedido en NOTIFIED, calcula el plazo de aceptación automática "
                       + "(acceptanceDeadline) y encola el mail al docente. Idempotente: llamarlo de nuevo "
                       + "sobre un pedido NOTIFIED o RESOLVED devuelve 200 sin volver a avisar. Un pedido "
                       + "reabierto se puede notificar de nuevo y suma una ronda. Requiere IN_EVALUATION con "
                       + "al menos un aula asignada.")
    public ResponseEntity<RoomRequestItemResponseDto> notifyItem(@PathVariable Long id, Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/notify", id);
        RoomRequestItemResponseDto response = roomRequestResolutionService.notify(id, principal.getName());
        log.info("Pedido de aula notificado vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/confirm")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Confirmar la aceptación del docente",
               description = "Pasa el pedido de NOTIFIED a RESOLVED, registra quién lo aceptó y limpia el "
                       + "plazo de aceptación. Sin cuerpo.")
    public ResponseEntity<RoomRequestItemResponseDto> confirmItem(@PathVariable Long id, Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/confirm", id);
        RoomRequestItemResponseDto response = roomRequestResolutionService.confirm(id, principal.getName());
        log.info("Aceptación de pedido de aula confirmada vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/reopen")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Reabrir un pedido notificado o resuelto",
               description = "Vuelve el pedido a IN_EVALUATION con el motivo del docente (obligatorio). Las "
                       + "aulas siguen reservadas hasta que se reasigne. Conserva la fecha de notificación y "
                       + "limpia plazo y datos de aceptación. Desde RESOLVED exige que queden fechas futuras.")
    public ResponseEntity<RoomRequestItemResponseDto> reopenItem(@PathVariable Long id,
                                                                  @Valid @RequestBody ReopenRoomRequestItemDto dto,
                                                                  Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/reopen", id);
        RoomRequestItemResponseDto response =
                roomRequestResolutionService.reopen(id, dto.reason(), principal.getName());
        log.info("Pedido de aula reabierto vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/items/{id}/candidate-buildings")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_READ')")
    @Operation(summary = "Edificios candidatos para derivar un pedido",
               description = "Edificios con al menos un aula libre que cumple los requisitos del "
                       + "pedido y que tienen algún Auxiliar áulico o Administrador propio. Lista vacía es una "
                       + "respuesta válida.")
    public ResponseEntity<List<CandidateBuildingDto>> findCandidateBuildings(@PathVariable Long id, Principal principal) {
        log.debug("GET /v1/room-requests/items/{}/candidate-buildings", id);
        List<CandidateBuildingDto> response = roomRequestResolutionService.findCandidateBuildings(id, principal.getName());
        log.info("Edificios candidatos listados vía controller: itemId={}, total={}", id, response.size());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/suggestion")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Sugerir aula(s) para un pedido",
               description = "Corre el solver con la fecha, el horario y los requisitos del pedido y devuelve "
                       + "las aulas sugeridas con su suggestionId, sin persistir nada. status=PARTIAL si el "
                       + "solver cubre menos aulas que classroomCount; NO_ROOM_AVAILABLE (sin suggestionId) si "
                       + "ninguna cumple las reglas hard. Con limit (1 a 5) devuelve en suggestions varias opciones, de "
                       + "mejor a peor y sin repetir aulas; cada una se confirma con su suggestionId. El body es opcional.")
    public ResponseEntity<RoomRequestSuggestionResponseDto> suggestItem(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) SuggestRoomRequestItemDto dto,
            Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/suggestion", id);
        RoomRequestSuggestionResponseDto response = roomRequestSuggestionService.suggest(
                id, dto == null ? null : dto.excludedClassroomIds(),
                dto == null || dto.limit() == null ? 1 : dto.limit(), principal.getName());
        log.info("Sugerencia de aula para pedido vía controller: itemId={}, status={}", id, response.status());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/items/{id}/suggestion/{suggestionId}/confirm")
    @PreAuthorize("hasAuthority('PERM_ROOM_REQUEST_WRITE')")
    @Operation(summary = "Confirmar la sugerencia de aula de un pedido",
               description = "Asigna, con source=AUTOMATIC, las aulas de la sugerencia y deja el pedido en "
                       + "IN_EVALUATION, revalidando todo contra la base. 410 si la sugerencia expiró, no "
                       + "existe, ya se usó (se consume al primer intento) o el pedido cambió desde que se generó. "
                       + "El body es opcional: el motivo solo es obligatorio si la sugerencia es PARTIAL.")
    public ResponseEntity<RoomRequestItemResponseDto> confirmSuggestion(
            @PathVariable Long id,
            @PathVariable String suggestionId,
            @Valid @RequestBody(required = false) ConfirmRoomRequestSuggestionDto dto,
            Principal principal) {
        log.debug("POST /v1/room-requests/items/{}/suggestion/{}/confirm", id, suggestionId);
        RoomRequestItemResponseDto response = roomRequestSuggestionService.confirm(
                id, suggestionId, dto == null ? null : dto.reason(), principal.getName());
        log.info("Sugerencia de aula confirmada vía controller: itemId={}, suggestionId={}", id, suggestionId);
        return ResponseEntity.ok(response);
    }
}
