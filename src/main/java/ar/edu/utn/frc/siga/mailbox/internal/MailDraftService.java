package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.mailbox.dto.request.MailDraftRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.MailDraftDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class MailDraftService {

    private final MailDraftRepository repository;

    @Transactional(readOnly = true)
    public List<MailDraftDto> list(String author) {
        return repository.findByAuthorOrderByUpdatedAtDesc(author).stream().map(MailDraft::toDto).toList();
    }

    public MailDraftDto create(MailDraftRequestDto draft, String author) {
        return repository.saveAndFlush(new MailDraft(author, draft)).toDto();
    }

    public MailDraftDto update(Long id, MailDraftRequestDto changes, String author) {
        MailDraft draft = repository.findByIdAndAuthor(id, author)
                .orElseThrow(() -> ResourceNotFoundException.of("MailDraft", id));
        draft.update(changes);
        return repository.saveAndFlush(draft).toDto();
    }

    public void delete(Long id, String author) {
        repository.deleteByIdAndAuthor(id, author);
    }
}
