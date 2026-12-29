package ar.edu.utn.frc.siga.roomrequest.repository;

import ar.edu.utn.frc.siga.common.search.LikePatterns;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestItemFilter;
import ar.edu.utn.frc.siga.roomrequest.dto.RoomRequestTrayCriteria;
import ar.edu.utn.frc.siga.roomrequest.dto.response.RoomRequestTraySummaryDto.TabCount;
import ar.edu.utn.frc.siga.roomrequest.model.ClosureReason;
import ar.edu.utn.frc.siga.roomrequest.model.ItemOccurrence;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestStatus;
import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestTab;
import ar.edu.utn.frc.siga.roomrequest.specification.RoomRequestItemSort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** The tray as each user sees it: which tab an item is in, its date, whether it already happened and whether it was seen. */
@Repository
@RequiredArgsConstructor
public class RoomRequestTrayRepository {

    /** The reader and the instant everything is measured against, so a page and its counts agree. */
    public record Viewer(String user, boolean auxiliary, Instant now) {
    }

    public record ItemState(Long itemId, LocalDate referenceDate, boolean occurred, ClosureReason closureReason,
                            LocalDate closedOn, boolean seen) {
    }

    /** {@code creado_en} has no zone and Hibernate writes it in UTC; {@code revinfo.fecha_revision} is local time. */
    private static final String LOCAL = " AT TIME ZONE 'America/Argentina/Buenos_Aires'";

    private static final String ITEMS = """
            WITH inicio AS (
                SELECT greatest((SELECT desde FROM solicitud_item_visto_inicio),
                                (SELECT min(r.fecha_revision) FROM usuario u
                                 JOIN usuario_aud ua ON ua.id_usuario = u.id_usuario JOIN revinfo r ON r.rev = ua.rev
                                 WHERE lower(u.correo) = lower(:user))""" + LOCAL + """
            ) AS desde
            ), pedidos AS (
                SELECT i.id_item, i.estado, i.fecha, i.hora_inicio, i.fecha_derivacion, i.fecha_decision, i.decidido_por,
                       s.creado_en, v.visto_en, s.tipo_solicitud, s.docente_nombre, s.id_materia, m.nombre AS materia,
                       co.codigo_curso AS curso,
                       coalesce(i.fecha, cursada.proxima, cursada.ultima) AS fecha_referencia,
                       coalesce(i.fecha, cursada.ultima) AS ultima_fecha,
                       coalesce(CASE WHEN i.fecha IS NOT NULL
                                     THEN coalesce(i.fecha + i.hora_inicio + make_interval(mins => i.duracion_minutos),
                                                   i.fecha + interval '1 day')
                                     ELSE cursada.fin END <= :now, false) AS ocurrido,
                       CASE WHEN :auxiliary THEN i.fecha_derivacion ELSE i.creado_en AT TIME ZONE 'UTC' END AS llegada
                FROM solicitud_aula_item i
                JOIN solicitud_aula s ON s.id_solicitud = i.id_solicitud
                LEFT JOIN materia m ON m.id_materia = s.id_materia
                LEFT JOIN comision co ON co.id_comision = i.id_comision
                LEFT JOIN solicitud_item_visto v ON v.id_item = i.id_item AND v.usuario = :user
                LEFT JOIN LATERAL (
                    SELECT min(o.fecha) FILTER (WHERE o.fecha + e.hora_inicio + make_interval(mins => e.duracion_minutos) > :now) AS proxima,
                           max(o.fecha) AS ultima,
                           max(o.fecha + e.hora_inicio + make_interval(mins => e.duracion_minutos)) AS fin
                    FROM ocurrencia o JOIN evento_academico e ON e.id_evento_academico = o.id_evento_academico
                    WHERE o.id_evento_academico = i.id_evento_recurrente
                ) cursada ON i.fecha IS NULL
                WHERE true%s
            ), bandeja AS (
                SELECT p.*,
                       CASE p.estado
                           WHEN 'DERIVED_TO_BUILDING' THEN CASE WHEN :auxiliary THEN 'TO_RESOLVE' ELSE 'DERIVED' END
                           WHEN 'NOTIFIED' THEN 'NOTIFIED'
                           WHEN 'CANCELLED' THEN 'CLOSED'
                           WHEN 'RESOLVED' THEN CASE WHEN p.ocurrido THEN 'CLOSED' ELSE 'RESOLVED' END
                           ELSE 'TO_RESOLVE' END AS pestana,
                       CASE WHEN p.estado = 'CANCELLED'
                            THEN CASE WHEN p.decidido_por = 'SISTEMA' THEN 'EXPIRED' ELSE 'CANCELLED' END END AS motivo_cierre,
                       CASE WHEN p.estado = 'CANCELLED' THEN (p.fecha_decision""" + LOCAL + """
            )::date
                            WHEN p.estado = 'RESOLVED' AND p.ocurrido THEN p.ultima_fecha END AS cerrado_el,
                       (p.llegada <= inicio.desde OR coalesce(p.visto_en >= p.llegada, false)) AS visto
                FROM pedidos p CROSS JOIN inicio
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public Page<ItemState> find(RoomRequestItemFilter filter, Viewer viewer, Pageable pageable) {
        String orderBy = RoomRequestItemSort.toSql(pageable.getSort());
        Query query = query(filter, viewer);
        Long total = jdbc.queryForObject(query.sql("SELECT count(*)"), query.params, Long.class);
        if (total == null || total <= pageable.getOffset()) {
            return new PageImpl<>(List.of(), pageable, total == null ? 0 : total);
        }
        query.params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        return new PageImpl<>(jdbc.query(query.sql("SELECT *") + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset",
                query.params, RoomRequestTrayRepository::toState), pageable, total);
    }

    public ItemState findState(Long itemId, Viewer viewer) {
        Query query = query(RoomRequestItemFilter.of(null, null, null, null, null, null, true, null, null, null, null), viewer);
        query.params.addValue("itemId", itemId);
        return jdbc.queryForObject(query.sql("SELECT *") + " AND id_item = :itemId", query.params,
                RoomRequestTrayRepository::toState);
    }

    private static ItemState toState(ResultSet rs, int row) throws SQLException {
        String closureReason = rs.getString("motivo_cierre");
        return new ItemState(rs.getLong("id_item"), rs.getObject("fecha_referencia", LocalDate.class),
                rs.getBoolean("ocurrido"), closureReason == null ? null : ClosureReason.valueOf(closureReason),
                rs.getObject("cerrado_el", LocalDate.class), rs.getBoolean("visto"));
    }

    public Map<RoomRequestStatus, Long> countByStatus(RoomRequestItemFilter filter, Viewer viewer) {
        Query query = query(filter, viewer);
        Map<RoomRequestStatus, Long> counts = new EnumMap<>(RoomRequestStatus.class);
        jdbc.query(query.sql("SELECT estado, count(*) AS total") + " GROUP BY estado", query.params, rs -> {
            counts.put(RoomRequestStatus.valueOf(rs.getString("estado")), rs.getLong("total"));
        });
        return counts;
    }

    public Map<RoomRequestTab, TabCount> countByTab(RoomRequestItemFilter filter, Viewer viewer) {
        Query query = query(filter, viewer);
        Map<RoomRequestTab, TabCount> counts = new EnumMap<>(RoomRequestTab.class);
        jdbc.query(query.sql("SELECT pestana, count(*) AS total, count(*) FILTER (WHERE NOT visto) AS sin_ver")
                + " GROUP BY pestana", query.params, rs -> {
            RoomRequestTab tab = RoomRequestTab.valueOf(rs.getString("pestana"));
            counts.put(tab, new TabCount(tab, rs.getLong("total"), rs.getLong("sin_ver")));
        });
        return counts;
    }

    /** By closing date in CLOSED and by reference date in the other tabs; items without a date come under null. */
    public Map<LocalDate, Long> countByDate(RoomRequestItemFilter filter, Viewer viewer) {
        String date = filter.tray().tab() == RoomRequestTab.CLOSED ? "cerrado_el" : "fecha_referencia";
        Query query = query(filter, viewer);
        Map<LocalDate, Long> counts = new HashMap<>();
        jdbc.query(query.sql("SELECT " + date + " AS dia, count(*) AS total") + " GROUP BY 1", query.params, rs -> {
            counts.put(rs.getObject("dia", LocalDate.class), rs.getLong("total"));
        });
        return counts;
    }

    /** Marks what the filter returns; with {@code ids}, only those among it. */
    public int markSeen(RoomRequestItemFilter filter, Collection<Long> ids, Viewer viewer) {
        Query query = query(filter, viewer);
        String onlyIds = "";
        if (ids != null) {
            onlyIds = " AND id_item = ANY (:ids)";
            query.params.addValue("ids", ids.toArray(Long[]::new));
        }
        query.params.addValue("seenAt", viewer.now().atOffset(ZoneOffset.UTC));
        return jdbc.update(query.cte + "INSERT INTO solicitud_item_visto (usuario, id_item, visto_en)"
                + " SELECT :user, id_item, :seenAt" + query.from + " AND NOT visto" + onlyIds
                + " ON CONFLICT (usuario, id_item) DO UPDATE SET visto_en = excluded.visto_en", query.params);
    }

    private record Query(String cte, String from, MapSqlParameterSource params) {
        String sql(String select) {
            return cte + select + from;
        }
    }

    private static Query query(RoomRequestItemFilter filter, Viewer viewer) {
        MapSqlParameterSource params = new MapSqlParameterSource("user", viewer.user())
                .addValue("auxiliary", viewer.auxiliary())
                .addValue("now", LocalDateTime.ofInstant(viewer.now(), Zones.LOCAL));
        return new Query(ITEMS.formatted(itemConditions(filter, params)),
                " FROM bandeja WHERE true" + trayConditions(filter.tray(), params), params);
    }

    private static String itemConditions(RoomRequestItemFilter filter, MapSqlParameterSource params) {
        StringBuilder sql = new StringBuilder();
        addIn(sql, params, "s.tipo_solicitud", "types", filter.types());
        addIn(sql, params, "i.estado", "statuses", filter.statuses());
        add(sql, params, " AND s.ambito = :scope", "scope", filter.scope() == null ? null : filter.scope().name());
        add(sql, params, " AND s.id_materia = :subjectId", "subjectId", filter.subjectId());
        // Items tied to a class day instead of a date never expire by date, so the range does not exclude them.
        add(sql, params, " AND (i.fecha IS NULL OR i.fecha >= :dateFrom)", "dateFrom", filter.dateFrom());
        add(sql, params, " AND (i.fecha IS NULL OR i.fecha <= :dateTo)", "dateTo", filter.dateTo());
        // Same rule as RoomRequestItem.requiresSpecialAssignment().
        add(sql, params, " AND (i.requiere_computadoras OR i.software_requerido IS NOT NULL"
                + " OR coalesce(i.requiere_usuarios_examen, false)) = :special", "special", filter.requiresSpecialAssignment());
        add(sql, params, " AND i.id_edificio_derivado = :derivedBuildingId", "derivedBuildingId", filter.derivedBuildingId());
        add(sql, params, " AND i.id_edificio_derivado = ANY (:buildingIds)", "buildingIds",
                filter.restrictToBuildingIds() == null ? null : filter.restrictToBuildingIds().toArray(Long[]::new));
        add(sql, params, " AND (i.id_edificio_devuelto IS NOT NULL) = :returned", "returned", filter.wasReturned());
        add(sql, params, " AND ((SELECT count(DISTINCT a.orden) FROM solicitud_item_asignacion a"
                + " WHERE a.id_item = i.id_item) BETWEEN 1 AND i.cantidad_aulas - 1) = :partial", "partial", filter.partiallyResolved());
        add(sql, params, " AND " + LikePatterns.everyWord("q", "s.docente_nombre", "m.nombre", "co.codigo_curso"), "q",
                LikePatterns.words(filter.tray().q()));
        return sql.toString();
    }

    private static String trayConditions(RoomRequestTrayCriteria tray, MapSqlParameterSource params) {
        StringBuilder sql = new StringBuilder();
        add(sql, params, " AND pestana = :tab", "tab", tray.tab() == null ? null : tray.tab().name());
        add(sql, params, " AND ocurrido = :occurred", "occurred",
                tray.occurrence() == null ? null : tray.occurrence() == ItemOccurrence.PAST);
        add(sql, params, " AND motivo_cierre = :closureReason", "closureReason",
                tray.closureReason() == null ? null : tray.closureReason().name());
        add(sql, params, " AND visto = :seen", "seen", tray.seen());
        return sql.toString();
    }

    private static void add(StringBuilder sql, MapSqlParameterSource params, String condition, String name, Object value) {
        if (value != null) {
            sql.append(condition);
            params.addValue(name, value);
        }
    }

    private static void addIn(StringBuilder sql, MapSqlParameterSource params, String column, String name,
                              Set<? extends Enum<?>> values) {
        if (values != null && !values.isEmpty()) {
            sql.append(" AND ").append(column).append(" IN (:").append(name).append(")");
            params.addValue(name, new ArrayList<>(values.stream().map(Enum::name).toList()));
        }
    }
}
