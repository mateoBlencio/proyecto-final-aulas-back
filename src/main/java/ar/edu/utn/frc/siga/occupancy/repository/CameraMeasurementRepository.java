package ar.edu.utn.frc.siga.occupancy.repository;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface CameraMeasurementRepository extends JpaRepository<CameraMeasurement, Long> {

    List<CameraMeasurement> findByStatusAndOccurrenceIdIn(MeasurementStatus status, Collection<Long> occurrenceIds);

    List<CameraMeasurement> findByStatusAndScheduledAtAfter(MeasurementStatus status, Instant after);

    List<CameraMeasurement> findByStatusAndClassroomId(MeasurementStatus status, Long classroomId);

    /** Advisory lock de transacción: serializa la planificación; se libera al terminar la transacción. */
    @Query(value = "SELECT COUNT(*) FROM (SELECT pg_advisory_xact_lock(hashtext('medicion_camara_plan'), 0)) l",
            nativeQuery = true)
    long lockPlanning();
}
