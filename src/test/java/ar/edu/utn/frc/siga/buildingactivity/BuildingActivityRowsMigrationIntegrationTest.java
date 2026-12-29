package ar.edu.utn.frc.siga.buildingactivity;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Migración V92 de renglones de Movimientos (integración)")
class BuildingActivityRowsMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Test
    @DisplayName("parte las actividades existentes en renglones, deja vigente la última y conserva lo ya visto")
    void splitsExistingActivities() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("91").load().migrate();
        jdbc.update("INSERT INTO usuario (correo, password_hash, nombre, apellido) VALUES ('marco@frc.utn.edu.ar', 'x', 'M', 'M'), "
                + "('nunca@frc.utn.edu.ar', 'x', 'N', 'N')");
        jdbc.update("INSERT INTO edificio (id_edificio, nombre, codigo_edificio) VALUES (1, 'Central', 1)");
        activity(jdbc, 1, "ALLOCATION_CHANGE", "[" + line(10, "2026-10-05", 1, 2) + "," + line(11, "2026-10-12", 1, 2) + "]");
        activity(jdbc, 2, "ALLOCATION_CHANGE", "[" + line(11, "2026-10-12", 2, 3) + "]");
        activity(jdbc, 3, "ROOM_REQUEST_TAKEN_OVER", "[]");
        jdbc.update("INSERT INTO actividad_edificio_visto (usuario, id_ultima_actividad) VALUES ('marco@frc.utn.edu.ar', 1)");

        Flyway.configure().dataSource(dataSource).target("92").load().migrate();

        assertThat(jdbc.queryForList("SELECT r.id_actividad_edificio || ' ' || c.id_ocurrencia || ' ' || c.vigente "
                + "FROM actividad_edificio_clase c JOIN actividad_edificio_renglon r USING (id_renglon) ORDER BY 1", String.class))
                .containsExactly("1 10 true", "1 11 false", "2 11 true");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM actividad_edificio_renglon", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT usuario || ' ' || id_ultima_actividad FROM actividad_edificio_visto ORDER BY 1",
                String.class)).containsExactly("marco@frc.utn.edu.ar 1", "nunca@frc.utn.edu.ar 3");
    }

    private static void activity(JdbcTemplate jdbc, int id, String type, String lines) {
        jdbc.update("INSERT INTO actividad_edificio (id_actividad_edificio, id_edificio, nombre_edificio, operacion_id, usuario, "
                + "origen, ocurrido_en, tipo, lineas) VALUES (?, 1, 'Central', ?, 'sub', 'MANUAL', now(), ?, ?::jsonb)",
                id, "op-" + id, type, lines);
    }

    private static String line(int occurrence, String date, int from, int to) {
        return "{\"occurrenceId\":%d,\"eventLabel\":\"Física\",\"date\":\"%s\",\"startTime\":\"08:00:00\",\"endTime\":\"09:30:00\",\"fromClassroom\":{\"id\":%d},\"toClassroom\":{\"id\":%d}}"
                .formatted(occurrence, date, from, to);
    }
}
