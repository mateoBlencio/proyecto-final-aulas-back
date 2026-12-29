package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.ClassAttendance;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.repository.CameraMeasurementRepository;
import ar.edu.utn.frc.siga.occupancy.repository.ClassAttendanceRepository;
import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCalculator.ClassValue;
import ar.edu.utn.frc.siga.occupancy.service.impl.AttendanceCalculator.RoomCounts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Guarda el valor de asistencia de las clases terminadas. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AttendanceCloser {

    private record Room(Long occurrenceId, Long classroomId) {}

    private final CameraMeasurementRepository measurementRepository;
    private final ClassAttendanceRepository attendanceRepository;
    private final MeasurementQueue queue;
    private final OccurrenceService occurrenceService;
    private final AllocationService allocationService;
    private final OccupancyProperties properties;
    private final Clock clock;

    @Transactional
    public int closeFinished() {
        measurementRepository.lockPlanning();
        Instant now = clock.instant();
        // El cierre no depende del worker: con él apagado, las tomas y los tramos vencidos se resuelven acá.
        queue.releaseExpiredLeases(now.minus(properties.getWorker().getLease()));
        measurementRepository.expireClosedSegments(now);
        List<Long> classIds = measurementRepository.findClosableClassOccurrenceIds(now);
        if (classIds.isEmpty()) {
            return 0;
        }
        List<ClassAttendance> attendances = attendances(classIds, now);
        attendanceRepository.saveAll(attendances);
        measurementRepository.markClosed(classIds, now);
        log.info("Asistencia: {} clases cerradas, {} sin valor, {} parciales", classIds.size(),
                attendances.stream().filter(attendance -> attendance.getValue() == null).count(),
                attendances.stream().filter(ClassAttendance::isPartial).count());
        return classIds.size();
    }

    private List<ClassAttendance> attendances(List<Long> classIds, Instant now) {
        Map<Long, List<CameraMeasurement>> measurements = measurementRepository
                .findByStatusNotAndClassOccurrenceIdIn(MeasurementStatus.DISCARDED, classIds)
                .stream()
                .collect(Collectors.groupingBy(CameraMeasurement::getClassOccurrenceId));
        Map<Long, List<Long>> mirrors = occurrenceService.findMirrors(classIds).stream()
                .collect(Collectors.groupingBy(OccurrenceSlotDto::mirrorOfOccurrenceId,
                        Collectors.mapping(OccurrenceSlotDto::occurrenceId, Collectors.toList())));
        Map<Long, Long> classrooms = allocationService.findClassroomIdsByOccurrences(
                Stream.concat(classIds.stream(), mirrors.values().stream().flatMap(List::stream)).toList());
        Map<Long, ClassAttendance> existing = attendanceRepository.findByClassOccurrenceIdIn(classIds).stream()
                .collect(Collectors.toMap(ClassAttendance::getClassOccurrenceId, Function.identity()));
        List<ClassAttendance> result = new ArrayList<>();
        for (Long classId : classIds) {
            List<Room> rooms = Stream.concat(Stream.of(classId), mirrors.getOrDefault(classId, List.of()).stream())
                    .filter(classrooms::containsKey)
                    .map(occurrenceId -> new Room(occurrenceId, classrooms.get(occurrenceId)))
                    .toList();
            Map<Room, List<CameraMeasurement>> byRoom = measurements.getOrDefault(classId, List.of()).stream()
                    .filter(row -> rooms.contains(new Room(row.getOccurrenceId(), row.getClassroomId())))
                    .collect(Collectors.groupingBy(row -> new Room(row.getOccurrenceId(), row.getClassroomId())));
            if (byRoom.isEmpty()) {
                continue;
            }
            ClassValue value = AttendanceCalculator.classValue(rooms.stream()
                    .map(room -> roomCounts(byRoom.getOrDefault(room, List.of())))
                    .toList());
            ClassAttendance attendance = existing.get(classId);
            if (attendance == null) {
                attendance = ClassAttendance.builder()
                        .classOccurrenceId(classId)
                        .date(date(byRoom))
                        .build();
            }
            attendance.record(value.value(), value.valid(), value.planned(), value.partial(), now);
            result.add(attendance);
        }
        return result;
    }

    // Planificadas por cantidad_tramos y no por filas: si la cámara se eliminó a mitad de clase, faltan filas.
    private static RoomCounts roomCounts(List<CameraMeasurement> rows) {
        return new RoomCounts(
                rows.stream().mapToInt(CameraMeasurement::getSegmentCount).max().orElse(0),
                rows.stream()
                        .filter(row -> row.getStatus() == MeasurementStatus.MEASURED)
                        .map(CameraMeasurement::getCount)
                        .filter(Objects::nonNull)
                        .toList());
    }

    private static LocalDate date(Map<Room, List<CameraMeasurement>> byRoom) {
        return byRoom.values().stream()
                .flatMap(List::stream)
                .map(CameraMeasurement::getWindowStart)
                .min(Comparator.naturalOrder())
                .orElseThrow()
                .atZone(Zones.LOCAL)
                .toLocalDate();
    }
}
