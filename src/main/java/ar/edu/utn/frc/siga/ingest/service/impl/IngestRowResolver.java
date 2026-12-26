package ar.edu.utn.frc.siga.ingest.service.impl;

import ar.edu.utn.frc.siga.academic.dto.response.AcademicPeriodResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.CommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SpecialtyResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.StudyPlanResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectCommissionResponseDto;
import ar.edu.utn.frc.siga.academic.dto.response.SubjectResponseDto;
import ar.edu.utn.frc.siga.academic.model.TermType;
import ar.edu.utn.frc.siga.academic.service.AcademicPeriodService;
import ar.edu.utn.frc.siga.academic.service.CommissionService;
import ar.edu.utn.frc.siga.academic.service.SpecialtyService;
import ar.edu.utn.frc.siga.academic.service.StudyPlanService;
import ar.edu.utn.frc.siga.academic.service.SubjectCommissionService;
import ar.edu.utn.frc.siga.academic.service.SubjectService;
import ar.edu.utn.frc.siga.common.dto.FindOrCreateResult;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.events.dto.request.CreateRecurringEventRequestDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.RowDto;
import ar.edu.utn.frc.siga.space.dto.response.BuildingResponseDto;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.BuildingService;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Busca en el catálogo lo que nombra una fila. Lo que no encuentra lo anota en {@code issues}, sin cortar. */
@Component
@RequiredArgsConstructor
class IngestRowResolver {

    private final SpecialtyService specialtyService;
    private final StudyPlanService studyPlanService;
    private final SubjectService subjectService;
    private final AcademicPeriodService academicPeriodService;
    private final CommissionService commissionService;
    private final SubjectCommissionService subjectCommissionService;
    private final BuildingService buildingService;
    private final ClassroomService classroomService;

    record ResolvedRefs(SubjectResponseDto subject, CommissionResponseDto commission,
            BuildingResponseDto building, ClassroomResponseDto classroom,
            CreateRecurringEventRequestDto eventRequest) {
    }

    /** Vacío si algún dato no está en el catálogo; en ese caso {@code issues} suma al menos un error. */
    Optional<ResolvedRefs> resolveRefs(int rowNum, RowDto dto, int year, IngestCache cache,
            AtomicInteger periodsCreated, List<ImportIssueDto> issues) {
        TermType termType = TermType.fromLabel(dto.termType()).orElseThrow();
        Optional<SubjectResponseDto> subject = resolveSubject(rowNum, dto, cache, issues);
        Optional<CommissionResponseDto> commission =
            resolveCommission(rowNum, dto, termType, year, cache, periodsCreated, issues);
        if (subject.isPresent() && commission.isPresent()
                && !isTaught(subject.get(), commission.get(), cache)) {
            issues.add(ImportIssueDto.error(rowNum, "Materia", dto.subjectCode().toString(),
                "La materia no se dicta en el curso " + dto.courseCode()));
            subject = Optional.empty();
        }
        Optional<BuildingResponseDto> building = find(cache, BuildingResponseDto.class, dto.buildingName(),
            () -> buildingService.findByName(dto.buildingName()));
        if (building.isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Nombre Edificio", dto.buildingName(),
                "El edificio " + dto.buildingName() + " no existe en el catálogo"));
        }
        Optional<ClassroomResponseDto> classroom = building.flatMap(b -> resolveClassroom(rowNum, dto, b, cache, issues));

        if (subject.isEmpty() || commission.isEmpty() || classroom.isEmpty()) {
            return Optional.empty();
        }
        int durationMinutes = dto.durationMinutes() != null
            ? dto.durationMinutes()
            : (int) Duration.between(dto.startTime(), dto.endTime()).toMinutes();
        CreateRecurringEventRequestDto eventRequest = new CreateRecurringEventRequestDto(
            dto.enrolledCount(), dto.startTime(), durationMinutes, dto.dayOfWeek(),
            termType.startDate(year), termType.endDate(year), subject.get().id(), commission.get().id());
        return Optional.of(new ResolvedRefs(subject.get(), commission.get(), building.get(), classroom.get(), eventRequest));
    }

    private Optional<SubjectResponseDto> resolveSubject(int rowNum, RowDto dto, IngestCache cache,
            List<ImportIssueDto> issues) {
        if (find(cache, SpecialtyResponseDto.class, dto.specialtyCode(),
                () -> specialtyService.findBySpecialtyCode(dto.specialtyCode())).isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Especialidad", dto.specialtyCode().toString(),
                "La especialidad " + dto.specialtyCode() + " no existe en el catálogo"));
            return Optional.empty();
        }
        if (find(cache, StudyPlanResponseDto.class, dto.studyPlanCode() + "-" + dto.specialtyCode(),
                () -> studyPlanService.findByPlanCodeAndSpecialtyCode(dto.studyPlanCode(), dto.specialtyCode())).isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Plan", dto.studyPlanCode().toString(),
                "El plan " + dto.studyPlanCode() + " no existe en la especialidad " + dto.specialtyCode()));
            return Optional.empty();
        }
        Optional<SubjectResponseDto> subject = find(cache, SubjectResponseDto.class,
            dto.subjectCode() + "-" + dto.studyPlanCode() + "-" + dto.specialtyCode(),
            () -> subjectService.findByCodeAndStudyPlan(dto.subjectCode(), dto.studyPlanCode(), dto.specialtyCode()));
        if (subject.isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Materia", dto.subjectCode().toString(),
                "La materia " + dto.subjectCode() + " no existe en el plan " + dto.studyPlanCode()));
        }
        return subject;
    }

    private Optional<CommissionResponseDto> resolveCommission(int rowNum, RowDto dto, TermType termType, int year,
            IngestCache cache, AtomicInteger periodsCreated, List<ImportIssueDto> issues) {
        AcademicPeriodResponseDto period = cache.get(AcademicPeriodResponseDto.class,
            year + "-" + termType.getSemester(), () -> {
                FindOrCreateResult<AcademicPeriodResponseDto> r = academicPeriodService.findOrCreate(year, termType);
                if (r.created()) periodsCreated.incrementAndGet();
                return r.value();
            });
        Optional<CommissionResponseDto> commission = find(cache, CommissionResponseDto.class,
            dto.courseCode() + "-" + period.year() + "-" + period.semester(),
            () -> commissionService.findByCourseAndPeriod(dto.courseCode(), period.year(), period.semester()));
        if (commission.isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Curso", dto.courseCode(),
                "El curso " + dto.courseCode() + " no existe en " + year + " con dictado " + dto.termType()));
        }
        return commission;
    }

    private boolean isTaught(SubjectResponseDto subject, CommissionResponseDto commission, IngestCache cache) {
        return find(cache, SubjectCommissionResponseDto.class, subject.id() + "-" + commission.id(),
            () -> subjectCommissionService.findBySubjectAndCommission(subject.id(), commission.id())).isPresent();
    }

    private Optional<ClassroomResponseDto> resolveClassroom(int rowNum, RowDto dto, BuildingResponseDto building,
            IngestCache cache, List<ImportIssueDto> issues) {
        Optional<ClassroomResponseDto> classroom = parseRoomNumber(dto.roomNumber()).flatMap(roomNumber ->
            find(cache, ClassroomResponseDto.class, roomNumber + "-" + building.id(),
                () -> classroomService.findByRoomNumberAndBuilding(roomNumber, building.id())));
        if (classroom.isEmpty()) {
            issues.add(ImportIssueDto.error(rowNum, "Aula", dto.roomNumber(),
                "El aula " + dto.roomNumber() + " no existe en el catálogo"));
        }
        return classroom;
    }

    private static Optional<Integer> parseRoomNumber(String roomNumber) {
        try {
            return Optional.of(Integer.valueOf(roomNumber));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static <T> Optional<T> find(IngestCache cache, Class<T> type, Object key, Supplier<T> loader) {
        return cache.find(type, key, () -> {
            try {
                return Optional.of(loader.get());
            } catch (ResourceNotFoundException e) {
                return Optional.empty();
            }
        });
    }
}
