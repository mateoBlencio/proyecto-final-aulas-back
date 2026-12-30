package ar.edu.utn.frc.siga.mailbox.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

interface MailDraftRepository extends JpaRepository<MailDraft, Long> {

    List<MailDraft> findByAuthorOrderByUpdatedAtDesc(String author);

    Optional<MailDraft> findByIdAndAuthor(Long id, String author);

    void deleteByIdAndAuthor(Long id, String author);
}
