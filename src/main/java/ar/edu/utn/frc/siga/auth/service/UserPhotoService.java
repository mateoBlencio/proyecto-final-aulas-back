package ar.edu.utn.frc.siga.auth.service;

import ar.edu.utn.frc.siga.auth.model.UserPhoto;
import java.time.Instant;

public interface UserPhotoService {

    int MAX_BYTES = 2 * 1024 * 1024;

    void replace(String email, byte[] source);

    void remove(String email);

    /** Moment of the current photo, without loading its bytes. */
    Instant findUpdatedAt(Long userId);

    UserPhoto find(Long userId);
}
