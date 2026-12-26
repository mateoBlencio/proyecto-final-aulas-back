package ar.edu.utn.frc.siga.ingest.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.siga.ingest.ExcelTestWorkbooks;
import ar.edu.utn.frc.siga.ingest.ExcelTestWorkbooks.DataRow;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportedRow;
import ar.edu.utn.frc.siga.ingest.dto.RowDto;
import java.time.DayOfWeek;
import java.time.LocalTime;
import org.apache.poi.ss.usermodel.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("ExcelRowMapper")
class ExcelRowMapperTest {

    private final ExcelRowMapper mapper = new ExcelRowMapper();

    @ParameterizedTest(name = "día ''{0}'' → {1}")
    @DisplayName("los 7 días de la semana en español, con y sin tilde, mapean al DayOfWeek correcto")
    @CsvSource({
        "Lunes, MONDAY",
        "Martes, TUESDAY",
        "Miércoles, WEDNESDAY",
        "Miercoles, WEDNESDAY",
        "Jueves, THURSDAY",
        "Viernes, FRIDAY",
        "Sábado, SATURDAY",
        "Sabado, SATURDAY",
        "Domingo, SUNDAY"
    })
    void diasDeLaSemana(String dia, DayOfWeek esperado) {
        Row row = rowWith(DataRow.defaultRow().toBuilder().day(dia).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.dayOfWeek()).isEqualTo(esperado);
    }

    @Test
    @DisplayName("día inválido → error")
    void diaInvalido() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().day("Lunardi").build());

        assertOnlyError(row, "Día", "Lunardi", "No es un día de la semana");
    }

    @Test
    @DisplayName("horas HHMM: 800 → 08:00 y 1830 → 18:30")
    void horasHHMM() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(800).endTime(1830).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.startTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(dto.endTime()).isEqualTo(LocalTime.of(18, 30));
    }

    @Test
    @DisplayName("celda requerida en blanco (Curso) → error en su columna")
    void celdaRequeridaEnBlanco() {
        ExcelTestWorkbooks fixture = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withBlankCell(6, 0);
        Row row = fixture.dataRow(0);

        assertOnlyError(row, "Curso", null, "Falta el dato");
    }

    @Test
    @DisplayName("tipo incorrecto en columna numérica (Comisión con texto) → error")
    void tipoIncorrecto() {
        ExcelTestWorkbooks fixture = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withStringCell(6, 1, "no-es-numero");
        Row row = fixture.dataRow(0);

        assertOnlyError(row, "Comisión", "no-es-numero", "Tiene que ser un número");
    }

    @Test
    @DisplayName("aula numérica se lee como string sin decimales: 105 → \"105\", no \"105.0\"")
    void aulaNumericaComoString() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().roomNumber(105).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.roomNumber()).isEqualTo("105");
    }

    @Test
    @DisplayName("aula alfanumérica se preserva como texto")
    void aulaAlfanumericaComoTexto() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().roomNumber("105B").build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.roomNumber()).isEqualTo("105B");
    }

    @Test
    @DisplayName("Durac[min] vacía → durationMinutes null (el fallback fin-inicio lo hace el service, no el mapper)")
    void duracionVaciaEsNull() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().durationMinutes(null).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.durationMinutes()).isNull();
    }

    @Test
    @DisplayName("Durac[min] presente → se propaga tal cual")
    void duracionPresenteSePropaga() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().durationMinutes(90).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.durationMinutes()).isEqualTo(90);
    }

    @ParameterizedTest(name = "Hora Comienzo {0} es inválida")
    @DisplayName("ING-02: Hora Comienzo fuera del rango HHMM (2575, -100, 2400, 2360) → error con columna y valor")
    @ValueSource(ints = {2575, -100, 2400, 2360, 60})
    void horaComienzoFueraDeRango(int hhmm) {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(hhmm).endTime(2359).build());

        assertOnlyError(row, "Hora Comienzo", String.valueOf(hhmm), "No es una hora válida: se escribe como 1830");
    }

    @ParameterizedTest(name = "Hora Fin {0} es inválida")
    @DisplayName("ING-02: Hora Fin fuera del rango HHMM (2575, -100, 2400, 2360) → error con columna y valor")
    @ValueSource(ints = {2575, -100, 2400, 2360})
    void horaFinFueraDeRango(int hhmm) {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(1830).endTime(hhmm).build());

        assertOnlyError(row, "Hora Fin", String.valueOf(hhmm), "No es una hora válida: se escribe como 1830");
    }

    @Test
    @DisplayName("ING-02: extremos válidos del día: 0 (00:00) como inicio y 2359 (23:59) como fin")
    void extremosValidosDelDia() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(0).endTime(2359).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.startTime()).isEqualTo(LocalTime.MIN);
        assertThat(dto.endTime()).isEqualTo(LocalTime.of(23, 59));
    }

    @Test
    @DisplayName("ING-02: Hora Fin un minuto posterior al inicio es el mínimo válido")
    void finUnMinutoDespuesDelInicioEsValido() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(1830).endTime(1831).build());

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.endTime()).isEqualTo(LocalTime.of(18, 31));
    }

    @ParameterizedTest(name = "inicio {0} fin {1}")
    @DisplayName("ING-02: Hora Fin igual o anterior a Hora Comienzo → error")
    @CsvSource({"1830, 1830", "1830, 1829", "1830, 800"})
    void finIgualOAnteriorAlInicio(int inicio, int fin) {
        Row row = rowWith(DataRow.defaultRow().toBuilder().startTime(inicio).endTime(fin).build());

        assertOnlyError(row, "Hora Fin", LocalTime.of(fin / 100, fin % 100).toString(),
            fin == inicio ? "Es igual a la hora de inicio" : "Es anterior a la hora de inicio");
    }

    @Test
    @DisplayName("ING-02: celda de texto en Hora Comienzo → error que nombra la columna")
    void textoEnHoraComienzo() {
        Row row = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withStringCell(6, 6, "18:30")
            .dataRow(0);

        assertOnlyError(row, "Hora Comienzo", "18:30", "Tiene que ser un número");
    }

    @Test
    @DisplayName("ING-02: fórmula con resultado de texto en una columna numérica → error, no IllegalStateException de POI")
    void formulaConResultadoDeTexto() {
        Row row = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withFormulaCell(6, 6, "\"abc\"")
            .dataRow(0);

        assertOnlyError(row, "Hora Comienzo", "abc", "Tiene que ser un número");
    }

    @Test
    @DisplayName("fórmula con resultado numérico en una columna numérica se lee por su valor cacheado")
    void formulaConResultadoNumerico() {
        Row row = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withFormulaCell(6, 6, "1800+30")
            .dataRow(0);

        RowDto dto = mapper.map(row, 7).data();

        assertThat(dto.startTime()).isEqualTo(LocalTime.of(18, 30));
    }

    @Test
    @DisplayName("ING-02: Durac[min] de texto → error que nombra la columna")
    void duracionDeTexto() {
        Row row = ExcelTestWorkbooks.validTemplate().withValidDataRow()
            .withStringCell(6, 9, "noventa")
            .dataRow(0);

        assertOnlyError(row, "Durac[min]", "noventa", "Tiene que ser un número");
    }

    @ParameterizedTest(name = "Durac[min] {0} es inválida")
    @DisplayName("ING-02: Durac[min] cero o negativa → error")
    @ValueSource(ints = {0, -1, -90})
    void duracionNoPositiva(int minutos) {
        Row row = rowWith(DataRow.defaultRow().toBuilder().durationMinutes(minutos).build());

        assertOnlyError(row, "Durac[min]", String.valueOf(minutos), "Tiene que ser mayor que 0");
    }

    @Test
    @DisplayName("ING-02: Durac[min] = 1 es el mínimo válido")
    void duracionUnMinutoEsValida() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().durationMinutes(1).build());

        assertThat(mapper.map(row, 7).data().durationMinutes()).isEqualTo(1);
    }

    @Test
    @DisplayName("IMP-RN-02: una fila con varios problemas los informa todos juntos, en el orden de las columnas")
    void variosProblemasEnUnaFila() {
        Row row = ExcelTestWorkbooks.validTemplate()
            .withDataRow(DataRow.defaultRow().toBuilder().day("Lunardi").termType("Trimestre Fantasma").build())
            .withBlankCell(6, 0)
            .withStringCell(6, 12, "diez")
            .dataRow(0);

        ImportedRow mapped = mapper.map(row, 7);

        assertThat(mapped.data()).isNull();
        assertThat(mapped.issues()).containsExactly(
            ImportIssueDto.error(7, "Curso", null, "Falta el dato"),
            ImportIssueDto.error(7, "Día", "Lunardi", "No es un día de la semana"),
            ImportIssueDto.error(7, "Dictado", "Trimestre Fantasma", "No es un dictado conocido"),
            ImportIssueDto.error(7, "Plan", "diez", "Tiene que ser un número"));
    }

    @Test
    @DisplayName("IMP-RN-02: Cantidad de Cursado vacía carga 0 y avisa, sin dejar la fila afuera")
    void inscriptosVacios() {
        Row row = ExcelTestWorkbooks.validTemplate().withValidDataRow().withBlankCell(6, 15).dataRow(0);

        ImportedRow mapped = mapper.map(row, 7);

        assertThat(mapped.data().enrolledCount()).isZero();
        assertThat(mapped.issues()).containsExactly(
            ImportIssueDto.warning(7, "Cantidad de Cursado", null, "Vacío, se carga como 0"));
    }

    @Test
    @DisplayName("IMP-RN-02: Cantidad de Cursado negativa → error")
    void inscriptosNegativos() {
        Row row = rowWith(DataRow.defaultRow().toBuilder().enrolledCount(-1).build());

        assertOnlyError(row, "Cantidad de Cursado", "-1", "No puede ser negativo");
    }

    private void assertOnlyError(Row row, String column, String value, String message) {
        ImportedRow mapped = mapper.map(row, 7);
        assertThat(mapped.data()).isNull();
        assertThat(mapped.issues()).containsExactly(ImportIssueDto.error(7, column, value, message));
    }

    private Row rowWith(DataRow data) {
        return ExcelTestWorkbooks.validTemplate().withDataRow(data).dataRow(0);
    }
}
