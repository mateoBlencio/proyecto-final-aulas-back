package ar.edu.utn.frc.siga.buildingactivity.repository;

import ar.edu.utn.frc.siga.allocation.model.AllocationSource;
import ar.edu.utn.frc.siga.buildingactivity.dto.BuildingActivityCriteria;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.BuildingActivityDto;
import ar.edu.utn.frc.siga.buildingactivity.dto.response.BuildingActivityDto.BuildingRef;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityType;
import ar.edu.utn.frc.siga.buildingactivity.model.ClassroomRef;
import ar.edu.utn.frc.siga.buildingactivity.model.RoomRequestItemRef;
import ar.edu.utn.frc.siga.common.search.LikePatterns;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.common.util.Zones;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** The rows of the Movimientos screen, projected from {@code actividad_edificio}, and what each user has seen of them. */
@Repository
@RequiredArgsConstructor
public class BuildingActivityRowRepository {

    /** The reader, the buildings they cover and the instant that separates upcoming from past. */
    public record Viewer(String user, BuildingScope scope, Instant now) {
    }

    /**
     * The saved label reads "subject · commission · kind" and any part can be missing. Older rows were saved without the
     * commission, so it falls back to the one of the class.
     */
    private static final String LABEL_PARTS = """
            CROSS JOIN LATERAL (
                SELECT partes[1] AS materia,
                       coalesce(CASE WHEN partes[2] <> ALL (tipos) THEN partes[2] END, (
                           SELECT co.codigo_curso FROM actividad_edificio_clase k
                           JOIN ocurrencia o ON o.id_ocurrencia = k.id_ocurrencia
                           JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico
                           JOIN comision co ON co.id_comision = e.id_comision
                           WHERE k.id_renglon = r.id_renglon LIMIT 1)) AS comision,
                       CASE WHEN cardinality(partes) > 1 AND partes[cardinality(partes)] <> 'Clase'
                                 AND partes[cardinality(partes)] = ANY (tipos) THEN partes[cardinality(partes)] END AS tipo_evento
                FROM (SELECT string_to_array(r.clase, ' · ') AS partes, ARRAY['Clase', 'Parcial', 'Trabajo práctico',
                             'Examen final', 'Conferencia', 'Evento'] AS tipos) etiqueta
            ) dato
            """;

    private static final String ROWS = """
            WITH limite AS (
                SELECT coalesce((SELECT id_ultima_actividad FROM actividad_edificio_visto WHERE usuario = :user), 0) AS id,
                       (SELECT min(r.fecha_revision) FROM usuario u
                        JOIN usuario_aud ua ON ua.id_usuario = u.id_usuario JOIN revinfo r ON r.rev = ua.rev
                        WHERE lower(u.correo) = lower(:user)) AT TIME ZONE 'America/Argentina/Buenos_Aires' AS alta
            ), movimiento AS (
                SELECT r.*, dato.*, a.tipo, a.id_edificio, a.nombre_edificio, a.usuario, a.origen, a.motivo, a.ocurrido_en, a.solicitud,
                       (a.id_actividad_edificio <= limite.id OR a.usuario = :user
                        OR coalesce(a.ocurrido_en <= limite.alta, false)
                        OR EXISTS (SELECT 1 FROM actividad_edificio_renglon_visto v
                                   WHERE v.usuario = :user AND v.id_renglon = r.id_renglon)) AS visto
                FROM actividad_edificio_renglon r
                JOIN actividad_edificio a ON a.id_actividad_edificio = r.id_actividad_edificio
                CROSS JOIN limite
                %s
                WHERE true%s
            ), renglon AS (
                SELECT m.*, c.total, c.quedan, c.proxima, c.ultima,
                       CASE WHEN m.tipo = 'ROOM_REQUEST_TAKEN_OVER' THEN 'TAKEN_OVER'
                            WHEN c.quedan > 0 THEN 'UPCOMING' ELSE 'PAST' END AS pestana
                FROM movimiento m
                CROSS JOIN LATERAL (
                    SELECT count(*) AS total, max(k.fecha) AS ultima,
                           count(*) FILTER (WHERE k.fecha + m.hora_fin > :now) AS quedan,
                           min(k.fecha) FILTER (WHERE k.fecha + m.hora_fin > :now) AS proxima
                    FROM actividad_edificio_clase k WHERE k.id_renglon = m.id_renglon AND k.vigente
                ) c
                WHERE (m.tipo = 'ROOM_REQUEST_TAKEN_OVER' OR c.total > 0)%s
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /**
     * Writes the rows of a saved activity. A class changed again leaves the older row of the same building, unless the
     * room that row gave it is still one of its rooms (a class can have several).
     */
    public void project(Long activityId) {
        MapSqlParameterSource params = new MapSqlParameterSource("activityId", activityId);
        jdbc.update("""
                WITH linea AS (
                    SELECT (l ->> 'occurrenceId')::bigint AS id_ocurrencia, l ->> 'eventLabel' AS clase,
                           (l ->> 'date')::date AS fecha, extract(isodow FROM (l ->> 'date')::date)::smallint AS dia_semana,
                           (l ->> 'startTime')::time AS hora_inicio, (l ->> 'endTime')::time AS hora_fin,
                           nullif(l -> 'fromClassroom', 'null'::jsonb) AS aula_desde,
                           nullif(l -> 'toClassroom', 'null'::jsonb) AS aula_hasta
                    FROM actividad_edificio a CROSS JOIN LATERAL jsonb_array_elements(a.lineas) l
                    WHERE a.id_actividad_edificio = :activityId
                ), renglon AS (
                    INSERT INTO actividad_edificio_renglon
                        (id_actividad_edificio, clase, dia_semana, hora_inicio, hora_fin, aula_desde, aula_hasta)
                    SELECT DISTINCT :activityId::bigint, clase, dia_semana, hora_inicio, hora_fin, aula_desde, aula_hasta
                    FROM linea
                    RETURNING *
                )
                INSERT INTO actividad_edificio_clase (id_renglon, id_ocurrencia, fecha)
                SELECT DISTINCT r.id_renglon, l.id_ocurrencia, l.fecha
                FROM linea l JOIN renglon r
                  ON (r.clase, r.dia_semana, r.hora_inicio, r.hora_fin, r.aula_desde, r.aula_hasta)
                     IS NOT DISTINCT FROM (l.clase, l.dia_semana, l.hora_inicio, l.hora_fin, l.aula_desde, l.aula_hasta)
                """, params);
        jdbc.update("""
                INSERT INTO actividad_edificio_renglon
                    (id_actividad_edificio, clase, fecha, hora_inicio, hora_fin, aula_desde, aula_hasta)
                SELECT id_actividad_edificio, solicitud ->> 'eventLabel', (solicitud ->> 'date')::date,
                       (solicitud ->> 'startTime')::time, (solicitud ->> 'endTime')::time,
                       nullif(solicitud -> 'fromClassroom', 'null'::jsonb), nullif(solicitud -> 'toClassroom', 'null'::jsonb)
                FROM actividad_edificio
                WHERE id_actividad_edificio = :activityId AND tipo = 'ROOM_REQUEST_TAKEN_OVER'
                """, params);
        jdbc.update("""
                UPDATE actividad_edificio_clase c SET vigente = false
                FROM actividad_edificio_renglon r JOIN actividad_edificio a ON a.id_actividad_edificio = r.id_actividad_edificio
                WHERE r.id_renglon = c.id_renglon AND c.vigente
                  AND c.id_ocurrencia IN (SELECT n.id_ocurrencia FROM actividad_edificio_clase n
                                          JOIN actividad_edificio_renglon nr ON nr.id_renglon = n.id_renglon
                                          WHERE nr.id_actividad_edificio = :activityId)
                  AND EXISTS (SELECT 1 FROM actividad_edificio_clase c2
                              JOIN actividad_edificio_renglon r2 ON r2.id_renglon = c2.id_renglon
                              JOIN actividad_edificio a2 ON a2.id_actividad_edificio = r2.id_actividad_edificio
                              WHERE c2.id_ocurrencia = c.id_ocurrencia AND a2.id_edificio = a.id_edificio
                                AND (a2.ocurrido_en, a2.id_actividad_edificio) > (a.ocurrido_en, a.id_actividad_edificio)
                                AND (r2.aula_hasta IS NOT DISTINCT FROM r.aula_hasta
                                     OR NOT EXISTS (SELECT 1 FROM asignacion_aula x WHERE x.id_ocurrencia = c.id_ocurrencia
                                                    AND x.id_aula = (r.aula_hasta ->> 'id')::bigint)))
                """, params);
    }

    public Page<BuildingActivityDto> find(BuildingActivityCriteria criteria, Viewer viewer, Pageable pageable) {
        String order = BuildingActivitySort.toSql(pageable.getSort(), criteria.tab());
        MapSqlParameterSource params = params(viewer);
        String rows = rows(criteria, viewer, params);
        Long total = jdbc.queryForObject(rows + "SELECT count(*) FROM renglon", params, Long.class);
        if (total == null || total <= pageable.getOffset()) {
            return new PageImpl<>(List.of(), pageable, total == null ? 0 : total);
        }
        params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        return new PageImpl<>(jdbc.query(rows + "SELECT * FROM renglon" + order + " LIMIT :limit OFFSET :offset",
                params, this::toDto), pageable, total);
    }

    public Map<BuildingActivityTab, Long> countUnseen(Viewer viewer) {
        MapSqlParameterSource params = params(viewer);
        Map<BuildingActivityTab, Long> counts = new EnumMap<>(BuildingActivityTab.class);
        jdbc.query(rows(new BuildingActivityCriteria(null, null, null, null, null, null, null, false), viewer, params)
                + "SELECT pestana, count(*) AS total FROM renglon GROUP BY pestana", params, rs -> {
            counts.put(BuildingActivityTab.valueOf(rs.getString("pestana")), rs.getLong("total"));
        });
        return counts;
    }

    /** Marks the rows of {@code criteria}; with {@code ids}, only those among them. */
    public int markSeen(BuildingActivityCriteria criteria, Collection<Long> ids, Viewer viewer) {
        MapSqlParameterSource params = params(viewer);
        String rows = rows(criteria, viewer, params);
        String onlyIds = "";
        if (ids != null) {
            onlyIds = " AND id_renglon = ANY (:ids)";
            params.addValue("ids", ids.toArray(Long[]::new));
        }
        return jdbc.update(rows + "INSERT INTO actividad_edificio_renglon_visto (usuario, id_renglon) "
                + "SELECT :user, id_renglon FROM renglon WHERE NOT visto" + onlyIds + " ON CONFLICT DO NOTHING", params);
    }

    private static MapSqlParameterSource params(Viewer viewer) {
        return new MapSqlParameterSource("user", viewer.user())
                .addValue("now", LocalDateTime.ofInstant(viewer.now(), Zones.LOCAL));
    }

    private static String rows(BuildingActivityCriteria criteria, Viewer viewer, MapSqlParameterSource params) {
        StringBuilder movement = new StringBuilder();
        add(movement, params, " AND a.id_edificio = ANY (:buildingIds)", "buildingIds",
                viewer.scope().isUnrestricted() ? null : viewer.scope().buildingIds().toArray(Long[]::new));
        add(movement, params, " AND a.id_edificio = :buildingId", "buildingId", criteria.buildingId());
        add(movement, params, " AND a.ocurrido_en >= :from", "from", startOf(criteria.from()));
        add(movement, params, " AND a.ocurrido_en < :to", "to",
                criteria.to() == null ? null : startOf(criteria.to().plusDays(1)));
        add(movement, params, " AND a.origen = :source", "source",
                criteria.source() == null ? null : criteria.source().name());
        add(movement, params, " AND lower(a.usuario) LIKE lower(:actor) ESCAPE '\\'", "actor", pattern(criteria.actor()));
        add(movement, params, " AND " + LikePatterns.everyWord("q", "r.clase", "dato.comision", "'aula'", "r.aula_desde ->> 'roomNumber'",
                "r.aula_hasta ->> 'roomNumber'", "a.solicitud ->> 'teacherName'", "a.usuario",
                "(SELECT u.nombre || ' ' || u.apellido FROM usuario u WHERE u.correo = a.usuario)"),
                "q", LikePatterns.words(criteria.q()));
        StringBuilder row = new StringBuilder();
        add(row, params, " AND m.visto = :seen", "seen", criteria.seen());
        if (criteria.tab() != null) {
            row.append(switch (criteria.tab()) {
                case UPCOMING -> " AND m.tipo <> 'ROOM_REQUEST_TAKEN_OVER' AND c.quedan > 0";
                case PAST -> " AND m.tipo <> 'ROOM_REQUEST_TAKEN_OVER' AND c.quedan = 0";
                case TAKEN_OVER -> " AND m.tipo = 'ROOM_REQUEST_TAKEN_OVER'";
            });
        }
        return ROWS.formatted(LABEL_PARTS, movement, row);
    }

    private static String pattern(String text) {
        return text == null || text.isBlank() ? null : LikePatterns.containing(text.strip());
    }

    private static OffsetDateTime startOf(LocalDate day) {
        return day == null ? null : day.atStartOfDay(Zones.LOCAL).toInstant().atOffset(ZoneOffset.UTC);
    }

    private static void add(StringBuilder sql, MapSqlParameterSource params, String condition, String name, Object value) {
        if (value != null) {
            sql.append(condition);
            params.addValue(name, value);
        }
    }

    private BuildingActivityDto toDto(ResultSet rs, int row) throws SQLException {
        BuildingActivityTab tab = BuildingActivityTab.valueOf(rs.getString("pestana"));
        boolean takenOver = tab == BuildingActivityTab.TAKEN_OVER;
        LocalDate last = rs.getObject(takenOver ? "fecha" : "ultima", LocalDate.class);
        LocalDate date = tab == BuildingActivityTab.UPCOMING ? rs.getObject("proxima", LocalDate.class) : last;
        return new BuildingActivityDto(rs.getLong("id_renglon"), rs.getLong("id_actividad_edificio"),
                BuildingActivityType.valueOf(rs.getString("tipo")),
                new BuildingRef(rs.getLong("id_edificio"), rs.getString("nombre_edificio")), rs.getString("clase"),
                rs.getString("materia"), rs.getString("comision"), rs.getString("tipo_evento"), date,
                rs.getObject("hora_inicio", LocalTime.class), rs.getObject("hora_fin", LocalTime.class), last,
                rs.getInt(tab == BuildingActivityTab.UPCOMING ? "quedan" : "total"),
                read(rs.getString("aula_desde"), ClassroomRef.class), read(rs.getString("aula_hasta"), ClassroomRef.class),
                AllocationSource.valueOf(rs.getString("origen")), rs.getString("motivo"), rs.getString("usuario"), null, null, null, null,
                rs.getObject("ocurrido_en", OffsetDateTime.class).toInstant(), rs.getBoolean("visto"),
                takenOver ? read(rs.getString("solicitud"), RoomRequestItemRef.class) : null);
    }

    private <T> T read(String json, Class<T> type) {
        return json == null ? null : objectMapper.readValue(json, type);
    }
}
