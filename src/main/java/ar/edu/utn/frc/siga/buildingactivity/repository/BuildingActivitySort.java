package ar.edu.utn.frc.siga.buildingactivity.repository;

import ar.edu.utn.frc.siga.buildingactivity.model.BuildingActivityTab;
import ar.edu.utn.frc.siga.common.search.LikePatterns;
import ar.edu.utn.frc.siga.common.util.Paging;
import java.util.Map;
import org.springframework.data.domain.Sort;

/** Public sort names of Movimientos and the expression behind what each column shows. Only these reach the query. */
final class BuildingActivitySort {

    private static final String NEWEST_FIRST = "ocurrido_en DESC, id_renglon DESC";
    private static final String NEXT_CLASS_FIRST = "proxima, hora_inicio, clase, id_renglon";

    private static final Map<String, String> COLUMNS = Map.of(
            "date", "",
            "time", "hora_inicio",
            "subject", LikePatterns.normalized("""
                    coalesce(nullif(concat_ws(', ', materia, tipo_evento), ''), 'Pedido #' || (solicitud ->> 'id'), 'Clase sin datos')"""),
            "commission", "comision",
            "from", "(aula_desde ->> 'roomNumber')::int",
            "to", "(aula_hasta ->> 'roomNumber')::int",
            "author", LikePatterns.normalized("""
                    CASE WHEN origen = 'SYSACAD' THEN 'SysAcad' WHEN renglon.usuario = 'sistema' THEN 'SIGA'
                        ELSE coalesce((SELECT u.nombre || ' ' || u.apellido FROM usuario u
                                       WHERE u.correo = renglon.usuario), renglon.usuario) END"""));

    private BuildingActivitySort() {
    }

    /** Rows without a value go last in both directions, and the order of the tab breaks ties. */
    static String toSql(Sort sort, BuildingActivityTab tab) {
        Paging.requireSortable(sort, COLUMNS.keySet());
        StringBuilder sql = new StringBuilder(" ORDER BY ");
        for (Sort.Order order : sort) {
            String direction = (order.isAscending() ? " ASC" : " DESC") + " NULLS LAST, ";
            if (order.getProperty().equals("date")) {
                sql.append(dateOf(tab)).append(direction).append("hora_inicio").append(direction);
            } else {
                sql.append(COLUMNS.get(order.getProperty())).append(direction);
            }
        }
        return sql.append(tab == BuildingActivityTab.UPCOMING ? NEXT_CLASS_FIRST : NEWEST_FIRST).toString();
    }

    private static String dateOf(BuildingActivityTab tab) {
        return switch (tab) {
            case UPCOMING -> "proxima";
            case PAST -> "ultima";
            case TAKEN_OVER -> "fecha";
        };
    }
}
