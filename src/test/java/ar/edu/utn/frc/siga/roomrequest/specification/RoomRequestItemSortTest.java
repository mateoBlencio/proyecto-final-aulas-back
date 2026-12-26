package ar.edu.utn.frc.siga.roomrequest.specification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.siga.roomrequest.exception.InvalidRoomRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

@DisplayName("RoomRequestItemSort")
class RoomRequestItemSortTest {

    @Test
    @DisplayName("traduce los nombres públicos a columnas, con los vacíos al final y el id como desempate")
    void translatesNamesAndAddsTiebreaker() {
        assertThat(RoomRequestItemSort.toSql(Sort.by(Sort.Order.desc("closedOn"), Sort.Order.asc("referenceDate"))))
                .isEqualTo("cerrado_el DESC NULLS LAST, fecha_referencia ASC NULLS LAST, id_item ASC");
        assertThat(RoomRequestItemSort.toSql(Sort.by("createdAt"))).isEqualTo("creado_en ASC NULLS LAST, id_item ASC");
    }

    @Test
    @DisplayName("sin orden pedido queda el id, y si ya se pidió el id no se repite")
    void tiebreakerIsNotDuplicated() {
        assertThat(RoomRequestItemSort.toSql(Sort.unsorted())).isEqualTo("id_item ASC");
        assertThat(RoomRequestItemSort.toSql(Sort.by(Sort.Direction.DESC, "id"))).isEqualTo("id_item DESC NULLS LAST");
    }

    @Test
    @DisplayName("un campo que no está en la lista da 400 y no llega a la consulta")
    void unknownFieldIsRejected() {
        assertThatThrownBy(() -> RoomRequestItemSort.toSql(Sort.by("id_item; DROP TABLE usuario")))
                .isInstanceOf(InvalidRoomRequestException.class)
                .hasMessageContaining("DROP TABLE");
    }
}
