package ar.edu.utn.frc.siga.academic.model;

import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record ExcludedDay(LocalDate date, ExcludedDayReason reason, String description) {
}
