package ar.edu.utn.frc.siga.auth.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "usuario_foto")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class UserPhoto {

    @Id
    @Column(name = "id_usuario")
    private Long userId;

    @Column(name = "contenido", nullable = false)
    private byte[] content;

    @Column(name = "content_type", nullable = false, length = 50)
    private String contentType;

    @Column(name = "actualizado_en", nullable = false)
    private Instant updatedAt;
}
