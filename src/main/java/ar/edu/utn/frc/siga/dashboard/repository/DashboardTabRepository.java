package ar.edu.utn.frc.siga.dashboard.repository;

import ar.edu.utn.frc.siga.common.security.BuildingScope;
import ar.edu.utn.frc.siga.dashboard.model.AllocationUnitRow;
import ar.edu.utn.frc.siga.dashboard.model.ClassroomRow;
import ar.edu.utn.frc.siga.dashboard.model.ClosedRequestsRow;
import ar.edu.utn.frc.siga.dashboard.model.EventRow;
import ar.edu.utn.frc.siga.dashboard.model.ReleaseRow;
import ar.edu.utn.frc.siga.dashboard.model.RoomChangeRow;
import ar.edu.utn.frc.siga.dashboard.model.RoomRequestHistory;
import ar.edu.utn.frc.siga.dashboard.model.RoomRequestRow;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read model of the dashboard tabs, in native SQL like {@link DashboardReadRepository}. */
@Repository
@RequiredArgsConstructor
public class DashboardTabRepository {

    /** The building an item counts in: the one it was derived to or, without one, that of its first room. */
    private static final String ITEM_BUILDING = """
            coalesce(i.id_edificio_derivado,
                     (SELECT c.id_edificio FROM solicitud_item_asignacion ia JOIN aula c ON c.id_aula = ia.id_aula
                      WHERE ia.id_item = i.id_item ORDER BY ia.orden, ia.id_item_asignacion LIMIT 1))""";

    /** What a restricted reader counts: items of its buildings, without the ones still in NEW. */
    private static final String ITEM_IN_SCOPE =
            "(:unrestricted OR (i.estado <> 'NEW' AND " + ITEM_BUILDING + " IN (:buildingIds)))";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public List<ClassroomRow> findClassrooms(Long buildingId) {
        return jdbc.query("""
                SELECT id_aula, numero, capacidad, id_edificio FROM aula
                WHERE id_edificio = :id AND eliminado_en IS NULL ORDER BY numero, id_aula
                """, new MapSqlParameterSource("id", buildingId), (rs, i) -> toClassroom(rs));
    }

    public Optional<ClassroomRow> findClassroom(Long id) {
        return jdbc.query("""
                SELECT c.id_aula, c.numero, c.capacidad, c.id_edificio
                FROM aula c JOIN edificio b ON b.id_edificio = c.id_edificio AND b.eliminado_en IS NULL
                WHERE c.id_aula = :id AND c.eliminado_en IS NULL
                """, new MapSqlParameterSource("id", id), (rs, i) -> toClassroom(rs)).stream().findFirst();
    }

    public List<AllocationUnitRow> findUnitsOfClassroom(Long classroomId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT a.id_asignacion, a.id_aula, c.id_edificio, a.origen, o.fecha,
                       e.id_evento_academico, e.hora_inicio, e.duracion_minutos, e.cantidad_inscriptos, c.capacidad
                FROM asignacion_aula a
                JOIN ocurrencia o ON o.id_ocurrencia = a.id_ocurrencia AND o.estado <> 'ROOM_RELEASED'
                JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico
                JOIN aula c ON c.id_aula = a.id_aula
                WHERE a.id_aula = :id AND o.fecha BETWEEN :from AND :to
                  AND NOT EXISTS (SELECT 1 FROM evento_academico_suspendido s
                                  WHERE s.id_evento_academico = o.id_evento_academico AND o.fecha >= s.fecha_baja)
                ORDER BY o.fecha
                """, range(from, to).addValue("id", classroomId), (rs, i) -> DashboardReadRepository.toUnit(rs));
    }

    public List<EventRow> findEvents(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT e.id_evento_academico, coalesce(m.nombre, u.descripcion, 'Evento') AS materia,
                       c.codigo_curso, u.fecha
                FROM evento_academico e
                LEFT JOIN materia m ON m.id_materia = e.id_materia
                LEFT JOIN comision c ON c.id_comision = e.id_comision
                LEFT JOIN evento_unico u ON u.id_evento_academico = e.id_evento_academico
                WHERE e.id_evento_academico = ANY (:ids)
                """, new MapSqlParameterSource("ids", ids.toArray(Long[]::new)),
                (rs, i) -> new EventRow(rs.getLong("id_evento_academico"), rs.getString("materia"),
                        rs.getString("codigo_curso"), rs.getObject("fecha", LocalDate.class)));
    }

    /** One row per operation and event. With a restricted scope, the ones that left or reached its buildings. */
    public List<RoomChangeRow> findRoomChanges(LocalDate from, LocalDate to, BuildingScope scope) {
        if (seesNothing(scope)) {
            return List.of();
        }
        return jdbc.query("""
                SELECT ca.id_evento_academico, (min(ca.ocurrido_en) AT TIME ZONE :zone)::date AS fecha,
                       bool_or(ca.rol_autor = 'ADMINISTRADOR') AS administrador
                FROM cambio_aula ca
                WHERE ca.ocurrido_en >= :from::timestamp AT TIME ZONE :zone
                  AND ca.ocurrido_en < (:to::date + 1)::timestamp AT TIME ZONE :zone
                  AND (:unrestricted OR EXISTS (SELECT 1 FROM aula a
                                                WHERE a.id_aula IN (ca.id_aula_desde, ca.id_aula_hasta)
                                                  AND a.id_edificio IN (:buildingIds)))
                GROUP BY ca.operacion_id, ca.id_evento_academico
                """, scoped(range(from, to), scope),
                (rs, i) -> new RoomChangeRow(rs.getLong("id_evento_academico"), rs.getObject("fecha", LocalDate.class),
                        rs.getBoolean("administrador")));
    }

    /** Empty when the history is whole. */
    public Optional<LocalDate> roomChangesCompleteSince() {
        return jdbc.query("SELECT completo_desde FROM cambio_aula_reconstruccion WHERE completo_desde IS NOT NULL",
                (rs, i) -> rs.getObject("completo_desde", LocalDate.class)).stream().findFirst();
    }

    /** Items received in the range that point to a class of the course, per class. */
    public Map<Long, Integer> countRequestsByEvent(LocalDate from, LocalDate to, BuildingScope scope) {
        if (seesNothing(scope)) {
            return Map.of();
        }
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.query("SELECT i.id_evento_recurrente, count(*) AS total " + RECEIVED + " AND " + ITEM_IN_SCOPE
                        + " AND i.id_evento_recurrente IS NOT NULL GROUP BY i.id_evento_recurrente",
                scoped(range(from, to), scope), rs -> {
                    counts.put(rs.getLong("id_evento_recurrente"), rs.getInt("total"));
                });
        return counts;
    }

    /** {@code creado_en} has no zone and Hibernate writes it in UTC. */
    private static final String RECEIVED = """
            FROM solicitud_aula_item i JOIN solicitud_aula s ON s.id_solicitud = i.id_solicitud
            WHERE s.creado_en >= :from::timestamp AT TIME ZONE :zone AT TIME ZONE 'UTC'
              AND s.creado_en < (:to::date + 1)::timestamp AT TIME ZONE :zone AT TIME ZONE 'UTC'
            """;

    /**
     * Classes whose room was given back by a person, with the minutes another class used that room at that time.
     */
    public List<ReleaseRow> findReleases(LocalDate from, LocalDate to, BuildingScope scope) {
        if (seesNothing(scope)) {
            return List.of();
        }
        return jdbc.query("""
                WITH ocupada AS MATERIALIZED (
                    SELECT o2.fecha, a2.id_aula, e2.hora_inicio, e2.duracion_minutos
                    FROM ocurrencia o2
                    JOIN asignacion_aula a2 ON a2.id_ocurrencia = o2.id_ocurrencia
                    JOIN evento_academico e2 ON e2.id_evento_academico = o2.id_evento_academico
                    WHERE o2.fecha BETWEEN :from AND :to AND o2.estado <> 'ROOM_RELEASED'
                )
                SELECT o.motivo_liberacion, o.fecha, e.duracion_minutos,
                       least(e.duracion_minutos, coalesce(sum(greatest(0, extract(epoch FROM
                           least(e.hora_inicio + e.duracion_minutos * interval '1 minute',
                                 x.hora_inicio + x.duracion_minutos * interval '1 minute')
                           - greatest(e.hora_inicio, x.hora_inicio)) / 60))
                           FILTER (WHERE x.id_aula IS NOT NULL), 0))::bigint AS reusados
                FROM ocurrencia o
                JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico
                JOIN aula c ON c.id_aula = o.id_aula_anterior
                LEFT JOIN ocupada x ON x.fecha = o.fecha AND x.id_aula = o.id_aula_anterior
                WHERE o.estado = 'ROOM_RELEASED' AND o.motivo_liberacion IN ('VIRTUAL_CLASS', 'CANCELLED', 'OTHER')
                  AND o.fecha BETWEEN :from AND :to AND (:unrestricted OR c.id_edificio IN (:buildingIds))
                GROUP BY o.id_ocurrencia, e.id_evento_academico
                """, scoped(range(from, to), scope),
                (rs, i) -> new ReleaseRow(rs.getString("motivo_liberacion"), rs.getObject("fecha", LocalDate.class),
                        rs.getLong("duracion_minutos"), rs.getLong("reusados")));
    }

    /** Items received in the range. An item cancelled by the system is EXPIRED. */
    public List<RoomRequestRow> findRequests(LocalDate from, LocalDate to, BuildingScope scope) {
        if (seesNothing(scope)) {
            return List.of();
        }
        return jdbc.query("SELECT i.id_item, s.tipo_solicitud, i.id_evento_recurrente, s.creado_en AT TIME ZONE 'UTC' AS creado_en, "
                        + "i.fecha_notificacion, i.fecha_aceptacion, "
                        + "CASE WHEN i.estado = 'CANCELLED' AND i.decidido_por = 'SISTEMA' THEN 'EXPIRED' ELSE i.estado END "
                        + "AS estado, " + ITEM_BUILDING + " AS id_edificio " + RECEIVED + " AND " + ITEM_IN_SCOPE,
                scoped(range(from, to), scope),
                (rs, i) -> new RoomRequestRow(rs.getLong("id_item"), rs.getString("tipo_solicitud"), rs.getString("estado"),
                        (Long) rs.getObject("id_edificio"), (Long) rs.getObject("id_evento_recurrente"),
                        instant(rs, "creado_en"), instant(rs, "fecha_notificacion"), instant(rs, "fecha_aceptacion")));
    }

    /** What happened to the items, from their audit, which is never archived. */
    public RoomRequestHistory findHistory(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return new RoomRequestHistory(0, 0, 0, 0, 0, 0);
        }
        return jdbc.queryForObject("""
                WITH pasos AS (
                    SELECT id_item, estado, aceptado_por, id_edificio_derivado AS edificio,
                           lag(estado) OVER w AS estado_previo, lag(id_edificio_derivado) OVER w AS edificio_previo
                    FROM solicitud_aula_item_aud WHERE id_item = ANY (:ids)
                    WINDOW w AS (PARTITION BY id_item ORDER BY rev))
                SELECT count(*) FILTER (WHERE estado_previo = 'NOTIFIED' AND estado = 'RESOLVED'
                                          AND aceptado_por = 'SISTEMA') AS por_plazo,
                       count(*) FILTER (WHERE estado_previo = 'NOTIFIED' AND estado = 'RESOLVED'
                                          AND aceptado_por IS DISTINCT FROM 'SISTEMA') AS confirmadas,
                       count(*) FILTER (WHERE estado_previo = 'NOTIFIED' AND estado = 'IN_EVALUATION') AS reabiertas,
                       count(DISTINCT id_item) FILTER (WHERE edificio IS NOT NULL) AS derivadas,
                       count(DISTINCT id_item) FILTER (WHERE edificio_previo IS NOT NULL AND edificio IS NULL
                                                         AND estado = 'NEW') AS devueltas,
                       count(DISTINCT id_item) FILTER (WHERE edificio_previo IS NOT NULL AND edificio IS NULL
                                                         AND estado <> 'NEW') AS retomadas
                FROM pasos
                """, new MapSqlParameterSource("ids", itemIds.toArray(Long[]::new)),
                (rs, i) -> new RoomRequestHistory(rs.getInt("por_plazo"), rs.getInt("confirmadas"),
                        rs.getInt("reabiertas"), rs.getInt("derivadas"), rs.getInt("devueltas"), rs.getInt("retomadas")));
    }

    /** Resolved by acceptance date and expired by decision date, from January 1st of {@code fromYear}. */
    public List<ClosedRequestsRow> countClosedByYear(int fromYear, BuildingScope scope) {
        if (seesNothing(scope)) {
            return List.of();
        }
        return jdbc.query("""
                SELECT extract(YEAR FROM t.cierre AT TIME ZONE :zone)::int AS anio,
                       count(*) FILTER (WHERE t.estado = 'RESOLVED') AS resueltos,
                       count(*) FILTER (WHERE t.estado = 'CANCELLED') AS vencidos
                FROM (SELECT i.estado,
                             CASE WHEN i.estado = 'RESOLVED' THEN i.fecha_aceptacion ELSE i.fecha_decision END AS cierre
                      FROM solicitud_aula_item i
                      WHERE (i.estado = 'RESOLVED' OR (i.estado = 'CANCELLED' AND i.decidido_por = 'SISTEMA'))
                        AND %s) t
                WHERE t.cierre >= :from::timestamp AT TIME ZONE :zone
                GROUP BY 1
                """.formatted(ITEM_IN_SCOPE), scoped(new MapSqlParameterSource("zone", clock.getZone().getId())
                        .addValue("from", LocalDate.of(fromYear, 1, 1)), scope),
                (rs, i) -> new ClosedRequestsRow(rs.getInt("anio"), rs.getLong("resueltos"), rs.getLong("vencidos")));
    }

    private MapSqlParameterSource range(LocalDate from, LocalDate to) {
        return new MapSqlParameterSource().addValue("from", from).addValue("to", to)
                .addValue("zone", clock.getZone().getId());
    }

    private static boolean seesNothing(BuildingScope scope) {
        return !scope.isUnrestricted() && scope.buildingIds().isEmpty();
    }

    /** The id list is never empty so the generated IN clause stays valid. */
    private static MapSqlParameterSource scoped(MapSqlParameterSource params, BuildingScope scope) {
        return params.addValue("unrestricted", scope.isUnrestricted())
                .addValue("buildingIds", scope.isUnrestricted() ? Set.of(-1L) : scope.buildingIds());
    }

    private static ClassroomRow toClassroom(ResultSet rs) throws SQLException {
        return new ClassroomRow(rs.getLong("id_aula"), (Integer) rs.getObject("numero"),
                (Integer) rs.getObject("capacidad"), rs.getLong("id_edificio"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
