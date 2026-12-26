package ar.edu.utn.frc.siga.auth.service.impl;

import java.awt.geom.AffineTransform;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** EXIF orientation (1 to 8) of a JPEG, which cameras use instead of rotating the pixels. */
final class JpegOrientation {

    private static final int APP1 = 0xE1;
    private static final int START_OF_SCAN = 0xDA;
    private static final int ORIENTATION_TAG = 0x0112;
    private static final int EXIF_HEADER = 0x45786966;

    private JpegOrientation() {
    }

    static int of(byte[] jpeg) {
        ByteBuffer buffer = ByteBuffer.wrap(jpeg);
        int position = 2;
        while (position + 4 <= jpeg.length) {
            int marker = buffer.get(position + 1) & 0xFF;
            int length = buffer.getShort(position + 2) & 0xFFFF;
            if (marker == START_OF_SCAN) {
                break;
            }
            if (marker == APP1 && position + 10 <= jpeg.length && buffer.getInt(position + 4) == EXIF_HEADER) {
                int end = Math.min(jpeg.length, position + 2 + length);
                return read(ByteBuffer.wrap(jpeg, position + 10, Math.max(0, end - position - 10)).slice());
            }
            position += 2 + length;
        }
        return 1;
    }

    private static int read(ByteBuffer tiff) {
        if (tiff.limit() < 8) {
            return 1;
        }
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        if (directory < 0 || directory > tiff.limit() - 2) {
            return 1;
        }
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if (entry + 12 > tiff.limit()) {
                break;
            }
            if ((tiff.getShort(entry) & 0xFFFF) == ORIENTATION_TAG) {
                return tiff.getShort(entry + 8);
            }
        }
        return 1;
    }

    static AffineTransform transform(int orientation, int side) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, side, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, side, side);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, side);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, side, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, side, side);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, side);
            default -> new AffineTransform();
        };
    }
}
