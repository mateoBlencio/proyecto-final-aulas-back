package ar.edu.utn.frc.siga.auth.service.impl;

import ar.edu.utn.frc.siga.audit.AuditOperation;
import ar.edu.utn.frc.siga.auth.exception.ProfilePhotoException;
import ar.edu.utn.frc.siga.auth.model.User;
import ar.edu.utn.frc.siga.auth.model.UserPhoto;
import ar.edu.utn.frc.siga.auth.repository.UserPhotoRepository;
import ar.edu.utn.frc.siga.auth.repository.UserRepository;
import ar.edu.utn.frc.siga.auth.service.UserPhotoService;
import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
class UserPhotoServiceImpl implements UserPhotoService {

    private static final String CONTENT_TYPE = "image/jpeg";

    private final UserRepository userRepository;
    private final UserPhotoRepository userPhotoRepository;
    private final ProfilePhotoProcessor processor;

    @Override
    @Transactional
    @AuditOperation(value = "Cambio de foto de perfil", subject = "User")
    public void replace(String email, byte[] source) {
        byte[] content = processor.process(source);
        User user = findOwn(email);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        userPhotoRepository.save(new UserPhoto(user.getId(), content, CONTENT_TYPE, now));
        user.setPhotoUpdatedAt(now);
        userRepository.save(user);
        log.info("Foto de perfil actualizada: userId={}", user.getId());
    }

    @Override
    @Transactional
    @AuditOperation(value = "Eliminación de foto de perfil", subject = "User")
    public void remove(String email) {
        User user = findOwn(email);
        if (user.getPhotoUpdatedAt() == null) {
            return;
        }
        userPhotoRepository.deleteById(user.getId());
        user.setPhotoUpdatedAt(null);
        userRepository.save(user);
        log.info("Foto de perfil eliminada: userId={}", user.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public Instant findUpdatedAt(Long userId) {
        Instant updatedAt = userRepository.findById(userId)
                .orElseThrow(() -> ResourceNotFoundException.of("User", userId))
                .getPhotoUpdatedAt();
        if (updatedAt == null) {
            throw ProfilePhotoException.notFound();
        }
        return updatedAt;
    }

    @Override
    @Transactional(readOnly = true)
    public UserPhoto find(Long userId) {
        return userPhotoRepository.findById(userId).orElseThrow(ProfilePhotoException::notFound);
    }

    private User findOwn(String email) {
        return userRepository.findByEmailAndEnabledTrue(email)
                .orElseThrow(() -> ResourceNotFoundException.of("User", email));
    }
}
