package ar.edu.utn.frc.siga.auth.model;

import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import ar.edu.utn.frc.siga.common.dto.AvatarDto;
import java.util.stream.Stream;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;

@Entity
@Audited
@Table(name = "usuario")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_usuario")
    private Long id;

    // Unicidad sin distinguir mayúsculas: índice uq_usuario_correo_lower (V65), que JPA no puede declarar.
    @Column(name = "correo", nullable = false, length = 150)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Builder.Default
    @Column(name = "habilitado", nullable = false)
    private Boolean enabled = true;

    @Column(name = "nombre", nullable = false, length = 100)
    private String firstName;

    @Column(name = "apellido", nullable = false, length = 100)
    private String lastName;

    @Column(name = "foto_actualizada_en")
    private Instant photoUpdatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "avatar_estilo", length = 30)
    private AvatarStyle avatarStyle;

    @Column(name = "avatar_semilla", length = 64)
    private String avatarSeed;

    @Column(name = "sesiones_cerradas_en")
    private Instant sessionsClosedAt;

    public AvatarDto getAvatar() {
        return AvatarDto.of(avatarStyle, avatarSeed);
    }

    public Long getPhotoVersion() {
        return photoUpdatedAt == null ? null : photoUpdatedAt.toEpochMilli();
    }

    @NotAudited
    @Column(name = "ultimo_ingreso", insertable = false, updatable = false)
    private Instant lastLoginAt;

    @NotAudited
    @Column(name = "recorrido_visto_en")
    private Instant tourSeenAt;

    @Builder.Default
    @NotAudited
    @OneToMany(mappedBy = "user", fetch = FetchType.EAGER)
    private List<RoleAssignment> roleAssignments = new ArrayList<>();


    /** Null if both parts are missing. */
    public static String fullName(String firstName, String lastName) {
        return Stream.of(firstName, lastName).filter(part -> part != null && !part.isBlank())
                .reduce((first, last) -> first + " " + last).orElse(null);
    }
}
