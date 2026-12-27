package ar.edu.utn.frc.siga.academic;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.siga.AbstractIntegrationTest;
import ar.edu.utn.frc.siga.academic.model.AcademicPeriod;
import ar.edu.utn.frc.siga.academic.model.StudyPlan;
import ar.edu.utn.frc.siga.academic.model.Subject;
import ar.edu.utn.frc.siga.academic.model.SubjectCommission;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.repository.SubjectCommissionRepository;
import ar.edu.utn.frc.siga.testsupport.IntegrationTestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

@Import(IntegrationTestData.class)
@DisplayName("ACAD-RN-01: años de cursado de una materia")
class SubjectYearsApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private IntegrationTestData testData;

    @Autowired
    private SubjectCommissionRepository subjectCommissionRepository;

    private AcademicPeriod period() {
        return testData.periodoAcademico(2100 + (int) (IntegrationTestData.nextSeq() % 500), TermType.ANUAL);
    }

    private StudyPlan plan() {
        int code = (int) IntegrationTestData.nextSeq();
        return testData.planDeEstudio(code, testData.especialidad(code));
    }

    private Subject subject(StudyPlan plan) {
        int code = (int) IntegrationTestData.nextSeq();
        return testData.materia(code, "Materia-" + code, plan, "Anual");
    }

    @Test
    @DisplayName("junta los años de sus cursos de cualquier período, ordenados y sin repetir")
    void yearsOfItsCourses() throws Exception {
        StudyPlan plan = plan();
        Subject elective = subject(plan);
        Subject withoutCourses = subject(plan);
        AcademicPeriod period = period();
        testData.materiaComision(elective, testData.comision("5K1", period), 10);
        testData.materiaComision(elective, testData.comision("4K2", period), 10);
        testData.materiaComision(elective, testData.comision("4K3", period()), 10);
        testData.materiaComision(elective, testData.comision("TEST", period), 10);

        mockMvc.perform(get("/v1/subjects").param("studyPlanId", plan.getId().toString()).param("sort", "id"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(elective.getId()))
                .andExpect(jsonPath("$.content[0].years", contains(4, 5)))
                .andExpect(jsonPath("$.content[1].id").value(withoutCourses.getId()))
                .andExpect(jsonPath("$.content[1].years", empty()));
        mockMvc.perform(get("/v1/subjects/{id}", elective.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.years", contains(4, 5)));
    }

    @Test
    @DisplayName("una materia-comisión desactivada no suma su año")
    void deactivatedCourseDoesNotCount() throws Exception {
        Subject subject = subject(plan());
        AcademicPeriod period = period();
        testData.materiaComision(subject, testData.comision("1K1", period), 10);
        SubjectCommission deactivated = testData.materiaComision(subject, testData.comision("2K1", period), 10);
        subjectCommissionRepository.softDelete(deactivated);

        mockMvc.perform(get("/v1/subjects/{id}", subject.getId()))
                .andExpect(jsonPath("$.years", contains(1)));
    }
}
