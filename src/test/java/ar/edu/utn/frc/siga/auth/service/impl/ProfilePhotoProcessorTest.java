package ar.edu.utn.frc.siga.auth.service.impl;

import static ar.edu.utn.frc.siga.testsupport.TestImages.binaryPng;
import static ar.edu.utn.frc.siga.testsupport.TestImages.read;
import static ar.edu.utn.frc.siga.testsupport.TestImages.transparentPng;
import static ar.edu.utn.frc.siga.testsupport.TestImages.twoColors;
import static ar.edu.utn.frc.siga.testsupport.TestImages.withExifOrientation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.siga.auth.exception.ProfilePhotoException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

@DisplayName("ProfilePhotoProcessor")
class ProfilePhotoProcessorTest {

    private final ProfilePhotoProcessor processor = new ProfilePhotoProcessor();

    @Test
    @DisplayName("un PNG rectangular sale como JPEG cuadrado de 256 px recortado al centro")
    void recodesToSquareJpeg() {
        byte[] result = processor.process(twoColors("png", 600, 300));

        assertThat(result).startsWith((byte) 0xFF, (byte) 0xD8, (byte) 0xFF);
        BufferedImage image = read(result);
        assertThat(image.getWidth()).isEqualTo(256);
        assertThat(image.getHeight()).isEqualTo(256);
        assertRed(image, 20, 128);
        assertBlue(image, 235, 128);
    }

    @Test
    @DisplayName("aplica la orientación EXIF y descarta los metadatos")
    void appliesOrientationAndDropsExif() {
        byte[] result = processor.process(withExifOrientation(twoColors("jpeg", 400, 200), 6));

        BufferedImage image = read(result);
        assertRed(image, 128, 20);
        assertBlue(image, 128, 235);
        assertThat(new String(result, StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
    }

    @Test
    @DisplayName("la transparencia de un PNG queda sobre fondo blanco")
    void flattensTransparencyOnWhite() {
        BufferedImage image = read(processor.process(transparentPng(64)));

        Color pixel = new Color(image.getRGB(128, 128));
        assertThat(pixel.getRed()).isGreaterThan(240);
        assertThat(pixel.getGreen()).isGreaterThan(240);
        assertThat(pixel.getBlue()).isGreaterThan(240);
    }

    @Test
    @DisplayName("rechaza un formato que no sea JPEG o PNG aunque sea una imagen válida")
    void rejectsOtherFormats() {
        assertRejected(twoColors("gif", 10, 10), HttpStatus.BAD_REQUEST, "JPEG o PNG");
    }

    @Test
    @DisplayName("rechaza un archivo vacío")
    void rejectsEmptyFile() {
        assertRejected(new byte[0], HttpStatus.BAD_REQUEST, "Elegí una imagen");
    }

    @Test
    @DisplayName("rechaza bytes con cabecera JPEG que no son una imagen")
    void rejectsCorruptImage() {
        assertRejected(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3},
                HttpStatus.BAD_REQUEST, "No se pudo leer");
    }

    @Test
    @DisplayName("rechaza más de 2 MB con 413")
    void rejectsOversizedFile() {
        byte[] oversized = Arrays.copyOf(twoColors("jpeg", 10, 10), 2 * 1024 * 1024 + 1);

        assertRejected(oversized, HttpStatus.CONTENT_TOO_LARGE, "2 MB");
    }

    @Test
    @DisplayName("rechaza una imagen de más de 25 megapíxeles")
    void rejectsTooManyPixels() {
        assertRejected(binaryPng(6000, 5000), HttpStatus.BAD_REQUEST, "megapíxeles");
    }

    @Test
    @DisplayName("una imagen muy angosta decodifica solo el cuadrado central, no los 25 megapíxeles")
    void decodesOnlyTheCentralSquare() throws IOException {
        BufferedImage decoded = ProfilePhotoProcessor.decode(binaryPng(40000, 600), "png");

        assertThat(decoded.getWidth()).isEqualTo(600);
        assertThat(decoded.getHeight()).isEqualTo(600);
    }

    @Test
    @DisplayName("rechaza un JPEG con una cantidad anormal de pasadas")
    void rejectsScanBomb() {
        byte[] jpeg = twoColors("jpeg", 32, 32);
        byte[] bomb = Arrays.copyOf(jpeg, jpeg.length + 2 * 200);
        for (int i = jpeg.length; i < bomb.length; i += 2) {
            bomb[i] = (byte) 0xFF;
            bomb[i + 1] = (byte) 0xDA;
        }

        assertRejected(bomb, HttpStatus.BAD_REQUEST, "No se pudo leer");
    }

    private void assertRejected(byte[] source, HttpStatus status, String detail) {
        assertThatThrownBy(() -> processor.process(source))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(status))
                .hasMessageContaining(detail);
    }

    private static void assertRed(BufferedImage image, int x, int y) {
        Color pixel = new Color(image.getRGB(x, y));
        assertThat(pixel.getRed()).isGreaterThan(200);
        assertThat(pixel.getBlue()).isLessThan(60);
    }

    private static void assertBlue(BufferedImage image, int x, int y) {
        Color pixel = new Color(image.getRGB(x, y));
        assertThat(pixel.getBlue()).isGreaterThan(200);
        assertThat(pixel.getRed()).isLessThan(60);
    }
}
