package ar.edu.utn.frc.siga.audit.dto.response;

import java.time.LocalDateTime;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.audit.model.RevisionKind;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record RevisionDto<T>(
        Integer revision,
        LocalDateTime date,
        String user,
        @Schema(description = "Nombre y apellido del usuario. Null si user es null o el usuario ya no existe.")
        String userFullName,
        @Schema(description = "Quién hizo el cambio, con su foto o avatar. Null en los mismos casos que userFullName.")
        AuditUser author,
        RevisionKind kind,
        T snapshot,
        @JsonIgnore Object entityId) {
}
