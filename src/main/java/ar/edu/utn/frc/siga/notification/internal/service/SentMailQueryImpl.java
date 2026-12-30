package ar.edu.utn.frc.siga.notification.internal.service;

import ar.edu.utn.frc.siga.common.util.HtmlText;
import ar.edu.utn.frc.siga.notification.api.NotificationAttachment;
import ar.edu.utn.frc.siga.notification.api.NotificationChannel;
import ar.edu.utn.frc.siga.notification.api.NotificationTemplate;
import ar.edu.utn.frc.siga.notification.api.SentMail;
import ar.edu.utn.frc.siga.notification.api.SentMailContent;
import ar.edu.utn.frc.siga.notification.api.SentMailContent.SentAttachment;
import ar.edu.utn.frc.siga.notification.api.SentMailQuery;
import ar.edu.utn.frc.siga.notification.api.SentMailStatus;
import ar.edu.utn.frc.siga.notification.internal.model.NotificationStatus;
import ar.edu.utn.frc.siga.notification.internal.model.Notification;
import ar.edu.utn.frc.siga.notification.internal.repository.NotificationFileRepository;
import ar.edu.utn.frc.siga.notification.internal.repository.NotificationFileRow;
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
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class SentMailQueryImpl implements SentMailQuery {

    private static final Limit MAX_ROWS = Limit.of(1000);
    private static final String MESSAGE_CELL = "id=\"mensaje\"";
    private static final String QUOTED_CELL = "id=\"citado\"";
    private static final Pattern FORMAT = Pattern.compile("<(strong|b|em|i|ul|ol|a)\\b");

    private final NotificationRepository repository;
    private final NotificationFileRepository fileRepository;

    @Override
    public List<SentMail> findSince(Set<NotificationTemplate> templates, Instant since) {
        Set<String> names = templates.stream().map(Enum::name).collect(Collectors.toSet());
        List<SentMailRow> rows = repository.findByChannelAndTemplateInAndCreatedAtAfterOrderByCreatedAtDesc(
                NotificationChannel.EMAIL, names, since, MAX_ROWS);
        Set<Long> withFiles = fileRepository.findNotificationsWithFiles(rows.stream().map(SentMailRow::getId).toList());
        return rows.stream().map(row -> toSentMail(row, withFiles.contains(row.getId()))).toList();
    }

    @Override
    public Map<Long, SentMailContent> contents(Collection<Long> ids) {
        Map<Long, List<SentAttachment>> files = fileRepository.findByNotificationIdInOrderById(ids).stream()
                .collect(Collectors.groupingBy(NotificationFileRow::getNotificationId, Collectors.mapping(
                        file -> new SentAttachment(file.getName(), file.getSize()), Collectors.toList())));
        return repository.findAllById(ids).stream().collect(Collectors.toMap(Notification::getId,
                notification -> toContent(notification, files.getOrDefault(notification.getId(), List.of()))));
    }

    @Override
    public Optional<NotificationAttachment> attachment(Long id, int index) {
        return fileRepository.findByNotificationIdOrderById(id).stream().skip(index).findFirst()
                .map(file -> new NotificationAttachment(file.getName(), file.getContentType(), file.getContent()));
    }

    private static SentMailContent toContent(Notification notification, List<SentAttachment> files) {
        String message = cell(notification.getBody(), MESSAGE_CELL).orElse(notification.getBody());
        boolean written = NotificationTemplate.MAILBOX_MESSAGE.name().equals(notification.getTemplate());
        String cc = notification.getCc();
        return new SentMailContent(HtmlText.of(message), written && FORMAT.matcher(message).find() ? message : null,
                cell(notification.getBody(), QUOTED_CELL).map(HtmlText::of).orElse(null),
                cc == null || cc.isBlank() ? List.of() : List.of(cc.split(",")), files);
    }

    private static SentMail toSentMail(SentMailRow row, boolean attachments) {
        return new SentMail(row.getId(), NotificationTemplate.valueOf(row.getTemplate()), row.getRecipientName(),
                row.getRecipient(), row.getSubject(), row.getSentAt() == null ? row.getCreatedAt() : row.getSentAt(),
                toStatus(row.getStatus()), row.getRequestedBy(), attachments);
    }

    private static SentMailStatus toStatus(NotificationStatus status) {
        return switch (status) {
            case PENDING -> SentMailStatus.PENDING;
            case SENT -> SentMailStatus.SENT;
            case FAILED, DISCARDED -> SentMailStatus.FAILED;
        };
    }

    private static Optional<String> cell(String html, String id) {
        int cell = html.indexOf(id);
        return cell < 0 ? Optional.empty()
                : Optional.of(html.substring(html.indexOf('>', cell) + 1, html.indexOf("</td>", cell)));
    }
}
