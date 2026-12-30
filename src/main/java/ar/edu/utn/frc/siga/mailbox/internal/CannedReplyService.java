package ar.edu.utn.frc.siga.mailbox.internal;

import ar.edu.utn.frc.siga.common.exception.ResourceNotFoundException;
import ar.edu.utn.frc.siga.mailbox.dto.request.CannedReplyRequestDto;
import ar.edu.utn.frc.siga.mailbox.dto.response.CannedReplyDto;
import ar.edu.utn.frc.siga.mailbox.exception.DuplicateCannedReplyException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class CannedReplyService {

    private final CannedReplyRepository repository;

    @Transactional(readOnly = true)
    public List<CannedReplyDto> list() {
        return repository.findAllByOrderByNameAsc().stream().map(CannedReply::toDto).toList();
    }

    public CannedReplyDto create(CannedReplyRequestDto reply, String author) {
        requireFreeName(reply.name(), null);
        return repository.save(new CannedReply(reply, author)).toDto();
    }

    public CannedReplyDto update(Long id, CannedReplyRequestDto changes, String author) {
        CannedReply reply = find(id);
        requireFreeName(changes.name(), id);
        reply.update(changes, author);
        return reply.toDto();
    }

    public void delete(Long id) {
        repository.delete(find(id));
    }

    private CannedReply find(Long id) {
        return repository.findById(id).orElseThrow(() -> ResourceNotFoundException.of("CannedReply", id));
    }

    private void requireFreeName(String name, Long id) {
        repository.findByNameIgnoreCase(name.strip()).filter(reply -> !reply.getId().equals(id)).ifPresent(reply -> {
            throw new DuplicateCannedReplyException();
        });
    }
}
