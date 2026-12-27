package ar.edu.utn.frc.siga.ingest.service.impl;

import ar.edu.utn.frc.siga.ingest.repository.ImportLogRepository;
import ar.edu.utn.frc.siga.allocation.exception.ReallocationConflictException;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.OccurrenceBoardService;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationCommand;
import ar.edu.utn.frc.siga.allocation.service.command.AllocationItem;
import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.audit.AuditOperations;
import ar.edu.utn.frc.siga.common.security.SystemScope;
import ar.edu.utn.frc.siga.ingest.dto.ImportIssueDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportPreviewDto;
import ar.edu.utn.frc.siga.ingest.dto.ImportPreviewRowDto;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import ar.edu.utn.frc.siga.ingest.exception.InvalidFileFormatException;
import ar.edu.utn.frc.siga.ingest.service.IngestService;
import ar.edu.utn.frc.siga.ingest.service.impl.IngestRowBatchProcessor.RowWork;
import ar.edu.utn.frc.siga.ingest.source.IngestSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
@Slf4j
public class IngestServiceImpl implements IngestService {

    private static final int MAX_LOST_RACES = 3;

    private final List<IngestSource> sources;
    private final IngestRowBatchProcessor batchProcessor;
    private final AllocationService allocationService;
    private final OccurrenceBoardService occurrenceBoardService;
    private final ImportLogRepository importLog;
    private final TransactionTemplate transactionTemplate;

    public IngestServiceImpl(List<IngestSource> sources, IngestRowBatchProcessor batchProcessor,
            AllocationService allocationService, OccurrenceBoardService occurrenceBoardService,
            ImportLogRepository importLog, PlatformTransactionManager transactionManager) {
        this.sources = sources;
        this.batchProcessor = batchProcessor;
        this.allocationService = allocationService;
        this.occurrenceBoardService = occurrenceBoardService;
        this.importLog = importLog;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public ImportPreviewDto preview(MultipartFile file) {
        String fileName = fileName(file);
        IngestSource.ParsedContent parsed = parse(file, fileName);
        IngestRowBatchProcessor.ResolvedBatch resolved = transactionTemplate.execute(status -> {
            status.setRollbackOnly();
            return batchProcessor.resolve(parsed.rows(), parsed.year());
        });
        Outcome outcome = importRows(resolved, true);
        List<RowWork> rows = outcome.imported();
        log.info("Planilla revisada: {} filas, {} importables, {} problemas",
            parsed.rows().size(), rows.size(), outcome.issues().size());
        return new ImportPreviewDto(fileName, file.getSize(), parsed.rows().size(),
            distinct(rows, w -> w.refs().classroom().id()),
            distinct(rows, w -> w.refs().subject().id()),
            distinct(rows, w -> w.dto().courseCode()),
            rows.size(), outcome.issues(), rows.stream().map(IngestServiceImpl::toPreview).toList());
    }

    /**
     * No es {@code @Transactional}: las búsquedas de catálogo son de solo lectura y una fila que no resuelve
     * lanza {@code ResourceNotFoundException}, que marcaría rollback-only una transacción externa. La transacción
     * cubre la creación de eventos y las asignaciones: entran todas las filas válidas o ninguna. Los períodos
     * creados al resolver quedan aunque la escritura falle.
     */
    @Override
    @AuditOperation(value = "Importación de eventos desde archivo", subject = "AcademicEvent")
    public IngestResultDto ingestFile(MultipartFile file) {
        String fileName = fileName(file);
        AuditOperations.describe("Importación de eventos desde archivo " + fileName.replaceAll("\\p{Cntrl}", " "));
        log.info("Iniciando importación: {} - {} bytes", fileName, file.getSize());

        IngestSource.ParsedContent parsed = parse(file, fileName);
        IngestRowBatchProcessor.ResolvedBatch resolved = batchProcessor.resolve(parsed.rows(), parsed.year());
        Outcome outcome = importRows(resolved, false);
        occurrenceBoardService.invalidateCache();

        IngestResultDto result = IngestResultDto.of(parsed.rows().size(), outcome.imported().size(),
            resolved.periodsCreated(), outcome.eventsCreated(), outcome.issues());
        log.info("Importación completada: {} de {} filas, {} períodos creados, {} eventos creados, {} filas salteadas",
            result.importedRows(), result.totalRows(), result.periodsCreated(), result.eventsCreated(),
            result.totalRows() - result.importedRows());
        return result;
    }

    private record Outcome(List<RowWork> imported, int eventsCreated, List<ImportIssueDto> issues) {
    }

    /** {@code rejected} trae las filas que hay que sacar; mientras no esté vacío no se guardó nada. */
    private record Attempt(IngestRowBatchProcessor.WrittenBatch written, List<ImportIssueDto> rejected) {
    }

    /**
     * Cada vuelta corre en su transacción. Si alguna fila no se puede asignar, la vuelta se deshace y se repite sin
     * ella: al sacarla puede volver a ocupar lugar la clase que esa fila movía. Termina porque cada vuelta saca filas.
     */
    private Outcome importRows(IngestRowBatchProcessor.ResolvedBatch resolved, boolean dryRun) {
        List<ImportIssueDto> issues = new ArrayList<>(resolved.issues());
        List<RowWork> work = resolved.work();
        int lostRaces = 0;
        while (true) {
            List<RowWork> current = work;
            Attempt attempt;
            try {
                attempt = transactionTemplate.execute(status -> attempt(current, dryRun, status));
            } catch (ReallocationConflictException e) {
                if (++lostRaces >= MAX_LOST_RACES) {
                    throw e;
                }
                log.warn("Otra persona asignó un aula durante la importación; se revisa de nuevo");
                continue;
            }
            if (attempt.rejected().isEmpty()) {
                issues.addAll(attempt.written().warnings());
                issues.sort(Comparator.comparingInt(ImportIssueDto::row));
                return new Outcome(work, attempt.written().eventsCreated(), issues);
            }
            issues.addAll(attempt.rejected());
            Set<Integer> rejectedRows = attempt.rejected().stream().map(ImportIssueDto::row).collect(Collectors.toSet());
            work = work.stream().filter(w -> !rejectedRows.contains(w.rowNum())).toList();
        }
    }

    private Attempt attempt(List<RowWork> work, boolean dryRun, TransactionStatus status) {
        IngestRowBatchProcessor.WrittenBatch written = batchProcessor.write(work);
        List<AllocationItem> allocations = written.allocations();
        List<ImportIssueDto> rejected = batchProcessor.reject(written,
            allocations.isEmpty() ? List.of() : allocationService.findOverlaps(allocations));
        if (dryRun || !rejected.isEmpty()) {
            status.setRollbackOnly();
        } else if (!allocations.isEmpty()) {
            SystemScope.run(() -> allocationService.reallocate(
                AllocationCommand.imported(allocations, "Importado de Excel")));
            importLog.save(written.rowsByEvent().size());
        }
        return new Attempt(written, rejected);
    }

    private IngestSource.ParsedContent parse(MultipartFile file, String fileName) {
        return sources.stream()
            .filter(s -> s.supports(fileName))
            .findFirst()
            .orElseThrow(() -> new InvalidFileFormatException("El archivo tiene que ser .xls o .xlsx: " + fileName))
            .parse(file);
    }

    private static String fileName(MultipartFile file) {
        return file.getOriginalFilename() != null ? file.getOriginalFilename() : "(sin nombre)";
    }

    private static int distinct(List<RowWork> rows, Function<RowWork, Object> key) {
        return (int) rows.stream().map(key).distinct().count();
    }

    private static ImportPreviewRowDto toPreview(RowWork w) {
        return new ImportPreviewRowDto(w.rowNum(), w.refs().subject().name(), w.dto().courseCode(),
            String.valueOf(w.dto().commissionNumber()), w.dto().roomNumber(), w.dto().dayOfWeek(),
            w.dto().startTime(), w.dto().endTime(), w.dto().enrolledCount());
    }
}
