package ar.edu.utn.frc.siga.academic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@DisplayName("Años académicos (integración)")
class AcademicYearApiIntegrationTest extends AbstractIntegrationTest {

    private static final String URL = "/v1/academic-periods/years";
    private static final int CURRENT = LocalDate.now().getYear() - 1;
    private static final int NEXT = CURRENT + 1;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void onlyLastYear() {
        entityManager.flush();
        entityManager.clear();
        jdbc.update("UPDATE periodo_academico SET eliminado_en = now() WHERE eliminado_en IS NULL");
        for (int semester = 0; semester < 3; semester++) {
            jdbc.update("INSERT INTO periodo_academico (anio, cuatrimestre, fecha_inicio, fecha_fin) VALUES (?, ?, ?, ?) "
                            + "ON CONFLICT (anio, cuatrimestre) DO UPDATE SET eliminado_en = NULL, fecha_inicio = excluded.fecha_inicio, "
                            + "fecha_fin = excluded.fecha_fin", CURRENT, semester, LocalDate.of(CURRENT, 3, 16), LocalDate.of(CURRENT, 11, 27));
        }
    }

    @Test
    @DisplayName("ACAD-RN-03: carga los tres períodos juntos, parte los cuatrimestres en el receso y no deja repetirlo")
    void createsTheThreePeriods() throws Exception {
        jdbc.update("INSERT INTO feriado (fecha, descripcion, sincronizado_en) VALUES (?, 'Prueba', now()) "
                + "ON CONFLICT (fecha) DO UPDATE SET eliminado_en = NULL, descripcion = 'Prueba'", nextMonday(LocalDate.of(NEXT, 4, 1)));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(NEXT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.year").value(NEXT))
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.periods.length()").value(3))
                .andExpect(jsonPath("$.periods[0].period.recessStart").value(NEXT + "-07-03"))
                .andExpect(jsonPath("$.periods[1].period.endDate").value(NEXT + "-07-02"))
                .andExpect(jsonPath("$.periods[2].period.startDate").value(NEXT + "-08-02"))
                .andExpect(jsonPath("$.periods[1].excludedDays[?(@.description == 'Prueba')].reason").value("HOLIDAY"))
                .andExpect(jsonPath("$.periods[0].excludedDays[?(@.reason == 'RECESS')]").isNotEmpty())
                .andExpect(jsonPath("$.periods[1].excludedDays[?(@.reason == 'RECESS')]").isEmpty());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM periodo_academico WHERE anio = ? AND eliminado_en IS NULL",
                Integer.class, NEXT)).isEqualTo(3);
    }

    @Test
    @DisplayName("ACAD-RN-03: 409 si los tres ya existen; si falta alguno, completa y ajusta los que hay")
    void completesAPartialYear() throws Exception {
        LocalDate future = LocalDate.now().plusDays(5);
        for (int semester = 0; semester < 3; semester++) {
            jdbc.update("INSERT INTO periodo_academico (anio, cuatrimestre, fecha_inicio, fecha_fin) VALUES (?, ?, ?, ?) "
                            + "ON CONFLICT (anio, cuatrimestre) DO UPDATE SET eliminado_en = NULL, fecha_inicio = excluded.fecha_inicio",
                    NEXT, semester, future, future.plusMonths(3));
        }
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(NEXT)))
                .andExpect(status().isConflict());

        jdbc.update("UPDATE periodo_academico SET eliminado_en = now() WHERE anio = ? AND cuatrimestre = 2", NEXT);
        mockMvc.perform(get(URL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.currentYear").value(CURRENT))
                .andExpect(jsonPath("$.nextYear.loaded").value(false))
                .andExpect(jsonPath("$.years[0].complete").value(false));
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(NEXT)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.periods[0].period.startDate").value(NEXT + "-03-15"));
        mockMvc.perform(get(URL).param("status", "PAST"))
                .andExpect(jsonPath("$.years[?(@.year >= " + NEXT + ")]").isEmpty());
    }

    @Test
    @DisplayName("ACAD-RN-03: 422 con otro año o sin receso válido, 400 si falta una fecha y 403 para el auxiliar")
    void rejectsInvalidRequests() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(NEXT + 1)))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"year\":" + NEXT + "}"))
                .andExpect(status().isBadRequest());
        mockMvcAsAuxiliar("aux-periodos@frc.utn.edu.ar").perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content(body(NEXT))).andExpect(status().isForbidden());
    }

    private static LocalDate nextMonday(LocalDate from) {
        return from.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
    }

    private static String body(int year) {
        return """
                {"year":%1$d,"startDate":"%1$d-03-15","endDate":"%1$d-11-26","recessStart":"%1$d-07-03","recessEnd":"%1$d-08-01"}
                """.formatted(year);
    }
}
