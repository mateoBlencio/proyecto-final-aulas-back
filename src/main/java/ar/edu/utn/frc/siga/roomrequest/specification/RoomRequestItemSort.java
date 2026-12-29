package ar.edu.utn.frc.siga.roomrequest.specification;

import ar.edu.utn.frc.siga.common.search.LikePatterns;
import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;

/**
 * Public sort names of the tray and the expression each one reads. Only these reach the query. {@code type} and
 * {@code status} follow the alphabetical order of the Spanish labels on screen, not the enum names.
 */
public final class RoomRequestItemSort {

    private static final Map<String, String> COLUMNS = Map.ofEntries(
            Map.entry("id", "id_item"),
            Map.entry("date", "fecha"),
            Map.entry("startTime", "hora_inicio"),
            Map.entry("createdAt", "creado_en"),
            Map.entry("derivedAt", "fecha_derivacion"),
            Map.entry("decidedAt", "fecha_decision"),
            Map.entry("referenceDate", "fecha_referencia"),
            Map.entry("closedOn", "cerrado_el"),
            Map.entry("subject", LikePatterns.normalized("materia")),
            Map.entry("teacher", LikePatterns.normalized("docente_nombre")),
            Map.entry("commission", """
                    coalesce(curso, CASE WHEN tipo_solicitud = 'PARTIAL_EXAM_OFF_SCHEDULE' AND fecha IS NOT NULL THEN (
                        SELECT c.codigo_curso FROM evento_academico e
                        JOIN evento_recurrente r ON r.id_evento_academico = e.id_evento_academico
                        JOIN comision c ON c.id_comision = e.id_comision
                        WHERE e.id_materia = bandeja.id_materia AND e.habilitado_siga
                          AND (r.fecha_fin IS NULL OR r.fecha_fin >= bandeja.fecha)
                        ORDER BY e.id_comision LIMIT 1) END)"""),
            Map.entry("type", """
                    CASE tipo_solicitud WHEN 'ONE_TIME_ROOM_CHANGE' THEN 1 WHEN 'REGULAR_ROOM_CHANGE' THEN 2
                        WHEN 'CONFERENCE' THEN 3 WHEN 'FINAL_EXAM' THEN 4 WHEN 'OTHER' THEN 5
                        WHEN 'PARTIAL_EXAM_IN_CLASS' THEN 6 WHEN 'PARTIAL_EXAM_OFF_SCHEDULE' THEN 7 END"""),
            Map.entry("status", """
                    CASE WHEN motivo_cierre = 'EXPIRED' THEN 7
                        ELSE CASE estado WHEN 'CANCELLED' THEN 1 WHEN 'DERIVED_TO_BUILDING' THEN 2
                            WHEN 'IN_EVALUATION' THEN 3 WHEN 'NOTIFIED' THEN 4 WHEN 'NEW' THEN 5
                            WHEN 'RESOLVED' THEN 6 END END"""));

    private RoomRequestItemSort() {
    }

    /** Items without a value go last in both directions, and the id breaks ties. */
    public static String toSql(Sort sort) {
        String requested = sort.stream().map(RoomRequestItemSort::translate).collect(Collectors.joining(", "));
        if (sort.getOrderFor("id") != null) {
            return requested;
        }
        return requested.isEmpty() ? "id_item ASC" : requested + ", id_item ASC";
    }

    private static String translate(Sort.Order order) {
        String column = COLUMNS.get(order.getProperty());
        if (column == null) {
            throw new InvalidRoomRequestException("Campo de ordenamiento inválido: '" + order.getProperty()
                    + "'. Válidos: " + new TreeSet<>(COLUMNS.keySet()));
        }
        return column + (order.isAscending() ? " ASC" : " DESC") + " NULLS LAST";
    }
}
