package ar.edu.utn.frc.siga.audit.service.impl;

import ar.edu.utn.frc.siga.audit.repository.AuditReferenceRepository;
import ar.edu.utn.frc.siga.audit.AuditLabelProvider;
import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.audit.dto.AuditLogFilter;
import ar.edu.utn.frc.siga.audit.dto.RevisionMetadata;
import ar.edu.utn.frc.siga.audit.dto.response.AuditLogEntryDto;
import ar.edu.utn.frc.siga.audit.dto.response.AuditLogEntryType;
import ar.edu.utn.frc.siga.audit.mapper.AuditLogEntryMapperImpl;
import ar.edu.utn.frc.siga.audit.model.ActorType;
import ar.edu.utn.frc.siga.audit.model.RevisionKind;
import ar.edu.utn.frc.siga.audit.repository.AuditChangeRow;
import ar.edu.utn.frc.siga.audit.repository.AuditGroupRow;
import ar.edu.utn.frc.siga.audit.repository.AuditLogCriteria;
import ar.edu.utn.frc.siga.audit.repository.AuditLogQueryRepository;
import ar.edu.utn.frc.siga.audit.repository.AuditRecordStateRepository;
import ar.edu.utn.frc.siga.audit.repository.AuditRecordStateRepository.RecordRevision;
import ar.edu.utn.frc.siga.audit.repository.AuditRecordStateRepository.RecordStates;
import ar.edu.utn.frc.siga.audit.dto.response.FieldChangeDto;
import ar.edu.utn.frc.siga.audit.repository.ChangeScope;
import ar.edu.utn.frc.siga.audit.service.AuditedEntity;
import ar.edu.utn.frc.siga.audit.service.AuditedEntityRegistry;
import ar.edu.utn.frc.siga.common.exception.InvalidDateRangeException;
import ar.edu.utn.frc.siga.common.exception.InvalidSelectionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuditRegistryServiceImpl")
class AuditRegistryServiceImplTest {

    private static final AuditedEntity ALLOCATION =
            new AuditedEntity(String.class, "Allocation", "Asignación", "asignacion_aula_aud", "id_asignacion", Long.class, List.of());
    private static final AuditedEntity SETTING =
            new AuditedEntity(Integer.class, "Setting", "Configuración", "configuracion_aud", "clave", String.class, List.of());
    private static final LocalDateTime DATE = LocalDateTime.of(2026, 5, 4, 10, 30);

    @Mock
    private AuditLogQueryRepository repository;
    @Mock
    private AuditRecordStateRepository stateRepository;
    @Mock
    private AuditedEntityRegistry registry;

    private AuditRegistryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = serviceWith();
        lenient().when(registry.all()).thenReturn(List.of(ALLOCATION, SETTING));
        lenient().when(registry.byLabel("Asignación")).thenReturn(Optional.of(ALLOCATION));
        lenient().when(registry.byLabel("Configuración")).thenReturn(Optional.of(SETTING));
        lenient().when(registry.byLabel("NoExiste")).thenReturn(Optional.empty());
    }

    private AuditRegistryServiceImpl serviceWith(AuditLabelProvider... providers) {
        AuditLabelResolver labelResolver =
                new AuditLabelResolver(List.of(providers), mock(PlatformTransactionManager.class));
        return new AuditRegistryServiceImpl(repository, stateRepository, registry, new AuditLogEntryMapperImpl(),
                labelResolver, new ReferenceLabelLoader(registry, stateRepository, labelResolver),
                emails -> Map.of(), mock(AuditReferenceRepository.class));
    }

    /** Provider of {@code ALLOCATION} records (java type String in this fixture) labelling each with "L-{id}". */
    private static AuditLabelProvider allocationLabels() {
        return new AuditLabelProvider() {
            @Override
            public Class<?> entityType() {
                return String.class;
            }

            @Override
            public Map<String, String> labels(List<AuditedRecord> records) {
                Map<String, String> labels = new HashMap<>();
                records.forEach(record -> labels.put(record.recordId(), "L-" + record.recordId()));
                return labels;
            }
        };
    }

    private static AuditLabelProvider failingAllocationLabels() {
        return new AuditLabelProvider() {
            @Override
            public Class<?> entityType() {
                return String.class;
            }

            @Override
            public Map<String, String> labels(List<AuditedRecord> records) {
                throw new IllegalStateException("provider down");
            }
        };
    }

    private static RecordStates someState() {
        return new RecordStates(Map.of("name", "x"), Map.of());
    }

    private void verifyNoStatesRequested() {
        verify(stateRepository, never()).load(argThat(keys -> !keys.isEmpty()));
    }

    private static AuditGroupRow operationGroup(int revision, String operationId, String description,
                                                long recordCount) {
        return new AuditGroupRow(operationId, null, revision, DATE, "user@frc", ActorType.HUMAN, description, recordCount,
                List.of("Asignación"), RevisionKind.CREATED, "Asignación", "7");
    }

    private static AuditGroupRow looseGroup(int revision, long recordCount, List<String> entityTypes,
                                            RevisionKind commonKind, String description) {
        return new AuditGroupRow(null, null, revision, DATE, "user@frc", ActorType.HUMAN, description, recordCount, entityTypes,
                commonKind, entityTypes.getFirst(), "42");
    }

    private static AuditGroupRow groupOf(String operationId, String user) {
        return new AuditGroupRow(operationId, null, 5, DATE, user, ActorType.HUMAN, "d", 2,
                List.of("Asignación"), RevisionKind.CREATED, "Asignación", "7");
    }

    private static AuditLogFilter filter(String entityType) {
        return new AuditLogFilter(null, null, null, entityType, null, null, null);
    }

    private AuditLogCriteria capturedGroupCriteria() {
        ArgumentCaptor<AuditLogCriteria> captor = ArgumentCaptor.forClass(AuditLogCriteria.class);
        verify(repository).findGroups(captor.capture(), any(Pageable.class));
        return captor.getValue();
    }

    @Test
    @DisplayName("fila con operationId -> OPERATION con operationId, recordCount y description de la fila")
    void findAll_rowWithOperationId_mapsToOperation() {
        when(repository.findGroups(any(), any())).thenReturn(
                List.of(operationGroup(11, "op-1", "Asignación de aulas en lote", 3)));
        when(repository.countGroups(any())).thenReturn(1L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        AuditLogEntryDto operation = page.getContent().getFirst();
        assertThat(operation.type()).isEqualTo(AuditLogEntryType.OPERATION);
        assertThat(operation.operationId()).isEqualTo("op-1");
        assertThat(operation.description()).isEqualTo("Asignación de aulas en lote");
        assertThat(operation.recordCount()).isEqualTo(3);
        assertThat(operation.revision()).isEqualTo(11);
        assertThat(operation.entityTypes()).containsExactly("Asignación");
        assertThat(operation.entityType()).isNull();
        assertThat(operation.recordId()).isNull();
    }

    @Test
    @DisplayName("fila con operationId y recordCount 1 sigue siendo OPERATION")
    void findAll_operationWithSingleRecord_staysOperation() {
        when(repository.findGroups(any(), any())).thenReturn(List.of(operationGroup(11, "op-1", "Alta", 1)));
        when(repository.countGroups(any())).thenReturn(1L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent().getFirst().type()).isEqualTo(AuditLogEntryType.OPERATION);
    }

    @Test
    @DisplayName("fila sin operación y recordCount 1 -> CHANGE con entityType/recordId de la fila y descripción templada")
    void findAll_looseSingleRecord_mapsToChangeWithTemplatedDescription() {
        when(repository.findGroups(any(), any())).thenReturn(
                List.of(looseGroup(5, 1, List.of("Asignación"), RevisionKind.CREATED, null)));
        when(repository.countGroups(any())).thenReturn(1L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        AuditLogEntryDto change = page.getContent().getFirst();
        assertThat(change.type()).isEqualTo(AuditLogEntryType.CHANGE);
        assertThat(change.entityType()).isEqualTo("Asignación");
        assertThat(change.recordId()).isEqualTo("42");
        assertThat(change.kind()).isEqualTo(RevisionKind.CREATED);
        assertThat(change.operationId()).isNull();
        assertThat(change.revision()).isEqualTo(5);
        assertThat(change.description()).isEqualTo("Alta de Asignación");
    }

    @Test
    @DisplayName("fila sin operación y recordCount > 1 -> TRANSACTION sin operationId y con descripción de conteo")
    void findAll_looseMultipleRecords_mapsToTransaction() {
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(9, 3, List.of("Asignación", "Ocurrencia"), RevisionKind.MODIFIED, null)));
        when(repository.countGroups(any())).thenReturn(1L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        AuditLogEntryDto transaction = page.getContent().getFirst();
        assertThat(transaction.type()).isEqualTo(AuditLogEntryType.TRANSACTION);
        assertThat(transaction.operationId()).isNull();
        assertThat(transaction.entityType()).isNull();
        assertThat(transaction.recordId()).isNull();
        assertThat(transaction.revision()).isEqualTo(9);
        assertThat(transaction.recordCount()).isEqualTo(3);
        assertThat(transaction.entityTypes()).containsExactly("Asignación", "Ocurrencia");
        assertThat(transaction.kind()).isEqualTo(RevisionKind.MODIFIED);
        assertThat(transaction.description()).isEqualTo("3 cambios en Asignación, Ocurrencia");
    }

    @Test
    @DisplayName("TRANSACTION con kinds mezclados trae kind null")
    void findAll_transactionWithMixedKinds_hasNullKind() {
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(9, 2, List.of("Ocurrencia"), null, null)));
        when(repository.countGroups(any())).thenReturn(1L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent().getFirst().kind()).isNull();
    }

    @Test
    @DisplayName("conserva el orden que devuelve el repositorio y mezcla los tres tipos")
    void findAll_keepsRepositoryOrder() {
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                operationGroup(30, "op-1", "Algo", 2),
                looseGroup(20, 2, List.of("Configuración"), RevisionKind.MODIFIED, null),
                looseGroup(10, 1, List.of("Configuración"), RevisionKind.MODIFIED, null)));
        when(repository.countGroups(any())).thenReturn(3L);

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(AuditLogEntryDto::type).containsExactly(
                AuditLogEntryType.OPERATION, AuditLogEntryType.TRANSACTION, AuditLogEntryType.CHANGE);
        assertThat(page.getContent()).extracting(AuditLogEntryDto::revision).containsExactly(30, 20, 10);
    }

    @Test
    @DisplayName("totalElements es el de countGroups, no el tamaño de la lista, y el pageable llega al repositorio")
    void findAll_totalComesFromCount() {
        PageRequest pageable = PageRequest.of(2, 2);
        when(repository.countGroups(any())).thenReturn(57L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(3, 1, List.of("Configuración"), RevisionKind.CREATED, null),
                looseGroup(2, 1, List.of("Configuración"), RevisionKind.CREATED, null)));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), pageable);

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).isEqualTo(57);
        assertThat(page.getTotalPages()).isEqualTo(29);
        assertThat(page.getNumber()).isEqualTo(2);
        verify(repository).findGroups(any(), org.mockito.ArgumentMatchers.eq(pageable));
    }

    @Test
    @DisplayName("sin entityType los targets son todas las entidades del registry")
    void findAll_withoutEntityType_targetsAllEntities() {
        service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(capturedGroupCriteria().targets()).containsExactly(ALLOCATION, SETTING);
    }

    @Test
    @DisplayName("con entityType los targets son sólo esa entidad")
    void findAll_withEntityType_targetsOnlyThatEntity() {
        service.findAll(filter("Configuración"), PageRequest.of(0, 10));

        assertThat(capturedGroupCriteria().targets()).containsExactly(SETTING);
    }

    @Test
    @DisplayName("entityType desconocido -> InvalidSelectionException sin tocar el repositorio")
    void findAll_unknownEntityType_throwsWithoutQuerying() {
        assertThatThrownBy(() -> service.findAll(filter("NoExiste"), PageRequest.of(0, 10)))
                .isInstanceOf(InvalidSelectionException.class);

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("'to' anterior a 'from' -> InvalidDateRangeException sin tocar el repositorio")
    void findAll_toBeforeFrom_throws() {
        AuditLogFilter bad = new AuditLogFilter(
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 1), null, null, null, null, null);

        assertThatThrownBy(() -> service.findAll(bad, PageRequest.of(0, 10)))
                .isInstanceOf(InvalidDateRangeException.class);

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("'to' sin 'from' no lanza y deja 'from' nulo")
    void findAll_toWithoutFrom_doesNotThrow() {
        LocalDate to = LocalDate.of(2026, 3, 1);

        Page<AuditLogEntryDto> result = service.findAll(
                new AuditLogFilter(null, to, null, null, null, null, null), PageRequest.of(0, 10));

        assertThat(result.getContent()).isEmpty();
        AuditLogCriteria criteria = capturedGroupCriteria();
        assertThat(criteria.from()).isNull();
        assertThat(criteria.toExclusive()).isEqualTo(LocalDateTime.of(2026, 3, 2, 0, 0));
    }

    @Test
    @DisplayName("'from' y 'to' iguales: from a las 00:00 y toExclusive al día siguiente a las 00:00")
    void findAll_sameDayRange_coversWholeDay() {
        LocalDate day = LocalDate.of(2026, 1, 10);

        service.findAll(new AuditLogFilter(day, day, null, null, null, null, null), PageRequest.of(0, 10));

        AuditLogCriteria criteria = capturedGroupCriteria();
        assertThat(criteria.from()).isEqualTo(LocalDateTime.of(2026, 1, 10, 0, 0));
        assertThat(criteria.toExclusive()).isEqualTo(LocalDateTime.of(2026, 1, 11, 0, 0));
    }

    @Test
    @DisplayName("sin fechas, 'from' y 'toExclusive' quedan nulos")
    void findAll_withoutDates_leavesBoundsNull() {
        service.findAll(filter(null), PageRequest.of(0, 10));

        AuditLogCriteria criteria = capturedGroupCriteria();
        assertThat(criteria.from()).isNull();
        assertThat(criteria.toExclusive()).isNull();
    }

    @Test
    @DisplayName("propaga usuario y kind al criterio")
    void findAll_passesUserAndKind() {
        service.findAll(new AuditLogFilter(null, null, "someone@frc", null, RevisionKind.DELETED, null, null),
                PageRequest.of(0, 10));

        AuditLogCriteria criteria = capturedGroupCriteria();
        assertThat(criteria.user()).isEqualTo("someone@frc");
        assertThat(criteria.kind()).isEqualTo(RevisionKind.DELETED);
    }

    @Test
    @DisplayName("el criterio de countGroups es el mismo que el de findGroups")
    void findAll_countAndFindShareCriteria() {
        AuditLogFilter f = new AuditLogFilter(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2), "u",
                "Configuración", RevisionKind.MODIFIED, null, null);

        service.findAll(f, PageRequest.of(0, 10));

        ArgumentCaptor<AuditLogCriteria> count = ArgumentCaptor.forClass(AuditLogCriteria.class);
        verify(repository).countGroups(count.capture());
        assertThat(count.getValue()).isEqualTo(capturedGroupCriteria());
    }

    @Test
    @DisplayName("findOperationItems pasa ChangeScope.ofOperation y mapea las filas a CHANGE con el total del count")
    void findOperationItems_usesOperationScope() {
        RevisionMetadata first = new RevisionMetadata("1", 21, DATE, "user@frc", ActorType.HUMAN, RevisionKind.CREATED,
                "Reasignación en lote", "op-9");
        RevisionMetadata second = new RevisionMetadata("2", 20, DATE, "user@frc", ActorType.HUMAN, RevisionKind.MODIFIED,
                "Reasignación en lote", "op-9");
        when(repository.countChanges(any(), any())).thenReturn(40L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(
                new AuditChangeRow(first, ALLOCATION), new AuditChangeRow(second, SETTING)));

        Page<AuditLogEntryDto> page = service.findOperationItems("op-9", filter(null), PageRequest.of(0, 2));

        assertThat(page.getTotalElements()).isEqualTo(40);
        assertThat(page.getContent()).extracting(AuditLogEntryDto::type).containsOnly(AuditLogEntryType.CHANGE);
        assertThat(page.getContent()).extracting(AuditLogEntryDto::revision).containsExactly(21, 20);
        assertThat(page.getContent()).extracting(AuditLogEntryDto::entityType)
                .containsExactly("Asignación", "Configuración");
        assertThat(page.getContent()).extracting(AuditLogEntryDto::operationId).containsOnly("op-9");
        verify(repository).countChanges(any(), org.mockito.ArgumentMatchers.eq(ChangeScope.ofOperation("op-9")));
        verify(repository).findChanges(any(), org.mockito.ArgumentMatchers.eq(ChangeScope.ofOperation("op-9")), any());
    }

    @Test
    @DisplayName("findOperationItems carga el estado con una sola llamada a stateRepository.load por página, con la clave de cada fila")
    @SuppressWarnings("unchecked")
    void findOperationItems_loadsStatesOncePerPage() {
        RevisionMetadata first = new RevisionMetadata("1", 21, DATE, "user@frc", ActorType.HUMAN, RevisionKind.CREATED,
                "Reasignación en lote", "op-9");
        RevisionMetadata second = new RevisionMetadata("2", 20, DATE, "user@frc", ActorType.HUMAN, RevisionKind.MODIFIED,
                "Reasignación en lote", "op-9");
        when(repository.countChanges(any(), any())).thenReturn(2L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(
                new AuditChangeRow(first, ALLOCATION), new AuditChangeRow(second, SETTING)));

        service.findOperationItems("op-9", filter(null), PageRequest.of(0, 2));

        ArgumentCaptor<Collection<RecordRevision>> keys = ArgumentCaptor.forClass(Collection.class);
        verify(stateRepository, times(1)).load(keys.capture());
        assertThat(keys.getValue()).containsExactlyInAnyOrder(
                new RecordRevision(ALLOCATION, "1", 21), new RecordRevision(SETTING, "2", 20));
    }

    @Test
    @DisplayName("findRevisionItems también carga el estado una vez por página")
    void findRevisionItems_loadsStatesOncePerPage() {
        when(repository.countChanges(any(), any())).thenReturn(0L);

        service.findRevisionItems(77, filter(null), PageRequest.of(0, 10));

        verify(stateRepository, times(1)).load(any());
    }

    @Test
    @DisplayName("findAll no pide estados si la página no tiene CHANGE sueltos y sus entradas traen changes null")
    void findAll_withoutLooseChanges_loadsNoStates() {
        service = serviceWith(allocationLabels());
        when(repository.countGroups(any())).thenReturn(2L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                operationGroup(11, "op-1", "Asignación de aulas en lote", 3),
                looseGroup(4, 2, List.of("Asignación", "Configuración"), RevisionKind.MODIFIED, null)));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(AuditLogEntryDto::type).containsExactly(
                AuditLogEntryType.OPERATION, AuditLogEntryType.TRANSACTION);
        assertThat(page.getContent()).allSatisfy(entry -> {
            assertThat(entry.changes()).isNull();
            assertThat(entry.recordLabel()).isNull();
        });
        verifyNoStatesRequested();
    }

    @Test
    @DisplayName("findAll pide el estado de un CHANGE suelto sin proveedor, para el diff, y lo deja sin recordLabel")
    void findAll_looseChangeOfEntityWithoutProvider_loadsStateWithoutLabel() {
        service = serviceWith(allocationLabels());
        when(repository.countGroups(any())).thenReturn(1L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(5, 1, List.of("Configuración"), RevisionKind.MODIFIED, null)));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent().getFirst().type()).isEqualTo(AuditLogEntryType.CHANGE);
        assertThat(page.getContent().getFirst().recordLabel()).isNull();
        verify(stateRepository).load(argThat(keys -> keys.size() == 1));
    }

    @Test
    @DisplayName("findAll carga los estados de todos los CHANGE sueltos de la página en una sola llamada y les pone recordLabel")
    @SuppressWarnings("unchecked")
    void findAll_looseChanges_loadStatesOnceAndSetRecordLabel() {
        service = serviceWith(allocationLabels());
        AuditGroupRow first = new AuditGroupRow(null, null, 5, DATE, "user@frc", ActorType.HUMAN, null, 1,
                List.of("Asignación"), RevisionKind.CREATED, "Asignación", "42");
        AuditGroupRow second = new AuditGroupRow(null, null, 6, DATE, "user@frc", ActorType.HUMAN, null, 1,
                List.of("Asignación"), RevisionKind.DELETED, "Asignación", "43");
        when(repository.countGroups(any())).thenReturn(3L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(first, second,
                operationGroup(11, "op-1", "Asignación de aulas en lote", 3)));
        RecordRevision key42 = new RecordRevision(ALLOCATION, "42", 5);
        RecordRevision key43 = new RecordRevision(ALLOCATION, "43", 6);
        when(stateRepository.load(any())).thenReturn(Map.of(key42, someState(), key43, someState()));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        ArgumentCaptor<Collection<RecordRevision>> keys = ArgumentCaptor.forClass(Collection.class);
        verify(stateRepository, times(1)).load(keys.capture());
        assertThat(keys.getValue()).containsExactlyInAnyOrder(key42, key43);
        assertThat(page.getContent()).extracting(AuditLogEntryDto::recordLabel).containsExactly("L-42", "L-43", null);
        assertThat(page.getContent()).extracting(entry -> entry.changes() != null).containsExactly(true, true, false);
    }

    @Test
    @DisplayName("findAll sin proveedor deja recordLabel null en el CHANGE suelto")
    void findAll_withoutProvider_recordLabelIsNull() {
        when(repository.countGroups(any())).thenReturn(1L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(5, 1, List.of("Asignación"), RevisionKind.CREATED, null)));
        lenient().when(stateRepository.load(any()))
                .thenReturn(Map.of(new RecordRevision(ALLOCATION, "42", 5), someState()));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent().getFirst().recordLabel()).isNull();
        assertThat(page.getContent().getFirst().recordId()).isEqualTo("42");
    }

    @Test
    @DisplayName("findAll con un proveedor que lanza devuelve el CHANGE con recordLabel null en vez de fallar")
    void findAll_failingProvider_recordLabelIsNull() {
        service = serviceWith(failingAllocationLabels());
        when(repository.countGroups(any())).thenReturn(1L);
        when(repository.findGroups(any(), any())).thenReturn(List.of(
                looseGroup(5, 1, List.of("Asignación"), RevisionKind.CREATED, null)));
        when(stateRepository.load(any())).thenReturn(Map.of(new RecordRevision(ALLOCATION, "42", 5), someState()));

        Page<AuditLogEntryDto> page = service.findAll(filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent()).singleElement().satisfies(entry -> {
            assertThat(entry.type()).isEqualTo(AuditLogEntryType.CHANGE);
            assertThat(entry.recordLabel()).isNull();
            assertThat(entry.recordId()).isEqualTo("42");
        });
    }

    @Test
    @DisplayName("findOperationItems y findRevisionItems ponen recordLabel en cada CHANGE con proveedor y null en el resto")
    void drillDownItems_carryRecordLabel() {
        service = serviceWith(allocationLabels());
        RevisionMetadata allocation = new RevisionMetadata("1", 21, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.CREATED, "Asignación", "op-9");
        RevisionMetadata setting = new RevisionMetadata("k", 21, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.MODIFIED, "Config", "op-9");
        when(repository.countChanges(any(), any())).thenReturn(2L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(
                new AuditChangeRow(allocation, ALLOCATION), new AuditChangeRow(setting, SETTING)));
        when(stateRepository.load(any())).thenReturn(Map.of(
                new RecordRevision(ALLOCATION, "1", 21), someState(),
                new RecordRevision(SETTING, "k", 21), someState()));

        Page<AuditLogEntryDto> byOperation = service.findOperationItems("op-9", filter(null), PageRequest.of(0, 10));
        Page<AuditLogEntryDto> byRevision = service.findRevisionItems(21, filter(null), PageRequest.of(0, 10));

        assertThat(byOperation.getContent()).extracting(AuditLogEntryDto::recordLabel).containsExactly("L-1", null);
        assertThat(byRevision.getContent()).extracting(AuditLogEntryDto::recordLabel).containsExactly("L-1", null);
    }

    @Test
    @DisplayName("findOperationItems con un proveedor que lanza devuelve los items con recordLabel null y su diff intacto")
    void drillDown_failingProvider_keepsItemsWithNullLabel() {
        service = serviceWith(failingAllocationLabels());
        RevisionMetadata metadata = new RevisionMetadata("1", 21, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.CREATED, "Asignación", "op-9");
        when(repository.countChanges(any(), any())).thenReturn(1L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(new AuditChangeRow(metadata, ALLOCATION)));
        when(stateRepository.load(any())).thenReturn(Map.of(new RecordRevision(ALLOCATION, "1", 21), someState()));

        Page<AuditLogEntryDto> page = service.findOperationItems("op-9", filter(null), PageRequest.of(0, 10));

        assertThat(page.getContent()).singleElement().satisfies(entry -> {
            assertThat(entry.recordLabel()).isNull();
            assertThat(entry.changes()).isNotNull();
        });
    }

    @Test
    @DisplayName("userFullName se completa por email en una sola consulta; sin usuario o sin nombre queda null")
    void entriesCarryUserFullName() {
        AuditGroupRow named = groupOf("op-1", "ana@frc");
        AuditGroupRow unknown = groupOf("op-2", "ghost@frc");
        AuditGroupRow anonymous = groupOf("op-3", null);
        when(repository.findGroups(any(), any())).thenReturn(List.of(named, unknown, anonymous));
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        AuditLabelResolver labelResolver = new AuditLabelResolver(List.of(), mock(PlatformTransactionManager.class));
        AuditRegistryServiceImpl withNames = new AuditRegistryServiceImpl(repository, stateRepository, registry,
                new AuditLogEntryMapperImpl(), labelResolver,
                new ReferenceLabelLoader(registry, stateRepository, labelResolver), emails -> {
                    calls.incrementAndGet();
                    return Map.of("ana@frc", new ar.edu.utn.frc.siga.audit.AuditUser(1L, "Ana Pérez", null, null));
                }, mock(AuditReferenceRepository.class));

        Page<AuditLogEntryDto> page = withNames.findAll(filter(null), PageRequest.of(0, 20));

        assertThat(page.getContent()).extracting(AuditLogEntryDto::userFullName)
                .containsExactly("Ana Pérez", null, null);
        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("el diff de cada fila usa su estado cargado y una fila sin estado cargado queda con changes null")
    void findOperationItems_buildsChangesFromLoadedStates() {
        AuditedEntity withColumns = new AuditedEntity(Integer.class, "Setting", "Configuración", "configuracion_aud",
                "clave", String.class, List.of(new AuditedEntity.AuditedColumn("configuracion_aud", "valor", "value", null, null)));
        RevisionMetadata loaded = new RevisionMetadata("k1", 31, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.MODIFIED, "Modificación de configuración", "op-1");
        RevisionMetadata missing = new RevisionMetadata("k2", 30, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.MODIFIED, "Modificación de configuración", "op-1");
        when(repository.countChanges(any(), any())).thenReturn(2L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(
                new AuditChangeRow(loaded, withColumns), new AuditChangeRow(missing, withColumns)));
        when(stateRepository.load(any())).thenReturn(Map.of(
                new RecordRevision(withColumns, "k1", 31),
                new RecordStates(Map.of("value", "B"), Map.of("value", "A"))));

        Page<AuditLogEntryDto> page = service.findOperationItems("op-1", filter(null), PageRequest.of(0, 2));

        assertThat(page.getContent().get(0).changes()).containsExactly(new FieldChangeDto("value", "Valor", "A", "B"));
        assertThat(page.getContent().get(1).changes()).isNull();
    }

    @Test
    @DisplayName("un MODIFIED con estado cargado y sin campos auditados distintos queda con changes de lista vacía, no null")
    void findOperationItems_modifiedWithoutAuditedChangesHasEmptyList() {
        AuditedEntity withColumns = new AuditedEntity(Integer.class, "Setting", "Configuración", "configuracion_aud",
                "clave", String.class, List.of(new AuditedEntity.AuditedColumn("configuracion_aud", "valor", "value", null, null)));
        RevisionMetadata metadata = new RevisionMetadata("k1", 31, DATE, "user@frc", ActorType.HUMAN,
                RevisionKind.MODIFIED, "Modificación de configuración", "op-1");
        when(repository.countChanges(any(), any())).thenReturn(1L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(new AuditChangeRow(metadata, withColumns)));
        when(stateRepository.load(any())).thenReturn(Map.of(
                new RecordRevision(withColumns, "k1", 31),
                new RecordStates(Map.of("value", "A"), Map.of("value", "A"))));

        Page<AuditLogEntryDto> page = service.findOperationItems("op-1", filter(null), PageRequest.of(0, 1));

        assertThat(page.getContent().getFirst().changes()).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("findRevisionItems pasa ChangeScope.ofRevision")
    void findRevisionItems_usesRevisionScope() {
        when(repository.countChanges(any(), any())).thenReturn(0L);

        service.findRevisionItems(77, filter(null), PageRequest.of(0, 10));

        verify(repository).countChanges(any(), org.mockito.ArgumentMatchers.eq(ChangeScope.ofRevision(77)));
        verify(repository).findChanges(any(), org.mockito.ArgumentMatchers.eq(ChangeScope.ofRevision(77)), any());
    }

    @Test
    @DisplayName("findEntityHistory ancla recordLabel en la revisión más reciente: todas las filas del registro llevan la misma etiqueta")
    void findEntityHistory_recordLabelOnEveryRow() {
        service = serviceWith(allocationLabels());
        RevisionMetadata newer = new RevisionMetadata("7", 30, DATE, "user@frc", ActorType.HUMAN, RevisionKind.MODIFIED,
                "Edición", null);
        RevisionMetadata older = new RevisionMetadata("7", 20, DATE, "user@frc", ActorType.HUMAN, RevisionKind.CREATED,
                "Alta", null);
        when(repository.countChanges(any(), any())).thenReturn(2L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(
                new AuditChangeRow(newer, ALLOCATION), new AuditChangeRow(older, ALLOCATION)));
        when(stateRepository.load(any())).thenReturn(Map.of(
                new RecordRevision(ALLOCATION, "7", 30), someState(),
                new RecordRevision(ALLOCATION, "7", 20), someState()));

        Page<AuditLogEntryDto> page = service.findEntityHistory("Asignación", "7", PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(AuditLogEntryDto::recordLabel).containsExactly("L-7", "L-7");
    }

    @Test
    @DisplayName("findEntityHistory resuelve la entidad por etiqueta, pasa ChangeScope.ofRecord y un criteria con ese único target")
    void findEntityHistory_usesRecordScopeAndSingleTarget() {
        when(repository.countChanges(any(), any())).thenReturn(0L);

        service.findEntityHistory("Asignación", "7", PageRequest.of(0, 10));

        ArgumentCaptor<AuditLogCriteria> countCriteria = ArgumentCaptor.forClass(AuditLogCriteria.class);
        ArgumentCaptor<AuditLogCriteria> findCriteria = ArgumentCaptor.forClass(AuditLogCriteria.class);
        verify(repository).countChanges(countCriteria.capture(),
                org.mockito.ArgumentMatchers.eq(ChangeScope.ofRecord(ALLOCATION, "7")));
        verify(repository).findChanges(findCriteria.capture(),
                org.mockito.ArgumentMatchers.eq(ChangeScope.ofRecord(ALLOCATION, "7")), any());
        assertThat(List.of(countCriteria.getValue(), findCriteria.getValue())).allSatisfy(criteria -> {
            assertThat(criteria.targets()).containsExactly(ALLOCATION);
            assertThat(criteria.from()).isNull();
            assertThat(criteria.toExclusive()).isNull();
            assertThat(criteria.user()).isNull();
            assertThat(criteria.kind()).isNull();
            assertThat(criteria.actor()).isNull();
            assertThat(criteria.q()).isNull();
        });
    }

    @Test
    @DisplayName("findEntityHistory resuelve 'Configuración' con un id de texto y lo pasa a ofRecord con la entidad de Setting")
    void findEntityHistory_convertsIdToEntityIdType() {
        when(repository.countChanges(any(), any())).thenReturn(0L);

        service.findEntityHistory("Configuración", "events.hours.end", PageRequest.of(0, 10));

        verify(repository).findChanges(any(),
                org.mockito.ArgumentMatchers.eq(ChangeScope.ofRecord(SETTING, "events.hours.end")), any());
    }

    @Test
    @DisplayName("findEntityHistory mapea las filas a CHANGE con el total del count y el diff calculado")
    void findEntityHistory_mapsRowsToChanges() {
        RevisionMetadata row = new RevisionMetadata("7", 30, DATE, "user@frc", ActorType.HUMAN, RevisionKind.MODIFIED,
                "Edición", null);
        when(repository.countChanges(any(), any())).thenReturn(5L);
        when(repository.findChanges(any(), any(), any())).thenReturn(List.of(new AuditChangeRow(row, ALLOCATION)));

        Page<AuditLogEntryDto> page = service.findEntityHistory("Asignación", "7", PageRequest.of(0, 1));

        assertThat(page.getTotalElements()).isEqualTo(5);
        assertThat(page.getContent()).singleElement().satisfies(entry -> {
            assertThat(entry.type()).isEqualTo(AuditLogEntryType.CHANGE);
            assertThat(entry.entityType()).isEqualTo("Asignación");
            assertThat(entry.recordId()).isEqualTo("7");
            assertThat(entry.revision()).isEqualTo(30);
        });
        verify(stateRepository).load(any());
    }

    @Test
    @DisplayName("findEntityHistory con una etiqueta desconocida o un id no convertible lanza InvalidSelectionException sin consultar")
    void findEntityHistory_invalidInput_throwsWithoutQuerying() {
        assertThatThrownBy(() -> service.findEntityHistory("NoExiste", "1", PageRequest.of(0, 10)))
                .isInstanceOf(InvalidSelectionException.class);
        assertThatThrownBy(() -> service.findEntityHistory("Asignación", "abc", PageRequest.of(0, 10)))
                .isInstanceOf(InvalidSelectionException.class);

        verifyNoInteractions(repository);
        verifyNoInteractions(stateRepository);
    }

    @Test
    @DisplayName("los drill-downs aplican los filtros: entityType acota targets y las fechas llegan al criterio")
    void drillDowns_applyFilters() {
        AuditLogFilter f = new AuditLogFilter(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 1), null,
                "Asignación", RevisionKind.CREATED, null, null);

        service.findRevisionItems(5, f, PageRequest.of(0, 10));
        service.findOperationItems("op", f, PageRequest.of(0, 10));

        ArgumentCaptor<AuditLogCriteria> captor = ArgumentCaptor.forClass(AuditLogCriteria.class);
        verify(repository, org.mockito.Mockito.times(2)).findChanges(captor.capture(), any(), any());
        assertThat(captor.getAllValues()).allSatisfy(criteria -> {
            assertThat(criteria.targets()).containsExactly(ALLOCATION);
            assertThat(criteria.kind()).isEqualTo(RevisionKind.CREATED);
            assertThat(criteria.from()).isEqualTo(LocalDateTime.of(2026, 2, 1, 0, 0));
            assertThat(criteria.toExclusive()).isEqualTo(LocalDateTime.of(2026, 2, 2, 0, 0));
        });
    }

    @Test
    @DisplayName("los drill-downs validan entityType desconocido y rango de fechas")
    void drillDowns_validateFilters() {
        assertThatThrownBy(() -> service.findRevisionItems(1, filter("NoExiste"), PageRequest.of(0, 10)))
                .isInstanceOf(InvalidSelectionException.class);
        AuditLogFilter bad = new AuditLogFilter(LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 1), null, null, null, null, null);
        assertThatThrownBy(() -> service.findOperationItems("op", bad, PageRequest.of(0, 10)))
                .isInstanceOf(InvalidDateRangeException.class);

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("findEntityTypes devuelve las etiquetas del registry en su orden")
    void findEntityTypes_returnsRegistryLabelsInOrder() {
        assertThat(service.findEntityTypes()).containsExactly("Asignación", "Configuración");
    }

    @Test
    @DisplayName("findOperationChain ordena por revisión ascendente, mapea parentOperationId y conserva truncated")
    void findOperationChainSortsAndMaps() {
        AuditGroupRow child = new AuditGroupRow("op-child", "op-parent", 9, DATE, null, ActorType.SYSTEM, "Hija", 1,
                List.of("Asignación"), RevisionKind.DELETED, "Asignación", "7");
        AuditGroupRow parent = operationGroup(4, "op-parent", "Madre", 1);
        when(repository.findOperationChain("op-child"))
                .thenReturn(new ar.edu.utn.frc.siga.audit.repository.AuditChainRows(List.of(child, parent), true));

        var chain = service.findOperationChain("op-child");

        assertThat(chain.truncated()).isTrue();
        assertThat(chain.entries()).extracting(AuditLogEntryDto::operationId).containsExactly("op-parent", "op-child");
        assertThat(chain.entries()).extracting(AuditLogEntryDto::parentOperationId).containsExactly(null, "op-parent");
        assertThat(chain.entries()).extracting(AuditLogEntryDto::type).containsOnly(AuditLogEntryType.OPERATION);
    }

    @Test
    @DisplayName("findOperationChain de un id inexistente devuelve entries vacío y truncated false")
    void findOperationChainUnknownId() {
        when(repository.findOperationChain("x"))
                .thenReturn(new ar.edu.utn.frc.siga.audit.repository.AuditChainRows(List.of(), false));

        var chain = service.findOperationChain("x");

        assertThat(chain.entries()).isEmpty();
        assertThat(chain.truncated()).isFalse();
    }

    // ---- exportCsv ----

    private static final int EXPORT_PAGE = 500;

    private AuditRegistryServiceImpl exportService(long maxRows, AuditLabelProvider... providers) {
        AuditRegistryServiceImpl exporter = serviceWith(providers);
        ReflectionTestUtils.setField(exporter, "exportMaxRows", maxRows);
        return exporter;
    }

    private static AuditGroupRow looseChange(int revision) {
        return new AuditGroupRow(null, null, revision, DATE, "user@frc", ActorType.HUMAN, null, 1,
                List.of("Asignación"), RevisionKind.CREATED, "Asignación", String.valueOf(revision));
    }

    /** Stubs {@code findGroups} to serve {@code total} rows in pages of the requested size. */
    private void stubGroupPages(int total) {
        when(repository.findGroups(any(), any())).thenAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(1);
            int from = (int) pageable.getOffset();
            int to = Math.min(from + pageable.getPageSize(), total);
            List<AuditGroupRow> rows = new ArrayList<>();
            for (int i = from; i < to; i++) {
                rows.add(looseChange(i + 1));
            }
            return rows;
        });
    }

    private static Supplier<OutputStream> into(ByteArrayOutputStream out) {
        return () -> out;
    }

    private static long dataLines(ByteArrayOutputStream out) {
        // header line excluded; rows in these tests contain no embedded line breaks
        return out.toString(StandardCharsets.UTF_8).split("\r\n").length - 1;
    }

    @SuppressWarnings("unchecked")
    private static Supplier<OutputStream> neverCalled() {
        Supplier<OutputStream> supplier = mock(Supplier.class);
        return supplier;
    }

    @Test
    @DisplayName("exportCsv con más filas que max-rows lanza InvalidSelectionException con el total y el máximo, sin pedir el stream")
    void exportCsv_overLimit_throwsBeforeOutput() {
        AuditRegistryServiceImpl exporter = exportService(1000);
        when(repository.countGroups(any())).thenReturn(1001L);
        Supplier<OutputStream> output = neverCalled();

        assertThatThrownBy(() -> exporter.exportCsv(filter(null), output))
                .isInstanceOf(InvalidSelectionException.class)
                .hasMessageContaining("1001")
                .hasMessageContaining("1000");

        verifyNoInteractions(output);
        verify(repository, never()).findGroups(any(), any());
    }

    @Test
    @DisplayName("exportCsv con exactamente max-rows filas exporta todo (límite inclusivo)")
    void exportCsv_exactlyAtLimit_exports() {
        AuditRegistryServiceImpl exporter = exportService(EXPORT_PAGE);
        when(repository.countGroups(any())).thenReturn((long) EXPORT_PAGE);
        stubGroupPages(EXPORT_PAGE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        exporter.exportCsv(filter(null), into(out));

        assertThat(dataLines(out)).isEqualTo(EXPORT_PAGE);
        // A full page forces one more read; the empty second page ends the loop.
        verify(repository, times(2)).findGroups(any(), any());
    }

    @Test
    @DisplayName("exportCsv con 'to' anterior a 'from' lanza InvalidDateRangeException sin pedir el stream ni contar")
    void exportCsv_invalidDateRange_doesNotCallOutput() {
        AuditLogFilter bad = new AuditLogFilter(LocalDate.of(2026, 5, 10), LocalDate.of(2026, 5, 9), null, null, null,
                null, null);
        Supplier<OutputStream> output = neverCalled();

        assertThatThrownBy(() -> service.exportCsv(bad, output)).isInstanceOf(InvalidDateRangeException.class);

        verifyNoInteractions(output);
        verify(repository, never()).countGroups(any());
    }

    @Test
    @DisplayName("exportCsv con entityType desconocido lanza InvalidSelectionException sin pedir el stream ni contar")
    void exportCsv_unknownEntityType_doesNotCallOutput() {
        Supplier<OutputStream> output = neverCalled();

        assertThatThrownBy(() -> service.exportCsv(filter("NoExiste"), output))
                .isInstanceOf(InvalidSelectionException.class);

        verifyNoInteractions(output);
        verify(repository, never()).countGroups(any());
    }

    @Test
    @DisplayName("exportCsv recorre páginas de 500 y corta cuando una trae menos")
    void exportCsv_paginatesUntilShortPage() {
        AuditRegistryServiceImpl exporter = exportService(10_000);
        when(repository.countGroups(any())).thenReturn(1100L);
        stubGroupPages(1100);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        exporter.exportCsv(filter(null), into(out));

        ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
        verify(repository, times(3)).findGroups(any(), pages.capture());
        assertThat(pages.getAllValues()).containsExactly(
                PageRequest.of(0, EXPORT_PAGE), PageRequest.of(1, EXPORT_PAGE), PageRequest.of(2, EXPORT_PAGE));
        assertThat(dataLines(out)).isEqualTo(1100);
    }

    @Test
    @DisplayName("exportCsv con un múltiplo exacto de 500 pide una página más y corta al recibirla vacía")
    void exportCsv_exactMultipleOfPageSize_stopsOnEmptyPage() {
        AuditRegistryServiceImpl exporter = exportService(10_000);
        when(repository.countGroups(any())).thenReturn(1000L);
        stubGroupPages(1000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        exporter.exportCsv(filter(null), into(out));

        verify(repository, times(3)).findGroups(any(), any());
        assertThat(dataLines(out)).isEqualTo(1000);
    }

    @Test
    @DisplayName("exportCsv sin resultados escribe solo la cabecera")
    void exportCsv_noRows_writesHeaderOnly() {
        AuditRegistryServiceImpl exporter = exportService(10_000);
        when(repository.countGroups(any())).thenReturn(0L);
        when(repository.findGroups(any(), any())).thenReturn(List.of());
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        exporter.exportCsv(filter(null), into(out));

        assertThat(dataLines(out)).isZero();
        assertThat(out.toString(StandardCharsets.UTF_8)).startsWith("\uFEFFfecha;tipo;");
    }

    @Test
    @DisplayName("exportCsv resuelve las etiquetas con una sola llamada a stateRepository.load por página")
    void exportCsv_loadsLabelStatesOncePerPage() {
        AuditRegistryServiceImpl exporter = exportService(10_000, allocationLabels());
        when(repository.countGroups(any())).thenReturn(503L);
        stubGroupPages(503);
        when(stateRepository.load(any())).thenAnswer(invocation -> {
            Map<RecordRevision, RecordStates> states = new HashMap<>();
            Collection<RecordRevision> keys = invocation.getArgument(0);
            keys.forEach(key -> states.put(key, someState()));
            return states;
        });
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        exporter.exportCsv(filter(null), into(out));

        ArgumentCaptor<Collection<RecordRevision>> loads = ArgumentCaptor.forClass(Collection.class);
        verify(stateRepository, times(2)).load(loads.capture());
        assertThat(loads.getAllValues()).extracting(Collection::size).containsExactly(EXPORT_PAGE, 3);
        assertThat(out.toString(StandardCharsets.UTF_8)).contains(";L-1;").contains(";L-503;");
    }

    @Test
    @DisplayName("exportCsv propaga el error de lectura de la primera página sin pedir el stream")
    void exportCsv_firstPageReadFails_doesNotCallOutput() {
        AuditRegistryServiceImpl exporter = exportService(10_000);
        when(repository.countGroups(any())).thenReturn(10L);
        when(repository.findGroups(any(), any())).thenThrow(new IllegalStateException("db down"));
        Supplier<OutputStream> output = neverCalled();

        assertThatThrownBy(() -> exporter.exportCsv(filter(null), output))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("db down");

        verifyNoInteractions(output);
    }

    @Test
    @DisplayName("max-rows menor o igual a 0 falla al validar la configuración, y 1 es válido")
    void exportMaxRows_mustBePositive() {
        AuditRegistryServiceImpl zero = exportService(0);
        AuditRegistryServiceImpl negative = exportService(-5);

        assertThatThrownBy(zero::validateExportMaxRows).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(negative::validateExportMaxRows).isInstanceOf(IllegalStateException.class);
        exportService(1).validateExportMaxRows();
    }
}
