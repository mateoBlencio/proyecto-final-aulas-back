package ar.edu.utn.frc.siga.academic.dto.response;

import ar.edu.utn.frc.siga.common.model.UnavailableReason;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record CommissionResponseDto(
        Long id,
        String courseCode,
        AcademicPeriodResponseDto academicPeriod,
        UnavailableReason unavailableReason,
        List<SpecialtySummaryDto> specialties,
        boolean currentInSysacad
) {

    public CommissionResponseDto(Long id, String courseCode, AcademicPeriodResponseDto academicPeriod,
            UnavailableReason unavailableReason) {
        this(id, courseCode, academicPeriod, unavailableReason, null, true);
    }

    /** Year of study derived from the first digit of courseCode (1-9); null otherwise (e.g. TEST, EXAMEN, 0D0). */
    @JsonProperty("yearLevel")
    public Integer yearLevel() {
        return yearLevelOf(courseCode);
    }

    public static Integer yearLevelOf(String courseCode) {
        if (courseCode == null || courseCode.isEmpty()) {
            return null;
        }
        char first = courseCode.charAt(0);
        return first >= '1' && first <= '9' ? first - '0' : null;
    }
}
