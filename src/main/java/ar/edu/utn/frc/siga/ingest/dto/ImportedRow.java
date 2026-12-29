package ar.edu.utn.frc.siga.ingest.dto;

import java.util.List;

/** Fila leída de la planilla. {@code data} es null si alguna celda tiene un error. */
public record ImportedRow(int rowNumber, RowDto data, List<ImportIssueDto> issues) {

    public ImportedRow(int rowNumber, RowDto data) {
        this(rowNumber, data, List.of());
    }
}
