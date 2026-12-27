package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.audit.AuditedRecord;
import ar.edu.utn.frc.siga.auth.model.RoleAssignment;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository.UserProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RoleAssignmentAuditLabelProvider")
class RoleAssignmentAuditLabelProviderTest {

    @Mock
    private UserRepository userRepository;

    private RoleAssignmentAuditLabelProvider provider;

    @BeforeEach
    void setUp() {
        provider = new RoleAssignmentAuditLabelProvider(userRepository);
    }

    private static UserProfile profile(Long id, String email, String firstName, String lastName) {
        UserProfile profile = mock(UserProfile.class);
        lenient().when(profile.getId()).thenReturn(id);
        lenient().when(profile.getEmail()).thenReturn(email);
        lenient().when(profile.getFirstName()).thenReturn(firstName);
        lenient().when(profile.getLastName()).thenReturn(lastName);
        lenient().when(profile.fullName()).thenCallRealMethod();
        return profile;
    }

    private static AuditedRecord record(String id, String role, Long userId) {
        Map<String, Object> values = new HashMap<>();
        values.put("role", role);
        values.put("user", userId);
        return new AuditedRecord(id, values);
    }

    @Test
    @DisplayName("entityType es RoleAssignment")
    void entityType_isRoleAssignment() {
        assertThat(provider.entityType()).isEqualTo(RoleAssignment.class);
    }

    @Test
    @DisplayName("formato '{rol en español} de {nombre y apellido}'; el resumen conserva el email")
    void labels_roleAndEmail() {
        UserProfile ana = profile(7L, "ana@frc.utn.edu.ar", "Ana", "Gómez");
        when(userRepository.findProfilesByIdIn(any())).thenReturn(List.of(ana));

        Map<String, String> labels = provider.labels(List.of(record("1", "ADMINISTRADOR", 7L)));

        assertThat(labels).containsExactly(Map.entry("1", "Administrador de Ana Gómez"));
    }

    @Test
    @DisplayName("una sola consulta de emails para todos los registros, con los ids de usuario sin repetir")
    @SuppressWarnings("unchecked")
    void labels_severalRecords_oneBatchLookup() {
        UserProfile ana = profile(7L, "ana@frc.utn.edu.ar", "Ana", "Gómez");
        UserProfile luis = profile(8L, "luis@frc.utn.edu.ar", " ", null);
        when(userRepository.findProfilesByIdIn(any())).thenReturn(List.of(ana, luis));

        Map<String, String> labels = provider.labels(List.of(
                record("1", "CONSULTA", 7L), record("2", "ADMINISTRADOR", 7L), record("3", "CONSULTA", 8L)));

        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(userRepository, times(1)).findProfilesByIdIn(ids.capture());
        assertThat(ids.getValue()).containsExactlyInAnyOrder(7L, 8L);
        assertThat(labels).containsOnly(
                Map.entry("1", "Consulta de Ana Gómez"),
                Map.entry("2", "Administrador de Ana Gómez"),
                Map.entry("3", "Consulta de luis@frc.utn.edu.ar"));
    }

    @Test
    @DisplayName("si no se encuentra el usuario muestra solo el rol")
    void labels_userNotFound_showsOnlyRole() {
        when(userRepository.findProfilesByIdIn(any())).thenReturn(List.of());

        assertThat(provider.labels(List.of(record("1", "CONSULTA", 7L)))).containsExactly(Map.entry("1", "Consulta"));
    }

    @Test
    @DisplayName("sin usuario en el estado muestra solo el rol y no consulta emails")
    void labels_noUserId_showsOnlyRoleWithoutLookup() {
        assertThat(provider.labels(List.of(record("1", "CONSULTA", null)))).containsExactly(Map.entry("1", "Consulta"));

        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("sin rol el registro no tiene etiqueta aunque exista el usuario")
    void labels_noRole_hasNoLabel() {
        UserProfile ana = profile(7L, "ana@frc.utn.edu.ar", "Ana", "Gómez");
        when(userRepository.findProfilesByIdIn(any())).thenReturn(List.of(ana));

        assertThat(provider.labels(List.of(record("1", null, 7L)))).isEmpty();
    }
}
