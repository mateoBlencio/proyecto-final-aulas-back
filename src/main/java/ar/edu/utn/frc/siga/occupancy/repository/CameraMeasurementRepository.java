package ar.edu.utn.frc.siga.occupancy.repository;

import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CameraMeasurementRepository extends JpaRepository<CameraMeasurement, Long> {

    List<CameraMeasurement> findByStatusNotAndOccurrenceIdIn(MeasurementStatus status, Collection<Long> occurrenceIds);

    List<CameraMeasurement> findByStatusAndScheduledAtAfter(MeasurementStatus status, Instant after);

    List<CameraMeasurement> findByStatusAndClassroomId(MeasurementStatus status, Long classroomId);

    List<CameraMeasurement> findByStatusAndTakenAtBefore(MeasurementStatus status, Instant cutoff);

    /** El tramo cerró sin medición: conserva el último fallo de reintento, si lo hubo. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CameraMeasurement m "
            + "set m.status = ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.LOST, "
            + "m.failure = coalesce(m.failure, ar.edu.utn.frc.siga.occupancy.model.MeasurementFailure.EXPIRED), "
            + "m.updatedAt = :now "
            + "where m.status = ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.PENDING "
            + "and m.segmentEnd <= :now")
    int expireClosedSegments(@Param("now") Instant now);

    List<CameraMeasurement> findByStatusNotAndClassOccurrenceIdIn(MeasurementStatus status,
                                                                  Collection<Long> classOccurrenceIds);

    // Estado como literal: con parámetro Postgres no usa el índice parcial idx_medicion_camara_sin_cerrar.
    @Query("select m.classOccurrenceId from CameraMeasurement m "
            + "where m.closedAt is null "
            + "and m.status <> ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.DISCARDED "
            + "group by m.classOccurrenceId "
            + "having max(m.windowEnd) <= :now and max(m.segmentEnd) <= :now "
            + "and sum(case when m.status in (ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.PENDING, "
            + "ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.IN_PROGRESS) then 1 else 0 end) = 0")
    List<Long> findClosableClassOccurrenceIds(@Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CameraMeasurement m set m.closedAt = :now, m.updatedAt = :now "
            + "where m.classOccurrenceId in :ids and m.closedAt is null "
            + "and m.status <> ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus.DISCARDED")
    int markClosed(@Param("ids") Collection<Long> classOccurrenceIds, @Param("now") Instant now);

    @Query(value = "SELECT * FROM medicion_camara WHERE estado = 'PENDING' AND programada_para <= :now "
            + "ORDER BY programada_para, id_medicion FOR UPDATE SKIP LOCKED LIMIT 1", nativeQuery = true)
    Optional<CameraMeasurement> findNextDueForUpdate(@Param("now") Instant now);

    /** Advisory lock de transacción: serializa la planificación; se libera al terminar la transacción. */
    @Query(value = "SELECT COUNT(*) FROM (SELECT pg_advisory_xact_lock(hashtext('medicion_camara_plan'), 0)) l",
            nativeQuery = true)
    long lockPlanning();
}
