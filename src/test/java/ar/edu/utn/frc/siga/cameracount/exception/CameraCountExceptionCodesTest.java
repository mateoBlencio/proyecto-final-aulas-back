package ar.edu.utn.frc.siga.cameracount.exception;

import ar.edu.utn.frc.siga.common.exception.SigaAppException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Excepciones del servicio de conteo: cada una trae su code para el front")
class CameraCountExceptionCodesTest {

    static Stream<Arguments> exceptions() {
        RuntimeException cause = new RuntimeException("causa");
        return Stream.of(
                Arguments.of(new InvalidCameraUrlException("x"), "CAMERA_URL_INVALID"),
                Arguments.of(new CameraCountFailedException("x"), "CAMERA_COUNT_FAILED"),
                Arguments.of(new CameraCountFailedException("x", cause), "CAMERA_COUNT_FAILED"),
                Arguments.of(new CameraCountUnauthorizedException("x"), "CAMERA_COUNT_FAILED"),
                Arguments.of(new CameraCountUnavailableException("x"), "CAMERA_COUNT_UNAVAILABLE"),
                Arguments.of(new CameraCountUnavailableException("x", cause), "CAMERA_COUNT_UNAVAILABLE"),
                Arguments.of(CameraCountUnavailableException.retryAfter("x", "10"), "CAMERA_COUNT_UNAVAILABLE"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("exceptions")
    void carriesCode(SigaAppException exception, String code) {
        assertThat(exception.getProperties()).containsEntry("code", code);
    }
}
