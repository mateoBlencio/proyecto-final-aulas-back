package ar.edu.utn.frc.siga.roomrequest.specification;

import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;

/** Public sort names of the tray and the column each one reads. Only these reach the query. */
public final class RoomRequestItemSort {

    private static final Map<String, String> COLUMNS = Map.of(
            "id", "id_item",
            "date", "fecha",
            "startTime", "hora_inicio",
            "createdAt", "creado_en",
            "derivedAt", "fecha_derivacion",
            "decidedAt", "fecha_decision",
            "referenceDate", "fecha_referencia",
            "closedOn", "cerrado_el");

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
