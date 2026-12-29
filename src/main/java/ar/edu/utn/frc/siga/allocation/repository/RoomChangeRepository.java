package ar.edu.utn.frc.siga.allocation.repository;

import java.time.LocalDate;
import ar.edu.utn.frc.siga.common.security.BuildingScope;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/** Room changes made by people: how many operations moved each event from one room to another. */
@Repository
@RequiredArgsConstructor
public class RoomChangeRepository {

    public record Move(Long eventId, Long fromClassroomId, Long toClassroomId) {
    }

    public record RevisionRange(int from, int to) {
    }

    private static final String ROLE_OF_USER = """
            CASE WHEN EXISTS (SELECT 1 FROM usuario u JOIN usuario_rol ur ON ur.id_usuario = u.id_usuario
                              WHERE lower(u.correo) = lower(%s) AND ur.rol = 'ADMINISTRADOR')
                 THEN 'ADMINISTRADOR' ELSE 'AUXILIAR_AULICO' END""";

    private static final String ZONE = "America/Argentina/Buenos_Aires";

    private final NamedParameterJdbcTemplate jdbc;

    public void record(String operationId, String actor, Instant occurredAt, Collection<Move> moves) {
        jdbc.batchUpdate("""
                INSERT INTO cambio_aula (operacion_id, id_evento_academico, id_aula_desde, id_aula_hasta, usuario,
                                         rol_autor, ocurrido_en)
                VALUES (:operationId, :eventId, :from, :to, :actor, %s, :occurredAt)
                ON CONFLICT DO NOTHING
                """.formatted(ROLE_OF_USER.formatted(":actor")),
                moves.stream().map(move -> new MapSqlParameterSource()
                        .addValue("operationId", operationId)
                        .addValue("eventId", move.eventId())
                        .addValue("from", move.fromClassroomId())
                        .addValue("to", move.toClassroomId())
                        .addValue("actor", actor)
                        .addValue("occurredAt", occurredAt.atOffset(ZoneOffset.UTC)))
                        .toArray(SqlParameterSource[]::new));
    }

    /**
     * Only events with at least one change, made between both dates if given. With a restricted scope, changes that
     * left or reached its buildings.
     */
    public Map<Long, Integer> countByEvent(Collection<Long> eventIds, BuildingScope scope, LocalDate from,
                                           LocalDate to) {
        if (eventIds.isEmpty() || (!scope.isUnrestricted() && scope.buildingIds().isEmpty())) {
            return Map.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource("eventIds", eventIds.toArray(Long[]::new));
        String filters = "";
        if (from != null) {
            filters += " AND ca.ocurrido_en >= :from::timestamp AT TIME ZONE :zone";
            params.addValue("from", from).addValue("zone", ZONE);
        }
        if (to != null) {
            filters += " AND ca.ocurrido_en < (:to::date + 1)::timestamp AT TIME ZONE :zone";
            params.addValue("to", to).addValue("zone", ZONE);
        }
        if (!scope.isUnrestricted()) {
            filters += """
                     AND EXISTS (SELECT 1 FROM aula a WHERE a.id_aula IN (ca.id_aula_desde, ca.id_aula_hasta)
                                   AND a.id_edificio IN (:buildingIds))
                    """;
            params.addValue("buildingIds", scope.buildingIds());
        }
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.query("""
                SELECT ca.id_evento_academico, count(DISTINCT ca.operacion_id) AS cambios
                FROM cambio_aula ca
                WHERE ca.id_evento_academico = ANY (:eventIds)
                """ + filters + " GROUP BY ca.id_evento_academico", params,
                rs -> {
                    counts.put(rs.getLong("id_evento_academico"), rs.getInt("cambios"));
                });
        return counts;
    }

    /** Takes the next revisions to rebuild and keeps them locked; empty when done or when another instance has them. */
    public Optional<RevisionRange> lockNextRevisions(int batchSize) {
        return jdbc.query("""
                SELECT proxima_rev, least(ultima_rev, proxima_rev + :batchSize - 1) AS hasta
                FROM cambio_aula_reconstruccion WHERE proxima_rev <= ultima_rev FOR UPDATE SKIP LOCKED
                """, new MapSqlParameterSource("batchSize", batchSize),
                (rs, i) -> new RevisionRange(rs.getInt("proxima_rev"), rs.getInt("hasta"))).stream().findFirst();
    }

    /** Rebuilds the changes of those revisions from the audit, with the role each author has now. */
    public int rebuild(RevisionRange range) {
        MapSqlParameterSource params = new MapSqlParameterSource("from", range.from()).addValue("to", range.to());
        int inserted = jdbc.update("""
                INSERT INTO cambio_aula (operacion_id, id_evento_academico, id_aula_desde, id_aula_hasta, usuario,
                                         rol_autor, ocurrido_en)
                SELECT DISTINCT coalesce(r.operacion_id, 'rev-' || r.rev), o.id_evento_academico, anterior.id_aula,
                       a.id_aula, r.usuario, %s,
                       r.fecha_revision AT TIME ZONE 'America/Argentina/Buenos_Aires'
                FROM asignacion_aula_aud a
                JOIN revinfo r ON r.rev = a.rev AND r.usuario IS NOT NULL AND r.tipo_actor = 'HUMAN'
                JOIN ocurrencia o ON o.id_ocurrencia = a.id_ocurrencia
                CROSS JOIN LATERAL (SELECT p.id_aula FROM asignacion_aula_aud p
                                    WHERE p.id_asignacion = a.id_asignacion AND p.rev < a.rev
                                    ORDER BY p.rev DESC LIMIT 1) anterior
                WHERE a.rev BETWEEN :from AND :to AND a.revtype = 1 AND a.origen NOT IN ('SYSACAD', 'IMPORTED')
                  AND a.id_aula <> anterior.id_aula
                ON CONFLICT DO NOTHING
                """.formatted(ROLE_OF_USER.formatted("r.usuario")), params);
        jdbc.update("UPDATE cambio_aula_reconstruccion SET proxima_rev = :to + 1", params);
        return inserted;
    }
}
