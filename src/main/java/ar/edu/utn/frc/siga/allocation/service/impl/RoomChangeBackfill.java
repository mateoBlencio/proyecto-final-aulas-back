package ar.edu.utn.frc.siga.allocation.service.impl;

import ar.edu.utn.frc.siga.allocation.repository.RoomChangeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rebuilds the room changes that happened before {@code cambio_aula} existed. Runs aside so startup does not
 * wait for it; each batch commits its progress, so a restart goes on from there.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class RoomChangeBackfill {

    static final int REVISIONS_PER_BATCH = 1_000;

    private final RoomChangeRepository repository;
    private final OccurrenceBoardCache boardCache;
    private final TransactionTemplate transactionTemplate;

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        Thread.ofVirtual().name("room-change-backfill").start(() -> {
            try {
                run(REVISIONS_PER_BATCH);
            } catch (RuntimeException e) {
                log.error("La reconstrucción de cambios de aula se interrumpió; sigue en el próximo arranque", e);
            }
        });
    }

    int run(int revisionsPerBatch) {
        long start = System.currentTimeMillis();
        int total = 0;
        Integer inserted;
        while ((inserted = transactionTemplate.execute(status -> repository.lockNextRevisions(revisionsPerBatch)
                .map(repository::rebuild).orElse(null))) != null) {
            total += inserted;
        }
        if (total > 0) {
            boardCache.invalidate();
            log.info("Cambios de aula reconstruidos desde la auditoría: {} en {}ms", total,
                    System.currentTimeMillis() - start);
        }
        return total;
    }
}
