package ar.edu.utn.frc.siga.auth.service;

import ar.edu.utn.frc.siga.common.model.AvatarStyle;
import ar.edu.utn.frc.siga.auth.model.UserPhoto;
import java.time.Instant;

public interface UserPhotoService {

    int MAX_BYTES = 2 * 1024 * 1024;

    void replace(String email, byte[] source);

    /** Replaces the photo, if any. */
    void chooseAvatar(String email, AvatarStyle style, String seed);

    /** Removes the photo or the avatar, whichever the user has. */
    void remove(String email);

    /** Moment of the current photo, without loading its bytes. */
    Instant findUpdatedAt(Long userId);

    UserPhoto find(Long userId);
}
