package ar.edu.utn.frc.siga.ingest.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Problema de una celda o de una fila de la planilla")
public record ImportIssueDto(
        @Schema(description = "Número de fila en la planilla; la primera es 1") int row,
        @Schema(description = "Encabezado de la columna; null si es de la fila entera") String column,
        String value,
        IssueSeverity severity,
        String message
) {

    public static ImportIssueDto error(int row, String column, String value, String message) {
        return new ImportIssueDto(row, column, value, IssueSeverity.ERROR, message);
    }

    public static ImportIssueDto warning(int row, String column, String value, String message) {
        return new ImportIssueDto(row, column, value, IssueSeverity.WARNING, message);
    }
}
