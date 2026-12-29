package ar.edu.utn.frc.siga.ingest.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Revisión de una planilla sin guardar nada")
public record ImportPreviewDto(
        String fileName, long fileSizeBytes, int totalRows,
        @Schema(description = "Aulas distintas entre las filas importables") int classrooms,
        @Schema(description = "Materias distintas entre las filas importables") int subjects,
        @Schema(description = "Cursos distintos entre las filas importables") int courses,
        int importableRows,
        List<ImportIssueDto> issues,
        @Schema(description = "Filas que se van a importar") List<ImportPreviewRowDto> rows
) {
}
