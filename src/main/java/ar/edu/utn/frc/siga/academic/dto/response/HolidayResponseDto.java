package ar.edu.utn.frc.siga.academic.dto.response;

import ar.edu.utn.frc.siga.academic.model.HolidayOrigin;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record HolidayResponseDto(LocalDate date, String description, HolidayOrigin origin) {
}
