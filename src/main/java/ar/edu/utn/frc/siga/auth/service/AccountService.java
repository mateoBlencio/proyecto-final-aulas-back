package ar.edu.utn.frc.siga.auth.service;

import org.springframework.modulith.NamedInterface;
import ar.edu.utn.frc.siga.auth.dto.request.ChangePasswordRequest;
import ar.edu.utn.frc.siga.auth.dto.request.UpdateProfileRequest;
import ar.edu.utn.frc.siga.auth.dto.response.MeResponseDto;
import ar.edu.utn.frc.siga.auth.dto.response.TokenResponse;
import ar.edu.utn.frc.siga.auth.model.TourSection;
import ar.edu.utn.frc.siga.auth.security.SecurityUser;

@NamedInterface("api")
public interface AccountService {

    MeResponseDto me(SecurityUser principal);

    MeResponseDto updateProfile(SecurityUser principal, UpdateProfileRequest request);

    void markTourSeen(SecurityUser principal, TourSection section);

    void restartTours(SecurityUser principal);

    void confirmPassword(SecurityUser principal, String currentPassword, String ip);

    TokenResponse changePassword(SecurityUser principal, ChangePasswordRequest request, String ip);
}
