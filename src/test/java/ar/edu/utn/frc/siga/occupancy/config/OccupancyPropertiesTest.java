package ar.edu.utn.frc.siga.occupancy.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OccupancyProperties: validación de CAMERA_URL_KEY")
class OccupancyPropertiesTest {

    private static OccupancyProperties properties(String key, boolean required) {
        OccupancyProperties properties = new OccupancyProperties();
        properties.setCameraUrlKey(key);
        properties.setCameraUrlKeyRequired(required);
        return properties;
    }

    private static String keyOfBytes(int length) {
        return Base64.getEncoder().encodeToString("k".repeat(length).getBytes());
    }

    @Test
    @DisplayName("la clave es obligatoria si no se indica lo contrario")
    void keyIsRequiredByDefault() {
        assertThat(new OccupancyProperties().isCameraUrlKeyRequired()).isTrue();
    }

    @ParameterizedTest(name = "clave=\"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("sin clave y obligatoria: no arranca")
    void missingRequiredKeyFails(String key) {
        assertThatThrownBy(() -> properties(key, true).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CAMERA_URL_KEY");
    }

    @ParameterizedTest(name = "clave=\"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("sin clave y no obligatoria: arranca")
    void missingOptionalKeyStarts(String key) {
        assertThatCode(() -> properties(key, false).validate()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("32 bytes en base64, con espacios alrededor: válida")
    void thirtyTwoBytesAreAccepted() {
        assertThatCode(() -> properties(" " + keyOfBytes(32) + "\n", true).validate()).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0} bytes")
    @ValueSource(ints = {16, 31, 33})
    @DisplayName("otro largo falla sin mostrar el valor, aunque la clave no sea obligatoria")
    void wrongLengthFailsWithoutLeakingTheValue(int length) {
        String key = keyOfBytes(length);

        assertThatThrownBy(() -> properties(key, false).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes")
                .hasMessageNotContaining(key);
    }

    @Test
    @DisplayName("base64 inválido falla sin valor ni causa del decoder")
    void invalidBase64FailsWithoutCause() {
        assertThatThrownBy(() -> properties("no-es-base64!!", true).validate())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("no-es-base64")
                .hasNoCause();
    }
}
