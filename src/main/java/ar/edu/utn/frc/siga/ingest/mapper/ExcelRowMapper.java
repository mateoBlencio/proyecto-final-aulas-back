package ar.edu.utn.frc.siga.ingest.mapper;

import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportedRow;
import ar.edu.utn.frc.siga.ingest.dto.IssueSeverity;
import ar.edu.utn.frc.siga.ingest.dto.RowDto;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.springframework.stereotype.Component;

/** Lee las celdas de una fila y junta todos sus problemas, sin cortar en el primero. */
@Component
public class ExcelRowMapper {

    private static final DataFormatter DATA_FORMATTER = new DataFormatter();

    public ImportedRow map(Row row, int rowNum) {
        Cells cells = new Cells(row, rowNum, new ArrayList<>());

        String courseCode = cells.text(0, "Curso");
        Integer commissionNumber = cells.integer(1, "Comisión");
        String roomNumber = cells.wholeNumberOrText(2, "Aula");
        String buildingName = cells.text(3, "Nombre Edificio");
        DayOfWeek dayOfWeek = cells.dayOfWeek(4, "Día");
        String termType = cells.termType(5, "Dictado");
        LocalTime startTime = cells.time(6, "Hora Comienzo");
        LocalTime endTime = cells.time(7, "Hora Fin");
        if (startTime != null && endTime != null && !endTime.isAfter(startTime)) {
            cells.error("Hora Fin", endTime.toString(), endTime.equals(startTime)
                ? "Es igual a la hora de inicio" : "Es anterior a la hora de inicio");
        }
        Integer durationMinutes = cells.duration(9, "Durac[min]");
        Integer specialtyCode = cells.integer(11, "Especialidad");
        Integer studyPlanCode = cells.integer(12, "Plan");
        Integer subjectCode = cells.integer(13, "Materia");
        String subjectName = cells.text(14, "Nombre de materia");
        Integer enrolledCount = cells.enrolled(15, "Cantidad de Cursado");

        List<ImportIssueDto> issues = List.copyOf(cells.issues());
        if (issues.stream().anyMatch(issue -> issue.severity() == IssueSeverity.ERROR)) {
            return new ImportedRow(rowNum, null, issues);
        }
        return new ImportedRow(rowNum, new RowDto(
            courseCode, commissionNumber, roomNumber, buildingName,
            dayOfWeek, termType, startTime, endTime, durationMinutes,
            specialtyCode, studyPlanCode, subjectCode, subjectName, enrolledCount), issues);
    }

    private record Cells(Row row, int rowNum, List<ImportIssueDto> issues) {

        void error(String column, String value, String message) {
            issues.add(ImportIssueDto.error(rowNum, column, value, message));
        }

        String text(int index, String column) {
            Cell cell = required(index, column);
            return cell == null ? null : display(cell);
        }

        String wholeNumberOrText(int index, String column) {
            Cell cell = required(index, column);
            if (cell == null) {
                return null;
            }
            return typeOf(cell) == CellType.NUMERIC
                ? String.valueOf((int) cell.getNumericCellValue()) : display(cell);
        }

        Integer integer(int index, String column) {
            Cell cell = required(index, column);
            return cell == null ? null : toInt(cell, column);
        }

        Integer duration(int index, String column) {
            Cell cell = row.getCell(index);
            if (isBlank(cell)) {
                return null;
            }
            Integer minutes = toInt(cell, column);
            if (minutes != null && minutes <= 0) {
                error(column, minutes.toString(), "Tiene que ser mayor que 0");
            }
            return minutes;
        }

        Integer enrolled(int index, String column) {
            Cell cell = row.getCell(index);
            if (isBlank(cell)) {
                issues.add(ImportIssueDto.warning(rowNum, column, null, "Vacío, se carga como 0"));
                return 0;
            }
            Integer enrolled = toInt(cell, column);
            if (enrolled != null && enrolled < 0) {
                error(column, enrolled.toString(), "No puede ser negativo");
            }
            return enrolled;
        }

        DayOfWeek dayOfWeek(int index, String column) {
            String day = text(index, column);
            if (day == null) {
                return null;
            }
            return switch (day) {
                case "Lunes" -> DayOfWeek.MONDAY;
                case "Martes" -> DayOfWeek.TUESDAY;
                case "Miércoles", "Miercoles" -> DayOfWeek.WEDNESDAY;
                case "Jueves" -> DayOfWeek.THURSDAY;
                case "Viernes" -> DayOfWeek.FRIDAY;
                case "Sábado", "Sabado" -> DayOfWeek.SATURDAY;
                case "Domingo" -> DayOfWeek.SUNDAY;
                default -> {
                    error(column, day, "No es un día de la semana");
                    yield null;
                }
            };
        }

        String termType(int index, String column) {
            String label = text(index, column);
            if (label != null && TermType.fromLabel(label).isEmpty()) {
                error(column, label, "No es un dictado conocido");
            }
            return label;
        }

        LocalTime time(int index, String column) {
            Integer hhmm = integer(index, column);
            if (hhmm == null) {
                return null;
            }
            int hours = hhmm / 100;
            int minutes = hhmm % 100;
            if (hhmm < 0 || hours > 23 || minutes > 59) {
                error(column, hhmm.toString(), "No es una hora válida: se escribe como 1830");
                return null;
            }
            return LocalTime.of(hours, minutes);
        }

        private Cell required(int index, String column) {
            Cell cell = row.getCell(index);
            if (isBlank(cell)) {
                error(column, null, "Falta el dato");
                return null;
            }
            return cell;
        }

        private Integer toInt(Cell cell, String column) {
            if (typeOf(cell) != CellType.NUMERIC) {
                error(column, display(cell), "Tiene que ser un número");
                return null;
            }
            return (int) cell.getNumericCellValue();
        }

        private static boolean isBlank(Cell cell) {
            return cell == null || typeOf(cell) == CellType.BLANK || display(cell).isEmpty();
        }

        /** Una fórmula vale por el tipo de su resultado guardado: si no es numérico, POI lanzaría IllegalStateException. */
        private static CellType typeOf(Cell cell) {
            return cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        }

        private static String display(Cell cell) {
            if (cell.getCellType() == CellType.FORMULA) {
                return switch (typeOf(cell)) {
                    case STRING -> cell.getRichStringCellValue().getString().trim();
                    case NUMERIC -> DATA_FORMATTER.formatRawCellContents(cell.getNumericCellValue(),
                        cell.getCellStyle().getDataFormat(), cell.getCellStyle().getDataFormatString());
                    default -> DATA_FORMATTER.formatCellValue(cell).trim();
                };
            }
            return DATA_FORMATTER.formatCellValue(cell).trim();
        }
    }
}
