package ar.edu.utn.frc.siga.buildingactivity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.auth.model.SystemRole;
import ar.edu.utn.frc.siga.buildingactivity.repository.BuildingActivityRowRepository;
import ar.edu.utn.frc.siga.common.security.ScopeType;
import ar.edu.utn.frc.siga.space.model.Building;
import ar.edu.utn.frc.siga.space.model.Classroom;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(IntegrationTestData.class)
@DisplayName("Movimientos: renglones, pestañas y vistos (integración)")
class BuildingActivityRowsIntegrationTest extends AbstractIntegrationTest {

    private static final String URL = "/v1/building-activity";
    private static final String OTHER = "sub@frc.utn.edu.ar";
    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    private IntegrationTestData testData;
    @Autowired
    private BuildingActivityRowRepository rowRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;

    private Building building;
    private Classroom a;
    private Classroom b;
    private Classroom c;
    private MockMvc auxiliary;
    private long occurrence;

    @BeforeEach
    void setUp() {
        building = testData.edificio();
        a = testData.aula(building);
        b = testData.aula(building);
        c = testData.aula(building);
        auxiliary = auxiliaryOf(building);
        occurrence = 1_000_000L + building.getId() * 1000;
    }

    @Test
    @DisplayName("ASIG-RN-08: las clases de la misma operación, materia, día, horario y aulas son un renglón")
    void groupsClassesInOneRow() throws Exception {
        move(OTHER, Instant.now(), line(1, "Física · 1K1", TODAY.plusDays(2), a, b),
                line(2, "Física · 1K1", TODAY.plusDays(9), a, b), line(3, "Física · 1K1", TODAY.plusDays(16), a, b),
                line(4, "Física · 1K1", TODAY.plusDays(3), a, b), line(5, "Química · 1K1", TODAY.plusDays(2), a, c));

        JsonNode rows = rows("UPCOMING");

        assertThat(labels(rows)).containsExactly("Física · 1K1", "Química · 1K1", "Física · 1K1");
        JsonNode first = rows.get(0);
        assertThat(first.get("classCount").asInt()).isEqualTo(3);
        assertThat(first.get("date").asText()).isEqualTo(TODAY.plusDays(2).toString());
        assertThat(first.get("lastDate").asText()).isEqualTo(TODAY.plusDays(16).toString());
        assertThat(first.at("/toClassroom/roomNumber").asInt()).isEqualTo(b.getRoomNumber());
        assertThat(unseen()).containsExactly(3L, 3L, 0L, 0L);
    }

    @Test
    @DisplayName("ASIG-RN-08: un renglón es próximo mientras le quede una clase por terminar y después pasa a Pasados")
    void movesToPastWithItsLastClass() throws Exception {
        move(OTHER, Instant.now(), line(1, "En curso", TODAY.minusDays(7), a, b), line(2, "En curso", TODAY.plusDays(7), a, b));
        move(OTHER, Instant.now(), line(3, "Terminada", TODAY.minusDays(14), a, null), line(4, "Terminada", TODAY.minusDays(7), a, null));

        JsonNode upcoming = rows("UPCOMING");
        assertThat(labels(upcoming)).containsExactly("En curso");
        assertThat(upcoming.get(0).get("classCount").asInt()).isEqualTo(1);
        JsonNode past = rows("PAST");
        assertThat(labels(past)).containsExactly("Terminada");
        assertThat(past.get(0).get("classCount").asInt()).isEqualTo(2);
        assertThat(past.get(0).get("date").asText()).isEqualTo(TODAY.minusDays(7).toString());
        assertThat(past.get(0).get("toClassroom").isNull()).isTrue();
    }

    @Test
    @DisplayName("ASIG-RN-08: si la misma clase se mueve otra vez manda el último, aunque se registre antes")
    void newerMovementSupersedes() throws Exception {
        move(OTHER, Instant.now().plusSeconds(60), line(1, "Primero", TODAY.plusDays(1), a, b), line(2, "Primero", TODAY.plusDays(8), a, b));
        move(OTHER, Instant.now().plusSeconds(120), line(1, "Segundo", TODAY.plusDays(1), b, c));

        assertThat(labels(rows("UPCOMING"))).containsExactly("Segundo", "Primero");
        assertThat(rows("UPCOMING").get(1).get("classCount").asInt()).isEqualTo(1);

        move(OTHER, Instant.now().plusSeconds(90), line(1, "Reentregado tarde", TODAY.plusDays(1), b, a),
                line(2, "Reentregado tarde", TODAY.plusDays(8), b, a));
        assertThat(labels(rows("UPCOMING"))).containsExactly("Segundo", "Reentregado tarde");
        assertThat(unseen()).containsExactly(2L, 2L, 0L, 0L);
    }

    @Test
    @DisplayName("ASIG-RN-08: con dos aulas por clase, mover una no borra el renglón de la que sigue asignada")
    void classWithTwoRooms() throws Exception {
        var sc = testData.materiaYComision();
        Long event = testData.eventoRecurrente(sc.subjectId(), sc.commissionId(), TODAY.plusDays(1).getDayOfWeek(),
                java.time.LocalTime.of(8, 0), 60, TODAY.plusDays(1), TODAY.plusDays(1), 20);
        Long real = jdbc.queryForObject("SELECT id_ocurrencia FROM ocurrencia WHERE id_evento_academico = ?", Long.class, event);
        occurrence = real - 1;
        jdbc.update("INSERT INTO asignacion_aula (id_ocurrencia, id_aula, origen) VALUES (?, ?, 'MANUAL')", real, a.getId());

        move(OTHER, Instant.now().minusSeconds(60), line(1, "A", TODAY.plusDays(1), null, a), line(1, "B", TODAY.plusDays(1), null, b));
        move(OTHER, Instant.now(), line(1, "C", TODAY.plusDays(1), b, c));

        assertThat(labels(rows("UPCOMING"))).containsExactlyInAnyOrder("A", "C");
    }

    @Test
    @DisplayName("ASIG-RN-08: abrir la pantalla no marca; se marca por id o por pestaña, y solo lo del alcance")
    void marksByIdOrTab() throws Exception {
        move(OTHER, Instant.now(), line(1, "Uno", TODAY.plusDays(1), a, b), line(2, "Dos", TODAY.plusDays(2), a, b),
                line(3, "Pasado", TODAY.minusDays(1), a, b));
        assertThat(unseen()).containsExactly(3L, 2L, 1L, 0L);
        JsonNode upcoming = rows("UPCOMING");
        assertThat(unseen()).as("listar no marca").containsExactly(3L, 2L, 1L, 0L);

        MockMvc stranger = auxiliaryOf(testData.edificio());
        seen(stranger, "{\"ids\":[" + upcoming.get(0).get("id") + "]}", 204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM actividad_edificio_renglon_visto WHERE id_renglon = ?",
                Integer.class, upcoming.get(0).get("id").asLong())).isZero();

        seen(auxiliary, "{\"ids\":[" + upcoming.get(0).get("id") + ",999999999]}", 204);
        assertThat(unseen()).containsExactly(2L, 1L, 1L, 0L);
        assertThat(labels(rows("UPCOMING", "seen", "false"))).containsExactly("Dos");
        seen(auxiliary, "{\"tab\":\"UPCOMING\"}", 204);
        assertThat(unseen()).containsExactly(1L, 0L, 1L, 0L);
        seen(auxiliary, "{\"ids\":[1],\"tab\":\"PAST\"}", 400);
        seen(auxiliary, "{}", 400);
    }

    @Test
    @DisplayName("ASIG-RN-08: lo propio, lo anterior al alta del usuario y lo ya marcado en la versión anterior cuentan como vistos")
    void whatCountsAsSeenFromTheStart() throws Exception {
        String email = "aux-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        MockMvc own = mockMvcAsScoped(email, SystemRole.AUXILIAR_AULICO, ScopeType.BUILDING, building.getId());
        move(email, Instant.now(), line(1, "Propio", TODAY.plusDays(1), a, b));
        move(OTHER, Instant.now().minusSeconds(86_400), line(2, "Antes del alta", TODAY.plusDays(2), a, b));
        long marked = move(OTHER, Instant.now(), line(3, "Marca anterior", TODAY.plusDays(3), a, b));
        assertThat(labels(rows(own, "UPCOMING", "seen", "false"))).containsExactly("Marca anterior");

        jdbc.update("INSERT INTO actividad_edificio_visto (usuario, id_ultima_actividad) VALUES (?, ?) "
                + "ON CONFLICT (usuario) DO UPDATE SET id_ultima_actividad = excluded.id_ultima_actividad", email, marked);
        assertThat(rows(own, "UPCOMING", "seen", "false")).isEmpty();
        move(OTHER, Instant.now(), line(4, "Nuevo", TODAY.plusDays(4), a, b));
        assertThat(labels(rows(own, "UPCOMING", "seen", "false"))).containsExactly("Nuevo");
    }

    @Test
    @DisplayName("busca por clase, aula y autor, y filtra por fecha local, origen y edificio")
    void searchesAndFilters() throws Exception {
        String known = "known-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        mockMvcAs(known, SystemRole.ADMINISTRADOR);
        move(known, Instant.parse("2026-03-10T02:00:00Z"), line(1, "Análisis Matemático", TODAY.plusDays(1), a, b));
        move(OTHER, Instant.now(), line(2, "Química", TODAY.plusDays(2), a, c));

        assertThat(labels(rows("UPCOMING", "q", "analisis"))).containsExactly("Análisis Matemático");
        assertThat(labels(rows("UPCOMING", "q", c.getRoomNumber().toString()))).containsExactly("Química");
        assertThat(labels(rows("UPCOMING", "q", "fixture user"))).containsExactly("Análisis Matemático");
        assertThat(labels(rows("UPCOMING", "q", "user matematico"))).containsExactly("Análisis Matemático");
        assertThat(labels(rows("UPCOMING", "q", "aula " + c.getRoomNumber()))).containsExactly("Química");
        assertThat(rows("UPCOMING", "q", "%")).isEmpty();
        assertThat(labels(rows("UPCOMING", "actor", "KNOWN-"))).containsExactly("Análisis Matemático");
        assertThat(labels(rows("UPCOMING", "to", "2026-03-09"))).containsExactly("Análisis Matemático");
        assertThat(rows("UPCOMING", "to", "2026-03-08")).isEmpty();
        assertThat(rows("UPCOMING", "source", "AUTOMATIC")).isEmpty();
        assertThat(rows("UPCOMING", "q", "analisis").get(0).get("actorFullName").asText()).isEqualTo("Fixture User");
        assertThat(rows("UPCOMING", "q", "analisis").get(0).get("actorId").asLong()).isPositive();
        JsonNode unknown = rows("UPCOMING", "q", "quimica").get(0);
        for (String field : List.of("actorFullName", "actorId", "photoVersion", "avatar")) {
            assertThat(unknown.get(field).isNull()).as(field).isTrue();
        }
        auxiliary.perform(get(URL)).andExpect(status().isBadRequest());
        auxiliary.perform(get(URL).param("tab", "UPCOMING").param("buildingId", testData.edificio().getId().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ordena toda la lista por lo que muestra cada columna, con los vacíos al final")
    void sortsByVisibleColumns() throws Exception {
        String known = "zz-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar";
        mockMvcAs(known, SystemRole.ADMINISTRADOR);
        a.setRoomNumber(9);
        b.setRoomNumber(10);
        c.setRoomNumber(101);
        move(known, Instant.now(), line(1, "química · 2K1 · Parcial", TODAY.plusDays(3), a, null, 8));
        move("sistema", Instant.now(), line(2, "Álgebra · 1K9", TODAY.plusDays(2), b, a, 14));
        move("aaa@frc.utn.edu.ar", Instant.now(), line(3, "Física", TODAY.plusDays(1), c, b, 10));
        String quimica = "química · 2K1 · Parcial";
        String algebra = "Álgebra · 1K9";

        assertSorted("date", List.of("Física", algebra, quimica), List.of(quimica, algebra, "Física"));
        assertSorted("time", List.of(quimica, "Física", algebra), List.of(algebra, "Física", quimica));
        assertSorted("subject", List.of(algebra, "Física", quimica), List.of(quimica, "Física", algebra));
        assertSorted("commission", List.of(algebra, quimica, "Física"), List.of(quimica, algebra, "Física"));
        assertSorted("from", List.of(quimica, algebra, "Física"), List.of("Física", algebra, quimica));
        assertSorted("to", List.of(algebra, "Física", quimica), List.of("Física", algebra, quimica));
        assertSorted("author", List.of("Física", quimica, algebra), List.of(algebra, quimica, "Física"));
        assertThat(labels(rows("UPCOMING", "sort", "subject,asc", "size", "1", "page", "1"))).containsExactly("Física");
        auxiliary.perform(get(URL).param("tab", "UPCOMING").param("sort", "clase")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("en Pasados la fecha ordena por la última clase, y sin orden pedido va lo último registrado primero")
    void sortsPastByLastClass() throws Exception {
        move(OTHER, Instant.now().minusSeconds(60), line(1, "Reciente", TODAY.minusDays(1), a, b));
        move(OTHER, Instant.now(), line(2, "Vieja", TODAY.minusDays(30), a, b));

        assertThat(labels(rows("PAST"))).containsExactly("Vieja", "Reciente");
        assertThat(labels(rows("PAST", "sort", "date,desc"))).containsExactly("Reciente", "Vieja");
        assertThat(labels(rows("PAST", "sort", "date,asc"))).containsExactly("Vieja", "Reciente");
    }

    @Test
    @DisplayName("ASIG-RN-08: la comisión es la de la clase aunque la etiqueta guardada no la tenga, y el tipo nunca ocupa su lugar")
    void resolvesTheCommissionApartFromTheKind() throws Exception {
        var sc = testData.materiaYComision();
        Long event = testData.eventoRecurrente(sc.subjectId(), sc.commissionId(), TODAY.plusDays(1).getDayOfWeek(),
                java.time.LocalTime.of(8, 0), 60, TODAY.plusDays(1), TODAY.plusDays(1), 20);
        String course = jdbc.queryForObject("SELECT codigo_curso FROM comision WHERE id_comision = ?", String.class, sc.commissionId());
        occurrence = jdbc.queryForObject("SELECT id_ocurrencia FROM ocurrencia WHERE id_evento_academico = ?", Long.class, event) - 1;
        move(OTHER, Instant.now(), line(1, "Física · Clase", TODAY.plusDays(1), a, b));
        move(OTHER, Instant.now(), line(900_002, "Química · Parcial", TODAY.plusDays(2), a, b),
                line(900_003, "Álgebra · 1K9 · Trabajo práctico", TODAY.plusDays(3), a, b),
                line(900_004, "Conferencia", TODAY.plusDays(4), a, b), line(900_005, "Biología · 1Z1", TODAY.plusDays(5), a, b));

        assertThat(rows("UPCOMING").valueStream().map(row -> List.of(row.get("subjectName").asText(),
                row.get("commissionCode").isNull() ? "-" : row.get("commissionCode").asText(),
                row.get("eventKind").isNull() ? "-" : row.get("eventKind").asText()))).containsExactly(
                List.of("Física", course, "-"), List.of("Química", "-", "Parcial"),
                List.of("Álgebra", "1K9", "Trabajo práctico"), List.of("Conferencia", "-", "-"), List.of("Biología", "1Z1", "-"));
        assertThat(labels(rows("UPCOMING", "sort", "commission,asc"))).last().isIn("Química · Parcial", "Conferencia");
        assertThat(labels(rows("UPCOMING", "q", "fisica " + course))).containsExactly("Física · Clase");
    }

    private void assertSorted(String field, List<String> ascending, List<String> descending) throws Exception {
        assertThat(labels(rows("UPCOMING", "sort", field + ",asc"))).as(field + " asc")
                .containsExactlyElementsOf(ascending);
        assertThat(labels(rows("UPCOMING", "sort", field + ",desc"))).as(field + " desc")
                .containsExactlyElementsOf(descending);
    }

    private String line(int offset, String label, LocalDate date, Classroom from, Classroom to, int hour) {
        return line(offset, label, date, from, to).replace("08:00:00", "%02d:00:00".formatted(hour))
                .replace("09:30:00", "%02d:30:00".formatted(hour + 1));
    }

    private String line(int offset, String label, LocalDate date, Classroom from, Classroom to) {
        return "{\"occurrenceId\":%d,\"eventLabel\":\"%s\",\"date\":\"%s\",\"startTime\":\"08:00:00\",\"endTime\":\"09:30:00\",\"fromClassroom\":%s,\"toClassroom\":%s}"
                .formatted(occurrence + offset, label, date, room(from), room(to));
    }

    private String room(Classroom classroom) {
        return classroom == null ? "null" : "{\"id\":%d,\"roomNumber\":%d,\"buildingId\":%d,\"buildingName\":\"X\"}"
                .formatted(classroom.getId(), classroom.getRoomNumber(), building.getId());
    }

    private long move(String actor, Instant at, String... lines) {
        Long id = jdbc.queryForObject("INSERT INTO actividad_edificio (id_edificio, nombre_edificio, operacion_id, usuario, "
                        + "origen, ocurrido_en, lineas) VALUES (?, 'X', ?, ?, 'MANUAL', ?, ?::jsonb) RETURNING id_actividad_edificio",
                Long.class, building.getId(), UUID.randomUUID().toString(), actor, OffsetDateTime.ofInstant(at, ZoneOffset.UTC),
                "[" + String.join(",", lines) + "]");
        rowRepository.project(id);
        return id;
    }

    private MockMvc auxiliaryOf(Building scope) {
        return mockMvcAsScoped("aux-" + IntegrationTestData.nextSeq() + "@frc.utn.edu.ar", SystemRole.AUXILIAR_AULICO,
                ScopeType.BUILDING, scope.getId());
    }

    private void seen(MockMvc client, String body, int expected) throws Exception {
        client.perform(post(URL + "/seen").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    /** The menu count followed by UPCOMING, PAST and TAKEN_OVER. */
    private List<Long> unseen() throws Exception {
        JsonNode body = objectMapper.readTree(auxiliary.perform(get(URL + "/unseen-count")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        return List.of(body.get("count").asLong(), body.at("/tabs/0/count").asLong(), body.at("/tabs/1/count").asLong(),
                body.at("/tabs/2/count").asLong());
    }

    private JsonNode rows(String tab, String... params) throws Exception {
        return rows(auxiliary, tab, params);
    }

    private JsonNode rows(MockMvc client, String tab, String... params) throws Exception {
        var request = get(URL).param("tab", tab);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return objectMapper.readTree(client.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).get("content");
    }

    private static List<String> labels(JsonNode rows) {
        return rows.valueStream().map(row -> row.get("eventLabel").asText()).toList();
    }
}
