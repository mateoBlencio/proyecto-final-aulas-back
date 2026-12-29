package ar.edu.utn.frc.siga.occupancy.dto;

import ar.edu.utn.frc.siga.occupancy.dto.request.ClassroomCameraRequestDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ClassroomCameraRequestDto")
class ClassroomCameraRequestDtoTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    private static boolean isValid(String url) {
        return validator.validate(new ClassroomCameraRequestDto(url, null, "clave")).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "rtsp://admin:clave@172.16.1.10:554/Streaming/Channels/101",
            "rtsps://admin:clave@camara.frc.utn.edu.ar/live",
            "RTSP://admin:clave@10.0.0.1/1",
            "rtsp://admin:cl%40ve@10.0.0.1:554/cam?channel=1",
            "rtsp://admin:cl:ve@10.0.0.1/1"
    })
    @DisplayName("URLs con credenciales, host y ruta son válidas")
    void validUrls(String url) {
        assertThat(isValid(url)).isTrue();
    }

    @ParameterizedTest(name = "\"{0}\"")
    @NullSource
    @ValueSource(strings = {
            "",
            "http://admin:clave@10.0.0.1/1",
            "rtsp://10.0.0.1:554/1",
            "rtsp://admin@10.0.0.1/1",
            "rtsp://:clave@10.0.0.1/1",
            "rtsp://admin:@10.0.0.1/1",
            "rtsp://admin:cl@ve@10.0.0.1/1",
            "rtsp://admin:clave@10.0.0.1",
            "rtsp://admin:clave@10.0.0.1/",
            "rtsp://admin:cla ve@10.0.0.1/1",
            "rtsp://admin:clave@/1"
    })
    @DisplayName("sin esquema rtsp(s), credenciales, host o ruta se rechaza")
    void invalidUrls(String url) {
        assertThat(isValid(url)).isFalse();
    }

    @Test
    @DisplayName("2048 caracteres es válido y 2049 no")
    void maximumLength() {
        String base = "rtsp://u:p@h/";

        assertThat(isValid(base + "a".repeat(2048 - base.length()))).isTrue();
        assertThat(isValid(base + "a".repeat(2049 - base.length()))).isFalse();
    }

    @Test
    @DisplayName("toString no muestra usuario, clave ni ruta")
    void toStringIsMasked() {
        String text = new ClassroomCameraRequestDto(
                "rtsp://camuser:s3cr3tpass@172.16.1.10:554/Streaming/Channels/101", true, "clave").toString();

        assertThat(text).contains("rtsp://***@172.16.1.10:554/...", "allowUnverified=true")
                .doesNotContain("camuser", "s3cr3tpass", "Streaming");
    }

    @Test
    @DisplayName("allowUnverified omitido o false no habilita; true sí")
    void unverifiedAllowedOnlyWhenTrue() {
        assertThat(new ClassroomCameraRequestDto("x", null, "clave").unverifiedAllowed()).isFalse();
        assertThat(new ClassroomCameraRequestDto("x", false, "clave").unverifiedAllowed()).isFalse();
        assertThat(new ClassroomCameraRequestDto("x", true, "clave").unverifiedAllowed()).isTrue();
    }
}
