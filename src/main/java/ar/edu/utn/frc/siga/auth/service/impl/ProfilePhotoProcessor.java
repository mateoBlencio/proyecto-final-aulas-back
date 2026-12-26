package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.auth.exception.ProfilePhotoException;
import ar.edu.utn.frc.siga.auth.service.UserPhotoService;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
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
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Component;

/** Validates an uploaded photo and recodes it to a square JPEG, which drops every metadata block. */
@Component
class ProfilePhotoProcessor {

    private static final long MAX_PIXELS = 25_000_000L;
    private static final int MAX_SCANS = 100;
    private static final int SIDE = 256;
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    byte[] process(byte[] source) {
        if (source.length == 0) {
            throw ProfilePhotoException.missingFile();
        }
        if (source.length > UserPhotoService.MAX_BYTES) {
            throw ProfilePhotoException.tooLarge();
        }
        boolean jpeg = startsWith(source, JPEG_MAGIC);
        if (!jpeg && !startsWith(source, PNG_MAGIC)) {
            throw ProfilePhotoException.unsupportedFormat();
        }
        if (jpeg && countScans(source) > MAX_SCANS) {
            throw ProfilePhotoException.unreadable();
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

    private static int countScans(byte[] jpeg) {
        int scans = 0;
        for (int i = 0; i + 1 < jpeg.length; i++) {
            if (jpeg[i] == (byte) 0xFF && jpeg[i + 1] == (byte) 0xDA) {
                scans++;
            }
        }
        return scans;
    }

    static BufferedImage decode(byte[] source, String format) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        ImageReader reader = readers.next();
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if ((long) width * height > MAX_PIXELS) {
                throw ProfilePhotoException.tooManyPixels();
            }
            ImageReadParam param = reader.getDefaultReadParam();
            int side = Math.min(width, height);
            int step = Math.max(1, side / (SIDE * 2));
            param.setSourceRegion(new Rectangle((width - side) / 2, (height - side) / 2, side, side));
            param.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, param);
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage square(BufferedImage source, int orientation) {
        BufferedImage target = new BufferedImage(SIDE, SIDE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, SIDE, SIDE);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        AffineTransform transform = JpegOrientation.transform(orientation, SIDE);
        transform.scale((double) SIDE / source.getWidth(), (double) SIDE / source.getHeight());
        graphics.drawImage(source, transform, null);
        graphics.dispose();
        return target;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }
}
