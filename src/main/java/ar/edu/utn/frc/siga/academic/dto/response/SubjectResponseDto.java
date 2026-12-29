package ar.edu.utn.frc.siga.academic.dto.response;

import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import ar.edu.utn.frc.siga.common.model.UnavailableReason;
import org.springframework.modulith.NamedInterface;

@NamedInterface("api")
public record SubjectResponseDto(
        Long id,
        Integer code,
        String name,
        String term,
        StudyPlanResponseDto studyPlan,
        boolean enabled,
        UnavailableReason unavailableReason,
        @Schema(description = "Años de cursado en los que se dicta, según el código de sus cursos. Vacío si no se "
                + "puede saber. Solo viene en el catálogo de materias.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<Integer> years
) {

    public SubjectResponseDto(Long id, Integer code, String name, String term, StudyPlanResponseDto studyPlan,
            boolean enabled, UnavailableReason unavailableReason) {
        this(id, code, name, term, studyPlan, enabled, unavailableReason, null);
    }

    /** Static so that MapStruct does not take it for a property. */
    public static SubjectResponseDto withYears(SubjectResponseDto s, List<Integer> years) {
        return new SubjectResponseDto(s.id, s.code, s.name, s.term, s.studyPlan, s.enabled, s.unavailableReason, years);
    }
}
