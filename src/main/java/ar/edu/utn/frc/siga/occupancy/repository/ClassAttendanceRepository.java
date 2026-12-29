package ar.edu.utn.frc.siga.occupancy.repository;

import ar.edu.utn.frc.siga.occupancy.model.ClassAttendance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ClassAttendanceRepository extends JpaRepository<ClassAttendance, Long> {

    List<ClassAttendance> findByClassOccurrenceIdIn(Collection<Long> classOccurrenceIds);
}
