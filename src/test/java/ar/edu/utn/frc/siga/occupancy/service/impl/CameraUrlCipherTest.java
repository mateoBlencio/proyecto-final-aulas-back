package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.exception.CameraEncryptionUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("CameraUrlCipher")
class CameraUrlCipherTest {

    private static final String URL = "rtsp://camuser:s3cr3tpass@172.16.1.10:554/Streaming/Channels/101";

    private final CameraUrlCipher cipher = cipherWithKey('a');

    private static CameraUrlCipher cipherWithKey(char fill) {
        OccupancyProperties properties = new OccupancyProperties();
        properties.setCameraUrlKey(Base64.getEncoder().encodeToString(String.valueOf(fill).repeat(32).getBytes()));
        return new CameraUrlCipher(properties);
    }

    @Test
    @DisplayName("ida y vuelta devuelve la URL original")
    void roundTrip() {
        assertThat(cipher.decrypt(7L, cipher.encrypt(7L, URL))).isEqualTo(URL);
    }

    @Test
    @DisplayName("el resultado empieza con v1: y no contiene usuario, clave ni host, tampoco al decodificarlo")
    void outputDoesNotExposeTheUrl() {
        String encrypted = cipher.encrypt(7L, URL);

        assertThat(encrypted).startsWith("v1:");
        String decoded = new String(Base64.getDecoder().decode(encrypted.substring(3)));
        assertThat(encrypted).doesNotContain("camuser", "s3cr3tpass", "172.16.1.10");
        assertThat(decoded).doesNotContain("camuser", "s3cr3tpass", "172.16.1.10");
    }

    @Test
    @DisplayName("dos cifrados de la misma URL difieren y ambos descifran")
    void everyCallUsesANewIv() {
        String first = cipher.encrypt(7L, URL);
        String second = cipher.encrypt(7L, URL);

        assertThat(first).isNotEqualTo(second);
        assertThat(cipher.decrypt(7L, first)).isEqualTo(URL);
        assertThat(cipher.decrypt(7L, second)).isEqualTo(URL);
    }

    @Test
    @DisplayName("el valor de un aula no descifra como de otra (AAD)")
    void otherClassroomCannotDecrypt() {
        String encrypted = cipher.encrypt(7L, URL);

        assertThatThrownBy(() -> cipher.decrypt(8L, encrypted))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aula 8")
                .hasMessageNotContaining(encrypted);
    }

    @ParameterizedTest(name = "byte {0}")
    @ValueSource(ints = {0, 12, -1})
    @DisplayName("un byte alterado (IV, texto o tag) no descifra")
    void tamperedPayloadFails(int position) {
        byte[] payload = Base64.getDecoder().decode(cipher.encrypt(7L, URL).substring(3));
        payload[position < 0 ? payload.length - 1 : position] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(payload);

        assertThatThrownBy(() -> cipher.decrypt(7L, tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("otra clave no descifra")
    void otherKeyFails() {
        String encrypted = cipher.encrypt(7L, URL);

        assertThatThrownBy(() -> cipherWithKey('b').decrypt(7L, encrypted)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {"v2:AAAA", "AAAA", "v1:", "v1:%%%%", "v1:AAAAAAAAAAAAAAAA"})
    @DisplayName("prefijo desconocido, base64 roto o payload corto: IllegalStateException")
    void unreadableValueFails(String value) {
        assertThatThrownBy(() -> cipher.decrypt(7L, value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aula 7");
    }

    @Test
    @DisplayName("sin clave configurada, cifrar y descifrar dan CameraEncryptionUnavailableException")
    void withoutKeyNothingWorks() {
        CameraUrlCipher withoutKey = new CameraUrlCipher(new OccupancyProperties());

        assertThatThrownBy(withoutKey::requireAvailable).isInstanceOf(CameraEncryptionUnavailableException.class);
        assertThatThrownBy(() -> withoutKey.encrypt(7L, URL)).isInstanceOf(CameraEncryptionUnavailableException.class);
        assertThatThrownBy(() -> withoutKey.decrypt(7L, "v1:AAAA"))
                .isInstanceOf(CameraEncryptionUnavailableException.class);
    }
}
