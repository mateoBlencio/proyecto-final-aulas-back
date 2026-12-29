package ar.edu.utn.frc.siga.notification.internal.service;

import ar.edu.utn.frc.siga.common.util.HtmlText;
import ar.edu.utn.frc.siga.notification.api.NotificationChannel;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import ar.edu.utn.frc.siga.notification.api.SentMail;
import ar.edu.utn.frc.siga.notification.api.SentMailQuery;
import ar.edu.utn.frc.siga.notification.api.SentMailStatus;
import ar.edu.utn.frc.siga.notification.internal.model.NotificationStatus;
import ar.edu.utn.frc.siga.notification.internal.repository.NotificationRepository;
import ar.edu.utn.frc.siga.notification.internal.repository.SentMailRow;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class SentMailQueryImpl implements SentMailQuery {

    private static final Limit MAX_ROWS = Limit.of(1000);
    private static final String MESSAGE_CELL = "id=\"mensaje\"";

    private final NotificationRepository repository;

    @Override
    public List<SentMail> findSince(Set<NotificationTemplate> templates, Instant since) {
        Set<String> names = templates.stream().map(Enum::name).collect(Collectors.toSet());
        return repository.findByChannelAndTemplateInAndCreatedAtAfterOrderByCreatedAtDesc(
                NotificationChannel.EMAIL, names, since, MAX_ROWS).stream().map(SentMailQueryImpl::toSentMail).toList();
    }

    @Override
    public Map<Long, String> bodies(Collection<Long> ids) {
        return repository.findAllById(ids).stream()
                .collect(Collectors.toMap(n -> n.getId(), n -> HtmlText.of(messageOf(n.getBody()))));
    }

    private static SentMail toSentMail(SentMailRow row) {
        return new SentMail(row.getId(), NotificationTemplate.valueOf(row.getTemplate()), row.getRecipientName(),
                row.getRecipient(), row.getSubject(), row.getSentAt() == null ? row.getCreatedAt() : row.getSentAt(),
                toStatus(row.getStatus()), row.getRequestedBy());
    }

    private static SentMailStatus toStatus(NotificationStatus status) {
        return switch (status) {
            case PENDING -> SentMailStatus.PENDING;
            case SENT -> SentMailStatus.SENT;
            case FAILED, DISCARDED -> SentMailStatus.FAILED;
        };
    }

    private static String messageOf(String html) {
        int cell = html.indexOf(MESSAGE_CELL);
        if (cell < 0) {
            return html;
        }
        return html.substring(html.indexOf('>', cell) + 1, html.indexOf("</td>", cell));
    }
}
