package ar.edu.utn.frc.siga.occupancy.exception;

import ar.edu.utn.frc.siga.cameracount.exception.CameraCountUnavailableException;
import ar.edu.utn.frc.siga.cameracount.model.CameraProbeFailure;
import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Excepciones de la cámara del aula: cada una trae su code para el front")
class CameraExceptionCodesTest {

    static Stream<Arguments> exceptions() {
        return Stream.of(
                Arguments.of(new ClassroomCameraAlreadyExistsException(1L), "CAMERA_ALREADY_EXISTS"),
                Arguments.of(new ClassroomUnavailableForCameraException(1L), "CLASSROOM_UNAVAILABLE_FOR_CAMERA"),
                Arguments.of(new CameraEncryptionUnavailableException(), "CAMERA_ENCRYPTION_UNAVAILABLE"),
                Arguments.of(new CameraUrlUnreadableException(1L), "CAMERA_URL_UNREADABLE"),
                Arguments.of(new CameraNotConnectingException(CameraProbeFailure.values()[0]),
                        "CAMERA_NOT_CONNECTING"),
                Arguments.of(new CameraProbeUnavailableException(new CameraCountUnavailableException("caído")),
                        "CAMERA_PROBE_UNAVAILABLE"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("exceptions")
    void carriesCode(SigaAppException exception, String code) {
        assertThat(exception.getProperties()).containsEntry("code", code);
    }
}
