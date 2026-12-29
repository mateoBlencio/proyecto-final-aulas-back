package ar.edu.utn.frc.siga.auth.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "usuario_recorrido")
@IdClass(TourView.Key.class)
@Getter
@NoArgsConstructor
public class TourView {

    @Id
    @Column(name = "id_usuario")
    private Long userId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "seccion", length = 30)
    private TourSection section;

    @Column(name = "visto_en", nullable = false)
    private Instant seenAt;

    public record Key(Long userId, TourSection section) implements Serializable {
    }
}
