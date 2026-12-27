package ar.edu.utn.frc.siga.roomrequest.repository;

import ar.edu.utn.frc.siga.roomrequest.model.RoomRequestDecisionKind;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Decisions taken on a request item, rebuilt by comparing each audit row with the previous one: the item itself only
 * keeps the last decision.
 */
@Repository
@RequiredArgsConstructor
public class RoomRequestDecisionRepository {

    public record Decision(RoomRequestDecisionKind kind, Instant date, String email, boolean automatic, String reason) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    /** Oldest first. Returning and taking over do not stamp the item, so their author and date are the revision's. Before V74 a reopening
     *  wrote its reason in motivo_decision. */
    public List<Decision> findByItemId(Long itemId) {
        return jdbc.query("""
                WITH pasos AS (
                    SELECT a.rev, a.estado, a.id_edificio_derivado AS edificio, a.decidido_por, a.fecha_decision,
                           a.motivo_decision, a.motivo_reapertura, a.motivo_devolucion,
                           r.usuario, r.fecha_revision AT TIME ZONE 'America/Argentina/Buenos_Aires' AS fecha_revision,
                           lag(a.estado) OVER w AS estado_previo, lag(a.id_edificio_derivado) OVER w AS edificio_previo,
                           a.fecha_decision IS DISTINCT FROM lag(a.fecha_decision) OVER w AS decidio
                    FROM solicitud_aula_item_aud a JOIN revinfo r ON r.rev = a.rev
                    WHERE a.id_item = :itemId AND a.revtype <> 2
                    WINDOW w AS (ORDER BY a.rev)
                ), decisiones AS (
                    SELECT p.*, CASE
                        WHEN edificio_previo IS NOT NULL AND edificio IS NULL
                            THEN CASE WHEN estado = 'NEW' THEN 'RETURNED' ELSE 'TAKEN_OVER' END
                        WHEN NOT decidio THEN NULL
                        WHEN estado = 'DERIVED_TO_BUILDING' THEN 'DERIVED'
                        WHEN estado = 'NOTIFIED' THEN 'NOTIFIED'
                        WHEN estado = 'RESOLVED' THEN 'ACCEPTED'
                        WHEN estado = 'CANCELLED' THEN 'CANCELLED'
                        WHEN estado = 'IN_EVALUATION' AND estado_previo IN ('NOTIFIED', 'RESOLVED') THEN 'REOPENED'
                        WHEN estado = 'IN_EVALUATION' THEN 'ASSIGNED' END AS tipo
                    FROM pasos p)
                SELECT tipo,
                       CASE WHEN decidio THEN fecha_decision ELSE fecha_revision END AS fecha,
                       CASE WHEN decidio THEN decidido_por ELSE usuario END AS autor,
                       CASE tipo WHEN 'RETURNED' THEN motivo_devolucion
                                 WHEN 'TAKEN_OVER' THEN motivo_devolucion
                                 WHEN 'REOPENED' THEN coalesce(motivo_reapertura, motivo_decision)
                                 WHEN 'ASSIGNED' THEN motivo_decision
                                 WHEN 'CANCELLED' THEN motivo_decision END AS motivo
                FROM decisiones WHERE tipo IS NOT NULL ORDER BY rev
                """, new MapSqlParameterSource("itemId", itemId), (rs, i) -> {
            String author = rs.getString("autor");
            boolean automatic = "SISTEMA".equals(author);
            return new Decision(RoomRequestDecisionKind.valueOf(rs.getString("tipo")),
                    rs.getObject("fecha", OffsetDateTime.class).toInstant(), automatic ? null : author, automatic,
                    rs.getString("motivo"));
        });
    }
}
