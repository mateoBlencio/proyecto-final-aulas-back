package ar.edu.utn.frc.siga.space.controller;

import ar.edu.utn.frc.siga.space.dto.response.ActivationImpactDto;
import ar.edu.utn.frc.siga.space.dto.ClassroomFilter;
import ar.edu.utn.frc.siga.space.dto.request.ClassroomDetailsUpdateDto;
import ar.edu.utn.frc.siga.space.dto.request.ClassroomRequestDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomListItemDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.DeactivationImpactDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/classrooms")
@RequiredArgsConstructor
@Tag(name = "Aulas", description = "ABM y consulta de aulas")
public class ClassroomController {

    private final ClassroomService classroomService;

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_CREATE')")
    @Operation(summary = "Crear aula",
               description = "400 si el roomNumber ya existe en el edificio o si la capacidad no es positiva. "
                       + "404 si el edificio o el tipo de aula no existen.")
    public ResponseEntity<ClassroomResponseDto> create(@Valid @RequestBody ClassroomRequestDto dto) {
        log.debug("POST /v1/classrooms: roomNumber={}, buildingId={}", dto.roomNumber(), dto.buildingId());
        ClassroomResponseDto response = classroomService.create(dto);
        log.info("Aula creada vía controller: id={}", response.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_READ')")
    @Operation(summary = "Buscar aula por id", description = "404 si el aula no existe.")
    public ResponseEntity<ClassroomResponseDto> findById(@PathVariable Long id) {
        log.debug("GET /v1/classrooms/{}", id);
        return ResponseEntity.ok(classroomService.findById(id));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_READ')")
    @Operation(summary = "Listar aulas", description = "Listado paginado con filtros opcionales por número, "
            + "edificio, tipo y capacidad. Por defecto solo devuelve las aulas activas; con "
            + "includeDeactivated=true incluye también las desactivadas. notInSysacad=true devuelve solo las "
            + "aulas que SysAcad dejó de traer. resourceTypeIds: solo las aulas que tienen todos esos recursos. q: búsqueda de texto libre (sin acentos, tolera errores de tipeo) sobre número, edificio, "
            + "tipo, observaciones y recursos.")
    public ResponseEntity<Page<ClassroomListItemDto>> findAll(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.ASC) Pageable pageable,
            @RequestParam(required = false) Integer roomNumber,
            @RequestParam(required = false) Long buildingId,
            @RequestParam(required = false) Long classroomTypeId,
            @RequestParam(required = false) Integer capacityMin,
            @RequestParam(required = false) Integer capacityMax,
            @RequestParam(required = false, defaultValue = "false") boolean includeDeactivated,
            @RequestParam(required = false, defaultValue = "false") boolean notInSysacad,
            @RequestParam(required = false) Set<Long> resourceTypeIds,
            @RequestParam(required = false) String q) {

        log.debug("GET /v1/classrooms: buildingId={}, page={}, includeDeactivated={}, notInSysacad={}, q={}",
                buildingId, pageable.getPageNumber(), includeDeactivated, notInSysacad, q);
        ClassroomFilter filter = new ClassroomFilter(roomNumber, buildingId, classroomTypeId,
                capacityMin, capacityMax, notInSysacad, resourceTypeIds, q);
        Page<ClassroomListItemDto> page = classroomService.findAll(filter, pageable, includeDeactivated);
        log.info("Aulas listadas: total={}", page.getTotalElements());
        return ResponseEntity.ok(page);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_UPDATE')")
    @Operation(summary = "Actualizar aula",
               description = "404 si el aula, el edificio o el tipo de aula no existen. 400 si la capacidad no "
                       + "es positiva.")
    public ResponseEntity<ClassroomResponseDto> update(@PathVariable Long id,
                                                        @Valid @RequestBody ClassroomRequestDto dto) {
        log.debug("PUT /v1/classrooms/{}: roomNumber={}", id, dto.roomNumber());
        ClassroomResponseDto response = classroomService.update(id, dto);
        log.info("Aula actualizada vía controller: id={}", response.id());
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{id}/details")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_UPDATE')")
    @Operation(summary = "Actualizar campos locales del aula",
               description = "Actualiza tipo de aula, observaciones, recursos y política de permitido. No toca "
                       + "número, edificio ni capacidad (SysAcad-owned). 404 si el aula o el tipo no existen; "
                       + "400 si un código de recurso es desconocido.")
    public ResponseEntity<ClassroomListItemDto> updateDetails(@PathVariable Long id,
                                                              @Valid @RequestBody ClassroomDetailsUpdateDto dto) {
        log.debug("PUT /v1/classrooms/{}/details: permissionMode={}", id, dto.permissionMode());
        ClassroomListItemDto response = classroomService.updateDetails(id, dto);
        log.info("Campos locales del aula actualizados vía controller: id={}", id);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_DELETE')")
    @Operation(summary = "Eliminar aula", description = "Soft-delete. Libera las clases futuras asignadas al aula igual que DELETE /{id}/activation. 204; 404 si el aula no existe.")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        log.debug("DELETE /v1/classrooms/{}", id);
        classroomService.delete(id);
        log.info("Aula eliminada vía controller: id={}", id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/activation")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_ACTIVATE')")
    @Operation(summary = "Activar aula",
               description = "Reactiva un aula previamente desactivada (idempotente). "
                       + "204 si queda activa; 404 si el aula no existe.")
    public ResponseEntity<Void> activate(@PathVariable Long id) {
        log.debug("PUT /v1/classrooms/{}/activation", id);
        classroomService.activate(id);
        log.info("Aula activada vía controller: id={}", id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/activation")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_ACTIVATE')")
    @Operation(summary = "Desactivar aula",
               description = "Soft-delete idempotente. Libera las clases futuras asignadas al aula (motivo "
                       + "CLASSROOM_DEACTIVATED) y fusiona las que tienen espejo en otra aula. 200 con el impacto "
                       + "(clases liberadas y fusionadas, pedidos de aula afectados); 404 si el aula no existe.")
    public ResponseEntity<DeactivationImpactDto> deactivate(@PathVariable Long id) {
        log.debug("DELETE /v1/classrooms/{}/activation", id);
        DeactivationImpactDto impact = classroomService.deactivate(id);
        log.info("Aula desactivada vía controller: id={}", id);
        return ResponseEntity.ok(impact);
    }

    @GetMapping("/{id}/deactivation-impact")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_ACTIVATE')")
    @Operation(summary = "Ver impacto de desactivar aula",
               description = "Calcula qué pasaría al desactivar el aula sin aplicar nada: clases futuras que "
                       + "quedarían sin aula, clases que se fusionarían y pedidos de aula que piden el aula. "
                       + "403 si el aula está fuera del alcance del usuario; 404 si no existe.")
    public ResponseEntity<DeactivationImpactDto> deactivationImpact(@PathVariable Long id) {
        log.debug("GET /v1/classrooms/{}/deactivation-impact", id);
        return ResponseEntity.ok(classroomService.deactivationImpact(id));
    }

    @GetMapping("/{id}/activation-impact")
    @PreAuthorize("hasAuthority('PERM_CLASSROOM_ACTIVATE')")
    @Operation(summary = "Ver impacto de activar aula",
               description = "Calcula qué pasaría al activar el aula: aulas que vuelven a ofrecerse, aulas que siguen "
                       + "desactivadas y clases futuras que perdieron el aula y siguen sin una. 404 si el aula no existe "
                       + "o está fuera del alcance del usuario.")
    public ResponseEntity<ActivationImpactDto> activationImpact(@PathVariable Long id) {
        log.debug("GET /v1/classrooms/{}/activation-impact", id);
        return ResponseEntity.ok(classroomService.activationImpact(id));
    }

}
