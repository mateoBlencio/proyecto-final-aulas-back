package ar.edu.utn.frc.siga.audit.repository;

import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** People and room requests affected by a set of revisions, read from the audit tables. */
@Repository
@RequiredArgsConstructor
public class AuditReferenceRepository {

    /** One of {@code userId} and {@code roomRequestNumber} is null. */
    public record Reference(int revision, String operationId, String auditTable, String recordId, Long userId,
                            Long roomRequestNumber) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    /** References of the given revisions and of every revision of the given operations. */
    public List<Reference> find(Collection<Integer> revisions, Collection<String> operationIds) {
        if (revisions.isEmpty() && operationIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("revisions", revisions.isEmpty() ? null : revisions)
                .addValue("operations", operationIds.isEmpty() ? null : operationIds);
        return jdbc.query("""
                WITH revs AS MATERIALIZED (
                    SELECT rev, operacion_id FROM revinfo WHERE rev IN (:revisions)
                    UNION
                    SELECT rev, operacion_id FROM revinfo WHERE operacion_id IN (:operations))
                SELECT r.rev, r.operacion_id, 'usuario_aud' AS tabla, x.id_usuario AS id_registro,
                       x.id_usuario, NULL::bigint AS id_item
                  FROM revs r JOIN usuario_aud x ON x.rev = r.rev
                UNION ALL
                SELECT r.rev, r.operacion_id, 'usuario_rol_aud', x.id_usuario_rol, x.id_usuario, NULL
                  FROM revs r JOIN usuario_rol_aud x ON x.rev = r.rev
                UNION ALL
                SELECT r.rev, r.operacion_id, 'solicitud_aula_item_aud', x.id_item, NULL, x.id_item
                  FROM revs r JOIN solicitud_aula_item_aud x ON x.rev = r.rev
                UNION ALL
                SELECT r.rev, r.operacion_id, 'solicitud_aula_preferencia_aud', x.id_preferencia, NULL, x.id_item
                  FROM revs r JOIN solicitud_aula_preferencia_aud x ON x.rev = r.rev
                UNION ALL
                SELECT r.rev, r.operacion_id, 'solicitud_item_asignacion_aud', x.id_item_asignacion, NULL, x.id_item
                  FROM revs r JOIN solicitud_item_asignacion_aud x ON x.rev = r.rev
                """, params, (rs, rowNum) -> new Reference(rs.getInt("rev"), rs.getString("operacion_id"),
                rs.getString("tabla"), rs.getString("id_registro"), rs.getObject("id_usuario", Long.class),
                rs.getObject("id_item", Long.class)));
    }
}
