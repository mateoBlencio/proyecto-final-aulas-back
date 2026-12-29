package ar.edu.utn.frc.siga.academic.service.impl;

import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.academic.dto.request.CreateHolidayRequestDto;
import ar.edu.utn.frc.siga.academic.dto.response.HolidayResponseDto;
import ar.edu.utn.frc.siga.academic.exception.HolidayAlreadyExistsException;
import ar.edu.utn.frc.siga.academic.exception.HolidayNotManualException;
import ar.edu.utn.frc.siga.academic.model.Holiday;
import ar.edu.utn.frc.siga.academic.model.HolidayOrigin;
import ar.edu.utn.frc.siga.academic.repository.HolidayRepository;
import ar.edu.utn.frc.siga.academic.service.HolidayService;
import ar.edu.utn.frc.siga.academic.service.command.HolidaySyncCommand;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HolidayServiceImpl implements HolidayService {

    private static final int MAX_DESCRIPTION_LENGTH = 255;

    private final HolidayRepository holidayRepository;
    private final Clock clock;

    @Override
    public List<HolidayResponseDto> findBetween(LocalDate from, LocalDate to) {
        return holidayRepository.findByDateBetweenAndDeletedAtIsNullOrderByDateAsc(from, to).stream()
                .map(HolidayServiceImpl::toResponse)
                .toList();
    }

    @Override
    @Transactional
    @AuditOperation(value = "Alta de feriado", subject = "Holiday")
    public HolidayResponseDto create(CreateHolidayRequestDto dto) {
        Holiday holiday = holidayRepository.findById(dto.date())
                .orElseGet(() -> Holiday.builder().date(dto.date()).deletedAt(Instant.now(clock)).build());
        if (holiday.getDeletedAt() == null) {
            throw new HolidayAlreadyExistsException(holiday.getDescription());
        }
        holiday.setDescription(dto.description().trim());
        holiday.setOrigin(HolidayOrigin.MANUAL);
        holiday.setDeletedAt(null);
        return toResponse(holidayRepository.save(holiday));
    }

    @Override
    @Transactional
    @AuditOperation(value = "Baja de feriado", subject = "Holiday")
    public void delete(LocalDate date) {
        Holiday holiday = holidayRepository.findById(date)
                .filter(h -> h.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Ese día no es feriado."));
        if (holiday.getOrigin() != HolidayOrigin.MANUAL) {
            throw new HolidayNotManualException();
        }
        holiday.setDeletedAt(Instant.now(clock));
        holidayRepository.save(holiday);
    }

    @Override
    @Transactional
    @AuditOperation(value = "Sincronización de feriados desde SysAcad", subject = "Holiday")
    public int syncHolidays(List<HolidaySyncCommand> commands) {
        LocalDate today = LocalDate.now(clock);
        Instant syncedAt = Instant.now(clock);

        Map<LocalDate, String> incoming = new LinkedHashMap<>();
        for (HolidaySyncCommand command : commands) {
            if (command.date() == null) {
                log.warn("Feriado de SysAcad ignorado por fecha nula");
                continue;
            }
            if (incoming.containsKey(command.date())) {
                log.warn("Feriado de SysAcad repetido, se conserva el primero: {}", command.date());
                continue;
            }
            incoming.put(command.date(), normalizeDescription(command.description()));
        }
        if (incoming.isEmpty()) {
            throw new IllegalStateException(
                    "La vista Feriados no devolvió filas válidas; no se modifica la tabla feriado");
        }

        Map<LocalDate, Holiday> existing = holidayRepository.findAll().stream()
                .collect(Collectors.toMap(Holiday::getDate, Function.identity()));

        int affected = 0;
        for (Map.Entry<LocalDate, String> entry : incoming.entrySet()) {
            LocalDate date = entry.getKey();
            Holiday current = existing.get(date);
            if (current == null) {
                holidayRepository.save(Holiday.builder()
                        .date(date).description(entry.getValue()).syncedAt(syncedAt).build());
                affected++;
            } else if (current.getDeletedAt() != null) {
                log.info("Feriado dado de baja que vuelve a figurar en SysAcad: {}", date);
                current.setDeletedAt(null);
                current.setOrigin(HolidayOrigin.SYSACAD);
                current.setDescription(entry.getValue());
                current.setSyncedAt(syncedAt);
                holidayRepository.save(current);
                affected++;
            } else if (current.getOrigin() == HolidayOrigin.MANUAL) {
                log.info("Feriado manual que ahora informa SysAcad: {}", date);
                current.setOrigin(HolidayOrigin.SYSACAD);
                current.setDescription(entry.getValue());
                current.setSyncedAt(syncedAt);
                holidayRepository.save(current);
                affected++;
            } else if (!date.isBefore(today) && !Objects.equals(current.getDescription(), entry.getValue())) {
                current.setDescription(entry.getValue());
                current.setSyncedAt(syncedAt);
                holidayRepository.save(current);
                affected++;
            }
        }

        for (Holiday holiday : existing.values()) {
            if (holiday.getDeletedAt() == null && holiday.getOrigin() == HolidayOrigin.SYSACAD
                    && !holiday.getDate().isBefore(today) && !incoming.containsKey(holiday.getDate())) {
                log.info("Feriado futuro dado de baja por no figurar en SysAcad: {}", holiday.getDate());
                holiday.setDeletedAt(syncedAt);
                holidayRepository.save(holiday);
                affected++;
            }
        }
        return affected;
    }

    private static HolidayResponseDto toResponse(Holiday holiday) {
        return new HolidayResponseDto(holiday.getDate(), holiday.getDescription(), holiday.getOrigin());
    }

    private static String normalizeDescription(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_DESCRIPTION_LENGTH
                ? trimmed.substring(0, MAX_DESCRIPTION_LENGTH)
                : trimmed;
    }
}
