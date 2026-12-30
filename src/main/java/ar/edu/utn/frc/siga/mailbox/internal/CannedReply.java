package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import ar.edu.utn.frc.siga.mailbox.dto.request.CannedReplyRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.CannedReplyDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "correo_respuesta_predefinida")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CannedReply extends TimestampedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_correo_respuesta_predefinida")
    private Long id;

    @Column(name = "nombre", nullable = false, length = 80)
    private String name;

    @Column(name = "cuerpo", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "modificado_por", nullable = false, length = 150)
    private String modifiedBy;

    CannedReply(CannedReplyRequestDto reply, String author) {
        update(reply, author);
    }

    void update(CannedReplyRequestDto reply, String author) {
        this.name = reply.name().strip();
        this.body = OutgoingHtml.clean(reply.body());
        this.modifiedBy = author;
    }

    CannedReplyDto toDto() {
        return new CannedReplyDto(id, name, body);
    }
}
