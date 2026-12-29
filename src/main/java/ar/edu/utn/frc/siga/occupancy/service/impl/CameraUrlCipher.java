package ar.edu.utn.frc.siga.occupancy.service.impl;

import ar.edu.utn.frc.siga.occupancy.config.OccupancyProperties;
import ar.edu.utn.frc.siga.occupancy.exception.CameraEncryptionUnavailableException;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
class CameraUrlCipher {

    private static final String PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKey key;

    CameraUrlCipher(OccupancyProperties properties) {
        String encoded = properties.getCameraUrlKey();
        this.key = encoded == null || encoded.isBlank()
                ? null
                : new SecretKeySpec(Base64.getDecoder().decode(encoded.trim()), "AES");
    }

    void requireAvailable() {
        if (key == null) {
            throw new CameraEncryptionUnavailableException();
        }
    }

    String encrypt(Long classroomId, String url) {
        requireAvailable();
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, classroomId, iv)
                    .doFinal(url.getBytes(StandardCharsets.UTF_8));
            byte[] payload = ByteBuffer.allocate(IV_BYTES + encrypted.length).put(iv).put(encrypted).array();
            return PREFIX + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar la URL de la cámara del aula " + classroomId, e);
        }
    }

    String decrypt(Long classroomId, String encrypted) {
        requireAvailable();
        String failure = "No se pudo descifrar la URL de la cámara del aula " + classroomId;
        if (encrypted == null || !encrypted.startsWith(PREFIX)) {
            throw new IllegalStateException(failure);
        }
        try {
            byte[] payload = Base64.getDecoder().decode(encrypted.substring(PREFIX.length()));
            if (payload.length <= IV_BYTES) {
                throw new IllegalStateException(failure);
            }
            byte[] iv = new byte[IV_BYTES];
            ByteBuffer.wrap(payload).get(iv);
            byte[] plain = cipher(Cipher.DECRYPT_MODE, classroomId, iv)
                    .doFinal(payload, IV_BYTES, payload.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException(failure, e);
        }
    }

    private Cipher cipher(int mode, Long classroomId, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(String.valueOf(classroomId).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
