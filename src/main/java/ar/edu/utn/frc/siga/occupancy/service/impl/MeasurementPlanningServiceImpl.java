package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.academic.dto.response.HolidayResponseDto;
import ar.edu.utn.frc.siga.academic.service.HolidayService;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.common.util.Zones;
import ar.edu.utn.frc.siga.events.dto.response.OccurrenceSlotDto;
import ar.edu.utn.frc.siga.events.service.OccurrenceService;
import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.model.CameraMeasurement;
import ar.edu.utn.frc.siga.occupancy.model.MeasurementStatus;
import ar.edu.utn.frc.siga.occupancy.repository.CameraMeasurementRepository;
import ar.edu.utn.frc.siga.occupancy.repository.ClassroomCameraRepository;
import ar.edu.utn.frc.siga.occupancy.service.MeasurementPlanningService;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementPlanDiff.DesiredMeasurement;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.MeasurementRules;
import ar.edu.utn.frc.siga.occupancy.service.impl.MeasurementScheduleCalculator.PlannedSlot;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.random.RandomGenerator;

@Slf4j
@Service
@RequiredArgsConstructor
class MeasurementPlanningServiceImpl implements MeasurementPlanningService {

    private final ClassroomCameraRepository cameraRepository;
    private final CameraMeasurementRepository measurementRepository;
    private final OccurrenceService occurrenceService;
    private final AllocationService allocationService;
    private final HolidayService holidayService;
    private final SettingsReader settingsReader;
    private final OccupancyProperties properties;
    private final Clock clock;
    private final RandomGenerator random;

    @Override
    @Transactional
    public void planHorizon() {
        measurementRepository.lockPlanning();
        Instant now = clock.instant();
        Set<Long> cameraClassrooms = cameraRepository.findAllClassroomIds();
        if (cameraClassrooms.isEmpty()) {
            List<CameraMeasurement> future = measurementRepository
                    .findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, now);
            apply(List.of(), future, now);
            return;
        }
        List<DesiredMeasurement> desired = desired(cameraClassrooms::contains, now);
        Map<Long, CameraMeasurement> existing = new LinkedHashMap<>();
        measurementRepository.findByStatusAndScheduledAtAfter(MeasurementStatus.PENDING, now)
                .forEach(row -> existing.put(row.getId(), row));
        Set<Long> desiredOccurrences = desiredOccurrenceIds(desired);
        if (!desiredOccurrences.isEmpty()) {
            measurementRepository.findByStatusNotAndOccurrenceIdIn(MeasurementStatus.DISCARDED, desiredOccurrences)
                    .forEach(row -> existing.put(row.getId(), row));
        }
        apply(desired, existing.values(), now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void planClassroom(Long classroomId) {
        measurementRepository.lockPlanning();
        Instant now = clock.instant();
        List<DesiredMeasurement> desired = desired(classroomId::equals, now);
        Map<Long, CameraMeasurement> existing = new LinkedHashMap<>();
        measurementRepository.findByStatusAndClassroomId(MeasurementStatus.PENDING, classroomId)
                .forEach(row -> existing.put(row.getId(), row));
        Set<Long> desiredOccurrences = desiredOccurrenceIds(desired);
        if (!desiredOccurrences.isEmpty()) {
            // Solo las del aula: las de otra aula entrarían al diff como "par no deseado" y se descartarían.
            measurementRepository.findByStatusNotAndOccurrenceIdIn(MeasurementStatus.DISCARDED, desiredOccurrences)
                    .stream()
                    .filter(row -> classroomId.equals(row.getClassroomId()))
                    .forEach(row -> existing.put(row.getId(), row));
        }
        apply(desired, existing.values(), now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void discardClassroom(Long classroomId) {
        measurementRepository.lockPlanning();
        List<CameraMeasurement> rows = measurementRepository
                .findByStatusAndClassroomId(MeasurementStatus.PENDING, classroomId);
        rows.forEach(CameraMeasurement::discard);
        measurementRepository.saveAll(rows);
    }

    private List<DesiredMeasurement> desired(Predicate<Long> classroomFilter, Instant now) {
        LocalDate today = now.atZone(Zones.LOCAL).toLocalDate();
        LocalDate lastDay = today.plusDays(properties.getPlanning().getHorizonDays() - 1L);
        Set<LocalDate> holidays = holidayService.findBetween(today, lastDay).stream()
                .map(HolidayResponseDto::date)
                .collect(Collectors.toSet());
        List<OccurrenceSlotDto> slots = occurrenceService.findSlotsBetween(today, lastDay).stream()
                .filter(slot -> !holidays.contains(slot.date()))
                .toList();
        if (slots.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> classrooms = allocationService.findClassroomIdsByOccurrences(
                slots.stream().map(OccurrenceSlotDto::occurrenceId).toList());
        MeasurementRules rules = new MeasurementRules(
                settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_MARGIN_MINUTES),
                settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_TWO_SAMPLES_MAX_MINUTES),
                settingsReader.getInt(SettingKey.OCCUPANCY_MEASUREMENT_THREE_SAMPLES_MAX_MINUTES));
        List<DesiredMeasurement> result = new ArrayList<>();
        for (OccurrenceSlotDto slot : slots) {
            Long classroomId = classrooms.get(slot.occurrenceId());
            int duration = (int) Duration.between(slot.startTime(), slot.endTime()).toMinutes();
            if (classroomId == null || !classroomFilter.test(classroomId) || duration <= 0) {
                continue;
            }
            Instant classStart = slot.date().atTime(slot.startTime()).atZone(Zones.LOCAL).toInstant();
            List<PlannedSlot> planned = MeasurementScheduleCalculator.plan(classStart, duration, rules, random);
            Long classOccurrenceId = slot.mirrorOfOccurrenceId() != null
                    ? slot.mirrorOfOccurrenceId() : slot.occurrenceId();
            result.add(new DesiredMeasurement(slot.occurrenceId(), classOccurrenceId, classroomId, planned));
        }
        return result;
    }

    private static Set<Long> desiredOccurrenceIds(Collection<DesiredMeasurement> desired) {
        return desired.stream().map(DesiredMeasurement::occurrenceId).collect(Collectors.toSet());
    }

    private void apply(Collection<DesiredMeasurement> desired, Collection<CameraMeasurement> existing, Instant now) {
        MeasurementPlanDiff.Result result = MeasurementPlanDiff.diff(desired, existing, now);
        result.toDiscard().forEach(CameraMeasurement::discard);
        // Flush antes de insertar: el índice único de tramos no admite el tramo viejo y el nuevo a la vez.
        measurementRepository.saveAllAndFlush(result.toDiscard());
        measurementRepository.saveAll(result.toCreate());
        if (!result.toCreate().isEmpty() || !result.toDiscard().isEmpty()) {
            log.info("Mediciones de cámara: {} creadas, {} descartadas",
                    result.toCreate().size(), result.toDiscard().size());
        }
    }
}
