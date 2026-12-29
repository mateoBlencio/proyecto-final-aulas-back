package ar.edu.utn.frc.siga.auth.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateUserRequestDto(
        @NotBlank @Email @Size(max = 150) String email,
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @Size(max = 50) List<@Valid @NotNull AssignRoleRequestDto> initialRoles) {

    public CreateUserRequestDto {
        initialRoles = initialRoles == null ? List.of() : initialRoles;
    }
}
