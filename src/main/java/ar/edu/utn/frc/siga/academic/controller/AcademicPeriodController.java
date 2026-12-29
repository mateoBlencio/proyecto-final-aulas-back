package ar.edu.utn.frc.siga.academic.controller;

import ar.edu.utn.frc.siga.academic.dto.request.CreateAcademicYearRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicYearsResponseDto;
import ar.edu.utn.frc.siga.academic.model.AcademicYearStatus;
import ar.edu.utn.frc.siga.academic.service.AcademicYearService;
import ar.edu.utn.frc.siga.academic.dto.AcademicPeriodFilter;
import ar.edu.utn.frc.siga.academic.dto.request.UpdateAcademicPeriodRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.AcademicPeriodResponseDto;
import ar.edu.utn.frc.siga.academic.service.AcademicPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.Set;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/academic-periods")
@RequiredArgsConstructor
@Tag(name = "Períodos académicos", description = "Consulta de períodos académicos")
@PreAuthorize("hasAuthority('PERM_ACADEMIC_READ')")
public class AcademicPeriodController {

    private final AcademicPeriodService academicPeriodService;
    private final AcademicYearService academicYearService;

    @GetMapping
    @Operation(summary = "Listar períodos académicos",
               description = "Listado paginado con filtros opcionales por año y cuatrimestre. "
                       + "Por defecto solo devuelve los activos; con includeDeactivated=true incluye "
                       + "también los desactivados.")
    public ResponseEntity<Page<AcademicPeriodResponseDto>> findAll(
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.ASC) Pageable pageable,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false, defaultValue = "false") boolean includeDeactivated) {
        log.debug("GET /v1/academic-periods?year={}&semester={}&includeDeactivated={}",
                year, semester, includeDeactivated);
        AcademicPeriodFilter filter = new AcademicPeriodFilter(year, semester);
        return ResponseEntity.ok(academicPeriodService.findAll(filter, pageable, includeDeactivated));
    }

    @GetMapping("/years")
    @Operation(summary = "Listar los años académicos con sus períodos",
               description = "Del más nuevo al más viejo, con los días sin clases de cada período. El vigente es el último "
                       + "que ya empezó: en enero sigue siendo el anterior. nextYear dice si el siguiente ya está cargado y, "
                       + "si no, propone sus fechas.")
    public ResponseEntity<AcademicYearsResponseDto> findYears(
            @RequestParam(required = false) Set<AcademicYearStatus> status) {
        log.debug("GET /v1/academic-periods/years?status={}", status);
        return ResponseEntity.ok(academicYearService.findYears(status));
    }

    @PostMapping("/years")
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_PERIOD_UPDATE')")
    @Operation(summary = "Cargar el año académico siguiente",
               description = "Crea juntos el anual y los dos cuatrimestres: el primero termina el día anterior al receso y el "
                       + "segundo empieza el posterior. Si la importación ya creó alguno, le ajusta las fechas. 422 si no es "
                       + "el año siguiente al vigente o las fechas no cierran; 409 si los tres ya existen.")
    public ResponseEntity<AcademicYearResponseDto> createYear(@Valid @RequestBody CreateAcademicYearRequestDto dto) {
        log.debug("POST /v1/academic-periods/years: year={}", dto.year());
        AcademicYearResponseDto created = academicYearService.create(dto);
        log.info("Año académico cargado vía controller: year={}", dto.year());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Obtener período académico por id")
    public ResponseEntity<AcademicPeriodResponseDto> findById(@PathVariable Long id) {
        log.debug("GET /v1/academic-periods/{}", id);
        return ResponseEntity.ok(academicPeriodService.findById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_PERIOD_UPDATE')")
    @Operation(summary = "Modificar un período académico",
               description = "Ajusta fecha de fin y, sólo para el período ANUAL, el receso invernal "
                       + "(inicio/fin). Al definir el receso en el ANUAL sincroniza el fin del 1.º "
                       + "cuatrimestre y el inicio del 2.º. Publica AcademicPeriodChanged: recalcula las "
                       + "ocurrencias futuras no asignadas de los eventos afectados. 404 si no existe; "
                       + "422 si la fecha de inicio ya ocurrió, el orden es inconsistente o se pide "
                       + "receso en un período no ANUAL.")
    public ResponseEntity<AcademicPeriodResponseDto> update(
            @PathVariable Long id, @Valid @RequestBody UpdateAcademicPeriodRequestDto dto) {
        log.debug("PUT /v1/academic-periods/{}: endDate={}, recessStart={}, recessEnd={}",
                id, dto.endDate(), dto.recessStart(), dto.recessEnd());
        AcademicPeriodResponseDto updated = academicPeriodService.update(id, dto);
        log.info("Período académico modificado vía controller: id={}", id);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{id}/activation")
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_ACTIVATE')")
    @Operation(summary = "Activar período académico",
               description = "Reactiva un período académico previamente desactivado (idempotente). "
                       + "204 si queda activo; 404 si el período no existe.")
    public ResponseEntity<Void> activate(@PathVariable Long id) {
        log.debug("PUT /v1/academic-periods/{}/activation", id);
        academicPeriodService.activate(id);
        log.info("Período académico activado vía controller: id={}", id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/activation")
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_ACTIVATE')")
    @Operation(summary = "Desactivar período académico",
               description = "Soft-delete idempotente. 204 si queda inactivo; 404 si el período no existe.")
    public ResponseEntity<Void> deactivate(@PathVariable Long id) {
        log.debug("DELETE /v1/academic-periods/{}/activation", id);
        academicPeriodService.deactivate(id);
        log.info("Período académico desactivado vía controller: id={}", id);
        return ResponseEntity.noContent().build();
    }
}
