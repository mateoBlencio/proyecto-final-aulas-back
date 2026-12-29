package ar.edu.utn.frc.siga.academic.controller;

import ar.edu.utn.frc.siga.academic.dto.request.CreateHolidayRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.HolidayResponseDto;
import ar.edu.utn.frc.siga.academic.service.HolidayService;
import ar.edu.utn.frc.siga.common.util.DateRanges;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/holidays")
@RequiredArgsConstructor
@Tag(name = "Feriados", description = "Feriados de SysAcad y feriados cargados a mano")
@PreAuthorize("hasAuthority('PERM_ACADEMIC_READ')")
public class HolidayController {

    private final HolidayService holidayService;

    @GetMapping
    @Operation(summary = "Listar feriados por rango",
               description = "Feriados con fecha entre from y to (inclusive), ordenados por fecha. "
                       + "Ambos parámetros son obligatorios (yyyy-MM-dd) y to no puede ser anterior a from.")
    public ResponseEntity<List<HolidayResponseDto>> findBetween(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        log.debug("GET /v1/holidays?from={}&to={}", from, to);
        DateRanges.requireNotBefore(to, from);
        return ResponseEntity.ok(holidayService.findBetween(from, to));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_PERIOD_UPDATE')")
    @Operation(summary = "Agregar un feriado manual",
               description = "Agrega un feriado que SysAcad no informa. La sincronización no lo da de baja. "
                       + "400 si falta la fecha o el motivo; 409 si la fecha ya es feriado.")
    public ResponseEntity<HolidayResponseDto> create(@Valid @RequestBody CreateHolidayRequestDto dto) {
        log.debug("POST /v1/holidays: date={}", dto.date());
        HolidayResponseDto created = holidayService.create(dto);
        log.info("Feriado manual agregado vía controller: date={}", dto.date());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/{date}")
    @PreAuthorize("hasAuthority('PERM_ACADEMIC_PERIOD_UPDATE')")
    @Operation(summary = "Quitar un feriado manual",
               description = "204 si se quitó; 404 si la fecha no es feriado; 409 si el feriado es de SysAcad.")
    public ResponseEntity<Void> delete(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        log.debug("DELETE /v1/holidays/{}", date);
        holidayService.delete(date);
        log.info("Feriado manual quitado vía controller: date={}", date);
        return ResponseEntity.noContent().build();
    }
}
