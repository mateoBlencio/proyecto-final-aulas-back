package ar.edu.utn.frc.siga.ingest.dto;

import java.util.List;

public record IngestResultDto(
    int processedRows,
    int periodsCreated,
    int eventsCreated,
    List<RowIssueDto> skippedRows,
    List<RowIssueDto> rowWarnings,
    int totalRows,
    int importedRows,
    List<ImportIssueDto> issues
) {

    /** {@code skippedRows} y {@code rowWarnings} repiten {@code issues} en el formato anterior. */
    public static IngestResultDto of(int totalRows, int importedRows, int periodsCreated, int eventsCreated,
            List<ImportIssueDto> issues) {
        return new IngestResultDto(importedRows, periodsCreated, eventsCreated,
            messages(issues, IssueSeverity.ERROR), messages(issues, IssueSeverity.WARNING),
            totalRows, importedRows, issues);
    }

    private static List<RowIssueDto> messages(List<ImportIssueDto> issues, IssueSeverity severity) {
        return issues.stream()
            .filter(issue -> issue.severity() == severity)
            .map(issue -> new RowIssueDto(issue.row(), issue.message()))
            .toList();
    }
}
