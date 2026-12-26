package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.common.model.UnavailableReason;
import ar.edu.utn.frc.siga.space.dto.response.ClassroomResponseDto;
import ar.edu.utn.frc.siga.space.service.ClassroomService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ClassroomCameraAuditLabelProvider")
class ClassroomCameraAuditLabelProviderTest {

    @Mock
    private ClassroomService classroomService;

    @InjectMocks
    private ClassroomCameraAuditLabelProvider provider;

    private static AuditedRecord record(String id) {
        return new AuditedRecord(id, Map.of());
    }

    private static ClassroomResponseDto classroom(UnavailableReason reason) {
        return new ClassroomResponseDto(7L, 101, 40, 3L, "Central", 1L, "Aula", reason, true);
    }

    @Test
    @DisplayName("el aula sale del id del registro; etiqueta larga y de resumen")
    void labelsUseTheRecordId() {
        when(classroomService.findByIdsIncludingDeactivated(Set.of(7L))).thenReturn(List.of(classroom(null)));

        assertThat(provider.labels(List.of(record("7")))).containsExactly(Map.entry("7", "Cámara del Aula 101, Central"));
        assertThat(provider.summaryLabels(List.of(record("7"))))
                .containsExactly(Map.entry("7", "Cámara del Aula 101 (Central)"));
    }

    @Test
    @DisplayName("un aula dada de baja conserva su etiqueta")
    void deactivatedClassroomKeepsItsLabel() {
        when(classroomService.findByIdsIncludingDeactivated(Set.of(7L)))
                .thenReturn(List.of(classroom(UnavailableReason.values()[0])));

        assertThat(provider.labels(List.of(record("7")))).containsEntry("7", "Cámara del Aula 101, Central");
    }

    @Test
    @DisplayName("aula inexistente: sin etiqueta")
    void unknownClassroomHasNoLabel() {
        when(classroomService.findByIdsIncludingDeactivated(Set.of(99L))).thenReturn(List.of());

        assertThat(provider.labels(List.of(record("99")))).isEmpty();
    }

    @Test
    @DisplayName("id no numérico: no consulta aulas")
    void nonNumericIdIsIgnored() {
        assertThat(provider.labels(List.of(record("abc")))).isEmpty();
        verifyNoInteractions(classroomService);
    }
}
