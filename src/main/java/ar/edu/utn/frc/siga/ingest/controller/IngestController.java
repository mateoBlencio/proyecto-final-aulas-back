package ar.edu.utn.frc.siga.ingest.controller;

import ar.edu.utn.frc.siga.ingest.dto.ImportPreviewDto;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import ar.edu.utn.frc.siga.ingest.service.IngestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@RestController
@RequestMapping("${siga.api.base-path}/imports")
@RequiredArgsConstructor
@Tag(name = "Importación masiva", description = "Carga masiva de horarios/comisiones desde un archivo")
@PreAuthorize("hasAuthority('PERM_INGEST_RUN')")
public class IngestController {

    private final IngestService ingestService;

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Revisar una planilla sin importarla",
               description = "Hace la misma revisión que la importación y no guarda nada: devuelve las filas que se van a "
                       + "importar y los problemas por fila y columna. ERROR deja la fila afuera; WARNING la importa con el "
                       + "ajuste indicado. 422 si el archivo no es una planilla legible, le falta una columna o no tiene filas.")
    public ResponseEntity<ImportPreviewDto> preview(@RequestParam("file") MultipartFile file) {
        log.debug("POST /v1/imports/preview: filename={}, size={}", file.getOriginalFilename(), file.getSize());
        return ResponseEntity.ok(ingestService.preview(file));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Importar archivo de horarios",
               description = "Importa las filas válidas en una sola transacción e informa las otras en issues, por fila y "
                       + "columna. Contra una clase ya cargada queda afuera la fila de la planilla; entre dos filas que se "
                       + "superponen, la de abajo. 422 si el archivo no es una planilla legible, le falta una columna o no "
                       + "tiene filas.")
    public ResponseEntity<IngestResultDto> ingestFile(
            @RequestParam("file") MultipartFile file) {
        log.debug("POST /v1/imports: filename={}, size={}", file.getOriginalFilename(), file.getSize());
        IngestResultDto result = ingestService.ingestFile(file);
        log.info("Importación completada: filename={}", file.getOriginalFilename());
        return ResponseEntity.ok(result);
    }
}
