package ar.edu.utn.frc.siga.academic.repository;

import ar.edu.utn.frc.siga.academic.model.Subject;
import ar.edu.utn.frc.siga.academic.model.Commission;
import ar.edu.utn.frc.siga.academic.model.SubjectCommission;
import ar.edu.utn.frc.siga.common.repository.SoftDeletableRepository;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface SubjectCommissionRepository
        extends SoftDeletableRepository<SubjectCommission, Long> {

    @EntityGraph(attributePaths = {"commission", "commission.academicPeriod"})
    Optional<SubjectCommission> findBySubjectAndCommissionAndDeletedAtIsNull(Subject subject, Commission commission);

    @Query("""
            select distinct sc.commission.id, sp.specialtyCode, sp.name
            from SubjectCommission sc
            join sc.subject s
            join s.studyPlan p
            join p.specialty sp
            where sc.commission.id in :commissionIds
              and sc.deletedAt is null
              and s.deletedAt is null
              and p.deletedAt is null
              and sp.deletedAt is null
            order by sp.specialtyCode
            """)
    List<Object[]> findSpecialtiesByCommissionIds(Collection<Long> commissionIds);

    @Query("""
            select distinct sc.subject.id, c.courseCode
            from SubjectCommission sc join sc.commission c
            where sc.subject.id in :subjectIds and sc.deletedAt is null and c.deletedAt is null
            """)
    List<Object[]> findCourseCodesBySubjectIds(Collection<Long> subjectIds);

    // Same criteria as GET /commissions?specialtyCode=: one row per specialty, counting each commission once
    // even when it offers several subjects of that specialty. courseCodePattern is a lowercase LIKE pattern.
    @Query("""
            select sp.id, count(distinct c.id)
            from SubjectCommission sc
            join sc.subject s
            join s.studyPlan p
            join p.specialty sp
            join sc.commission c
            join c.academicPeriod ap
            where sp.id in :specialtyIds
              and sc.deletedAt is null
              and s.deletedAt is null
              and lower(c.courseCode) like :courseCodePattern
              and (:academicPeriodId is null or ap.id = :academicPeriodId)
              and (:includeDeactivated = true
                   or (c.deletedAt is null
                       and ap.deletedAt is null
                       and p.deletedAt is null
                       and sp.deletedAt is null))
            group by sp.id
            """)
    List<Object[]> countCommissionsBySpecialtyIds(Collection<Long> specialtyIds, String courseCodePattern,
            Long academicPeriodId, boolean includeDeactivated);

    @Override
    @EntityGraph(attributePaths = {"commission", "commission.academicPeriod"})
    List<SubjectCommission> findAll();

    @EntityGraph(attributePaths = {"commission", "commission.academicPeriod"})
    List<SubjectCommission> findBySubject_Id(Long subjectId);

    // A commission can be linked to two subjects with the same code under different study plans: the
    // service disambiguates by specialty and study plan.
    @EntityGraph(attributePaths = {"commission", "commission.academicPeriod"})
    Optional<SubjectCommission> findBySubject_IdAndCommission_Id(Long subjectId, Long commissionId);

    @EntityGraph(attributePaths = {"commission", "commission.academicPeriod"})
    List<SubjectCommission> findByCommission_IdAndSubject_Code(
            Long commissionId, Integer subjectCode);
}
