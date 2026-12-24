package ar.edu.utn.frc.siga.occupancy.model;

import ar.edu.utn.frc.siga.common.model.TimestampedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

import java.time.Instant;

@Entity
@Audited
@Table(name = "aula_camara")
@Getter
@SuperBuilder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClassroomCamera extends TimestampedEntity {

    @Id
    @Column(name = "id_aula")
    private Long classroomId;

    @NotAudited
    @Column(name = "url_cifrada", nullable = false)
    private String encryptedUrl;

    @NotAudited
    @Column(name = "url_enmascarada", nullable = false)
    private String maskedUrl;

    @Column(name = "conexion_verificada", nullable = false)
    private boolean connectionVerified;

    @Column(name = "url_actualizada_en", nullable = false)
    private Instant urlUpdatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public void replaceUrl(String encryptedUrl, String maskedUrl, boolean connectionVerified, Instant now) {
        this.encryptedUrl = encryptedUrl;
        this.maskedUrl = maskedUrl;
        this.connectionVerified = connectionVerified;
        this.urlUpdatedAt = now;
    }
}
