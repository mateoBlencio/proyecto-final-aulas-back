package ar.edu.utn.frc.siga.academic.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record CreateHolidayRequestDto(
        @NotNull LocalDate date,
        @NotBlank @Size(max = 255) String description
) {
}
