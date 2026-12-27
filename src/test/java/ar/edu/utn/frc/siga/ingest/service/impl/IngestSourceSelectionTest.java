package ar.edu.utn.frc.siga.ingest.service.impl;

import ar.edu.utn.frc.siga.ingest.repository.ImportLogRepository;
import ar.edu.utn.frc.siga.allocation.service.AllocationService;
import ar.edu.utn.frc.siga.allocation.service.OccurrenceBoardService;
import ar.edu.utn.frc.siga.ingest.dto.IngestResultDto;
import ar.edu.utn.frc.siga.ingest.exception.InvalidFileFormatException;
import ar.edu.utn.frc.siga.ingest.source.IngestSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * IngestServiceImpl con fuentes falsas: aísla la selección de {@link IngestSource} (Strategy)
 * de los detalles de Excel, ya cubiertos por IngestServiceImplTest.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("IngestServiceImpl: selección de fuente")
class IngestSourceSelectionTest {

    @Mock
    private IngestSource excelSource;
    @Mock
    private IngestSource csvSource;
    @Mock
    private IngestRowBatchProcessor batchProcessor;
    @Mock
    private AllocationService allocationService;

    @Mock
    private OccurrenceBoardService occurrenceBoardService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private IngestServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(excelSource.supports(any())).thenReturn(false);
        lenient().when(csvSource.supports(any())).thenReturn(false);
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new IngestServiceImpl(List.of(excelSource, csvSource), batchProcessor, allocationService,
                occurrenceBoardService, mock(ImportLogRepository.class), transactionManager);
    }

    @Test
    @DisplayName("elige la fuente cuyo supports() da true, aunque no sea la primera de la lista")
    void eligeLaFuenteQueSoporta() {
        MockMultipartFile file = new MockMultipartFile("file", "planilla.csv", "text/csv", new byte[0]);
        when(csvSource.supports("planilla.csv")).thenReturn(true);
        when(csvSource.parse(file)).thenReturn(new IngestSource.ParsedContent(List.of(), 2026));
        stubBatch();

        IngestResultDto result = service.ingestFile(file);

        assertThat(result.processedRows()).isZero();
        org.mockito.Mockito.verify(excelSource, org.mockito.Mockito.never()).parse(any());
    }

    @Test
    @DisplayName("ninguna fuente soporta el archivo → InvalidFileFormatException")
    void ningunaFuenteSoporta() {
        MockMultipartFile file = new MockMultipartFile("file", "planilla.pdf", "application/pdf", new byte[0]);

        assertThatThrownBy(() -> service.ingestFile(file)).isInstanceOf(InvalidFileFormatException.class);
        verifyNoInteractions(batchProcessor);
    }

    @Test
    @DisplayName("sin filas parseadas → no llama a allocationService")
    void sinFilasNoLlamaAAllocationService() {
        MockMultipartFile file = new MockMultipartFile("file", "vacia.xlsx", "application/vnd.ms-excel", new byte[0]);
        when(excelSource.supports("vacia.xlsx")).thenReturn(true);
        when(excelSource.parse(file)).thenReturn(new IngestSource.ParsedContent(List.of(), 2026));
        stubBatch();

        service.ingestFile(file);

        verifyNoInteractions(allocationService);
    }

    @Test
    @DisplayName("después de procesar el lote invalida la caché del tablero de ocurrencias")
    void invalidaElTableroDespuesDelLote() {
        MockMultipartFile file = new MockMultipartFile("file", "planilla.xlsx", "application/vnd.ms-excel", new byte[0]);
        when(excelSource.supports("planilla.xlsx")).thenReturn(true);
        when(excelSource.parse(file)).thenReturn(new IngestSource.ParsedContent(List.of(), 2026));
        stubBatch();

        service.ingestFile(file);

        InOrder inOrder = inOrder(batchProcessor, occurrenceBoardService);
        inOrder.verify(batchProcessor).resolve(any(), eq(2026));
        inOrder.verify(batchProcessor).write(any());
        inOrder.verify(occurrenceBoardService).invalidateCache();
    }

    private void stubBatch() {
        when(batchProcessor.resolve(any(), eq(2026)))
                .thenReturn(new IngestRowBatchProcessor.ResolvedBatch(List.of(), 0, List.of()));
        when(batchProcessor.write(List.of()))
                .thenReturn(new IngestRowBatchProcessor.WrittenBatch(0, Map.of(), List.of(), List.of()));
        when(batchProcessor.reject(any(), any())).thenReturn(List.of());
    }
}
