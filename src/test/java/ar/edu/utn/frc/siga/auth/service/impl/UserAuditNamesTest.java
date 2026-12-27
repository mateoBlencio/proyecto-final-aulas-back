package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.siga.audit.AuditUser;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserAuditNames")
class UserAuditNamesTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserAuditNames userAuditNames;

    private record ProfileProjectionStub(String email, String firstName, String lastName)
            implements UserRepository.UserProfile {

        @Override
        public Long getId() {
            return 1L;
        }

        @Override
        public String getEmail() {
            return email;
        }

        @Override
        public String getFirstName() {
            return firstName;
        }

        @Override
        public String getLastName() {
            return lastName;
        }

        @Override
        public Instant getPhotoUpdatedAt() {
            return null;
        }

        @Override
        public AvatarStyle getAvatarStyle() {
            return null;
        }

        @Override
        public String getAvatarSeed() {
            return null;
        }
    }

    private static UserRepository.UserProfile user(String email, String firstName, String lastName) {
        return new ProfileProjectionStub(email, firstName, lastName);
    }

    @Test
    @DisplayName("consulta con emails normalizados y devuelve el nombre bajo la clave original de la revisión")
    @SuppressWarnings("unchecked")
    void usersKeepsOriginalKey() {
        when(userRepository.findProfilesByEmailIn(any()))
                .thenReturn(List.of(user("jperez@sistemas.frc.utn.edu.ar", "Juan", "Pérez")));

        Map<String, AuditUser> users = userAuditNames.users(List.of("JPerez@Sistemas.FRC.utn.edu.ar"));

        assertThat(users).containsOnlyKeys("JPerez@Sistemas.FRC.utn.edu.ar");
        assertThat(users.values()).extracting(AuditUser::fullName).containsExactly("Juan Pérez");
        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(userRepository).findProfilesByEmailIn(captor.capture());
        assertThat(captor.getValue()).containsExactly("jperez@sistemas.frc.utn.edu.ar");
    }

    @Test
    @DisplayName("dos variantes del mismo email reciben el mismo nombre, cada una bajo su clave")
    void usersResolvesEveryVariant() {
        when(userRepository.findProfilesByEmailIn(any()))
                .thenReturn(List.of(user("ana@frc.utn.edu.ar", "Ana", "López")));

        Map<String, AuditUser> users = userAuditNames.users(List.of("ana@frc.utn.edu.ar", "ANA@frc.utn.edu.ar"));

        assertThat(users).containsOnlyKeys("ana@frc.utn.edu.ar", "ANA@frc.utn.edu.ar");
        assertThat(users.values()).extracting(AuditUser::fullName).containsOnly("Ana López");
    }

    @Test
    @DisplayName("un email sin usuario no aparece en el mapa; un usuario sin nombre sale con el nombre nulo")
    void usersSkipsUnknown() {
        when(userRepository.findProfilesByEmailIn(any()))
                .thenReturn(List.of(user("sinnombre@frc.utn.edu.ar", null, " ")));

        Map<String, AuditUser> users = userAuditNames.users(
                List.of("sinnombre@frc.utn.edu.ar", "nadie@frc.utn.edu.ar"));

        assertThat(users).containsOnlyKeys("sinnombre@frc.utn.edu.ar");
        assertThat(users.get("sinnombre@frc.utn.edu.ar").fullName()).isNull();
    }
}
