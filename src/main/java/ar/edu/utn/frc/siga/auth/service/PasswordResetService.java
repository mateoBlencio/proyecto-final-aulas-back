package ar.edu.utn.frc.siga.auth.service;

import ar.edu.utn.frc.siga.auth.model.User;

public interface PasswordResetService {

    void requestReset(String email, String ip);

    void issueResetLink(String normalizedEmail);

    void invite(User user);

    void reset(String rawToken, String newPassword, String ip);

    int purgeExpired();
}
