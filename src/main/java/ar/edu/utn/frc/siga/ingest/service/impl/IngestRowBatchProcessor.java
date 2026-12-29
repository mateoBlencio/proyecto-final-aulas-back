package ar.edu.utn.frc.siga.ingest.service.impl;

import ar.edu.utn.frc.siga.allocation.dto.response.EventOverlapDto;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationTarget;
import ar.edu.utn.frc.siga.common.dto.FindOrCreateResult;
import ar.edu.utn.frc.siga.events.service.AcademicEventService;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportedRow;
import ar.edu.utn.frc.siga.ingest.dto.RowDto;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Pasos de la importación: {@link #resolve} busca cada fila en el catálogo, {@link #write} crea los eventos y arma las
 * asignaciones, y {@link #reject} dice qué filas no se pueden asignar. {@code IngestServiceImpl} maneja la transacción.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class IngestRowBatchProcessor {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final IngestRowResolver rowResolver;
    private final AcademicEventService academicEventService;

    record RowWork(int rowNum, RowDto dto, IngestRowResolver.ResolvedRefs refs) {
    }

    record ResolvedBatch(List<RowWork> work, int periodsCreated, List<ImportIssueDto> issues) {
    }

    record WrittenBatch(int eventsCreated, Map<Long, List<RowWork>> rowsByEvent, List<AllocationItem> allocations,
            List<ImportIssueDto> warnings) {
    }

    ResolvedBatch resolve(List<ImportedRow> rows, int year) {
        AtomicInteger periodsCreated = new AtomicInteger(0);
        IngestCache cache = new IngestCache();
        List<RowWork> work = new ArrayList<>();
        List<ImportIssueDto> issues = new ArrayList<>();
        for (ImportedRow row : rows) {
            issues.addAll(row.issues());
            if (row.data() != null) {
                rowResolver.resolveRefs(row.rowNumber(), row.data(), year, cache, periodsCreated, issues)
                    .ifPresent(refs -> work.add(new RowWork(row.rowNumber(), row.data(), refs)));
            }
        }
        return new ResolvedBatch(work, periodsCreated.get(), issues);
    }

    WrittenBatch write(List<RowWork> work) {
        List<FindOrCreateResult<Long>> events = work.isEmpty()
            ? List.of()
            : academicEventService.findOrCreateRecurringEvents(
                work.stream().map(w -> w.refs().eventRequest()).toList());

        List<ImportIssueDto> warnings = new ArrayList<>();
        Map<Long, List<RowWork>> rowsByEvent = new LinkedHashMap<>();
        for (int i = 0; i < work.size(); i++) {
            RowWork w = work.get(i);
            if (!w.refs().classroom().buildingId().equals(w.refs().building().id())) {
                warnings.add(ImportIssueDto.warning(w.rowNum(), "Nombre Edificio", w.dto().buildingName(),
                    "El aula " + w.dto().roomNumber() + " es de " + w.refs().classroom().buildingName()
                        + ": se usa ese edificio"));
            }
            rowsByEvent.computeIfAbsent(events.get(i).value(), id -> new ArrayList<>()).add(w);
        }

        List<AllocationItem> allocations = new ArrayList<>();
        rowsByEvent.forEach((eventId, eventRows) -> {
            Set<Long> classroomIds = eventRows.stream()
                .map(w -> w.refs().classroom().id())
                .collect(Collectors.toCollection(LinkedHashSet::new));
            if (classroomIds.size() == 1) {
                allocations.add(new AllocationItem(new AllocationTarget.Event(eventId), classroomIds.iterator().next()));
            } else {
                warnings.addAll(severalClassrooms(eventRows));
            }
        });
        int eventsCreated = (int) events.stream().filter(FindOrCreateResult::created).count();
        return new WrittenBatch(eventsCreated, rowsByEvent, allocations, warnings);
    }

    /**
     * Un error por cada fila que no se puede asignar. Contra una clase ya cargada pierde la planilla; entre dos filas
     * pierde la de abajo, salvo que la de arriba ya haya quedado afuera.
     */
    List<ImportIssueDto> reject(WrittenBatch batch, Collection<EventOverlapDto> overlaps) {
        Set<Long> suspended = batch.rowsByEvent().isEmpty()
            ? Set.of() : academicEventService.findSuspendedIds(batch.rowsByEvent().keySet());
        List<ImportIssueDto> errors = new ArrayList<>();
        Set<Long> accepted = new HashSet<>();
        batch.rowsByEvent().forEach((eventId, rows) -> {
            String reason = suspended.contains(eventId)
                ? "La clase está suspendida y no recibe aula"
                : overlapReason(eventId, overlaps, accepted, batch.rowsByEvent());
            if (reason == null) {
                accepted.add(eventId);
                return;
            }
            rows.forEach(w -> errors.add(ImportIssueDto.error(w.rowNum(), "Aula", w.dto().roomNumber(), reason)));
        });
        return errors;
    }

    private static String overlapReason(Long eventId, Collection<EventOverlapDto> overlaps, Set<Long> accepted,
            Map<Long, List<RowWork>> rowsByEvent) {
        for (EventOverlapDto o : overlaps) {
            if (!o.otherInBatch() && o.eventId().equals(eventId)) {
                return "El aula ya está ocupada por otra clase el " + DAY.format(o.date());
            }
        }
        for (EventOverlapDto o : overlaps) {
            Long other = o.eventId().equals(eventId) ? o.otherEventId() : o.eventId();
            boolean involved = o.eventId().equals(eventId) || o.otherEventId().equals(eventId);
            if (o.otherInBatch() && involved && accepted.contains(other)) {
                return "Se superpone con la fila " + rowsByEvent.get(other).getFirst().rowNum();
            }
        }
        return null;
    }

    private static List<ImportIssueDto> severalClassrooms(List<RowWork> eventRows) {
        List<ImportIssueDto> warnings = new ArrayList<>();
        for (RowWork w : eventRows) {
            Long classroomId = w.refs().classroom().id();
            List<String> otherRows = eventRows.stream()
                .filter(o -> !o.refs().classroom().id().equals(classroomId))
                .map(o -> String.valueOf(o.rowNum()))
                .toList();
            warnings.add(ImportIssueDto.warning(w.rowNum(), "Aula", w.dto().roomNumber(),
                (otherRows.size() == 1 ? "La fila " : "Las filas ") + String.join(", ", otherRows)
                    + (otherRows.size() == 1 ? " pone" : " ponen")
                    + " la misma clase en otra aula: se carga sin aula"));
        }
        return warnings;
    }
}
