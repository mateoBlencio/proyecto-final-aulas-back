package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.auth.exception.ProfilePhotoException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Component;

/** Validates an uploaded photo and recodes it to a square JPEG, which drops every metadata block. */
@Component
class ProfilePhotoProcessor {

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 25_000_000L;
    private static final int SIDE = 256;
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    byte[] process(byte[] source) {
        if (source.length == 0) {
            throw ProfilePhotoException.missingFile();
        }
        if (source.length > MAX_BYTES) {
            throw ProfilePhotoException.tooLarge();
        }
        boolean jpeg = startsWith(source, JPEG_MAGIC);
        if (!jpeg && !startsWith(source, PNG_MAGIC)) {
            throw ProfilePhotoException.unsupportedFormat();
        }
        try {
            BufferedImage decoded = decode(source, jpeg ? "jpeg" : "png");
            return encode(square(decoded, jpeg ? JpegOrientation.of(source) : 1));
        } catch (ProfilePhotoException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw ProfilePhotoException.unreadable();
        }
    }

    private static boolean startsWith(byte[] source, byte[] magic) {
        return source.length >= magic.length && Arrays.equals(source, 0, magic.length, magic, 0, magic.length);
    }

    private static BufferedImage decode(byte[] source, String format) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        ImageReader reader = readers.next();
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
            reader.setInput(input, true, true);
            long width = reader.getWidth(0);
            long height = reader.getHeight(0);
            if (width * height > MAX_PIXELS) {
                throw ProfilePhotoException.tooManyPixels();
            }
            ImageReadParam param = reader.getDefaultReadParam();
            int step = (int) Math.max(1, Math.min(width, height) / (SIDE * 2));
            param.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, param);
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage square(BufferedImage source, int orientation) {
        int side = Math.min(source.getWidth(), source.getHeight());
        BufferedImage cropped = source.getSubimage(
                (source.getWidth() - side) / 2, (source.getHeight() - side) / 2, side, side);
        BufferedImage target = new BufferedImage(SIDE, SIDE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, SIDE, SIDE);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        AffineTransform transform = JpegOrientation.transform(orientation, SIDE);
        transform.scale((double) SIDE / side, (double) SIDE / side);
        graphics.drawImage(cropped, transform, null);
        graphics.dispose();
        return target;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }
}
