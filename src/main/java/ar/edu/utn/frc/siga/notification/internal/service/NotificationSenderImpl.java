package ar.edu.utn.frc.siga.notification.internal.service;

import ar.edu.utn.frc.siga.notification.api.NotificationChannel;
import ar.edu.utn.frc.siga.notification.api.NotificationRecipient;
import ar.edu.utn.frc.siga.notification.api.NotificationRequest;
import ar.edu.utn.frc.siga.notification.api.NotificationResult;
import ar.edu.utn.frc.siga.notification.api.NotificationSender;
import ar.edu.utn.frc.siga.notification.internal.channel.ChannelRegistry;
import ar.edu.utn.frc.siga.notification.internal.config.NotificationProperties;
import ar.edu.utn.frc.siga.notification.internal.model.Notification;
import ar.edu.utn.frc.siga.notification.internal.render.NotificationRenderer;
import ar.edu.utn.frc.siga.notification.internal.render.RenderedNotification;
import ar.edu.utn.frc.siga.notification.internal.model.NotificationFile;
import ar.edu.utn.frc.siga.notification.internal.repository.NotificationFileRepository;
import ar.edu.utn.frc.siga.notification.internal.repository.NotificationRepository;
import ar.edu.utn.frc.siga.settings.api.SettingsReader;
import ar.edu.utn.frc.siga.settings.model.SettingKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
class NotificationSenderImpl implements NotificationSender {

    private static final Map<NotificationChannel, SettingKey> CHANNEL_TOGGLES =
            Map.of(NotificationChannel.EMAIL, SettingKey.NOTIFICATIONS_CHANNEL_EMAIL_ENABLED);

    private static final int MAX_SUBJECT_LENGTH = 255;

    private final SettingsReader settingsReader;
    private final ChannelRegistry channelRegistry;
    private final NotificationRenderer renderer;
    private final NotificationRepository repository;
    private final NotificationFileRepository fileRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final NotificationProperties properties;

    @Override
    @Transactional
    public NotificationResult send(NotificationRequest request) {
        int totalPairs = request.recipients().size() * NotificationChannel.values().length;
        if (!settingsReader.getBoolean(SettingKey.NOTIFICATIONS_ENABLED)) {
            return new NotificationResult(0, totalPairs);
        }

        RenderedNotification rendered = renderer.render(request.template(), request.model());
        String replyTo = resolveReplyTo(request);
        List<Long> queuedIds = new ArrayList<>();
        int skipped = 0;

        for (NotificationChannel channel : NotificationChannel.values()) {
            if (!settingsReader.getBoolean(CHANNEL_TOGGLES.get(channel))) {
                skipped += request.recipients().size();
                continue;
            }
            boolean channelImplemented = channelRegistry.find(channel).isPresent();
            for (NotificationRecipient recipient : request.recipients()) {
                if (!channelImplemented) {
                    Notification discarded = newNotification(request, channel, recipient, rendered, replyTo);
                    discarded.markDiscarded("canal sin implementación disponible");
                    repository.save(discarded);
                    log.warn("Canal {} habilitado sin ChannelSender registrado, notificación descartada", channel);
                    skipped++;
                    continue;
                }
                if (repository.existsByIdempotencyKeyAndChannelAndRecipient(
                        request.idempotencyKey(), channel, recipient.email())) {
                    skipped++;
                    continue;
                }
                Notification notification = repository.save(newNotification(request, channel, recipient, rendered, replyTo));
                fileRepository.saveAll(request.attachments().stream().map(file -> new NotificationFile(
                        notification.getId(), file.name(), file.contentType(), file.content())).toList());
                queuedIds.add(notification.getId());
            }
        }

        if (!queuedIds.isEmpty()) {
            eventPublisher.publishEvent(new NotificationsQueuedEvent(queuedIds));
        }
        return new NotificationResult(queuedIds.size(), skipped);
    }

    /** Las direcciones del pedido más la casilla configurada ({@code MAIL_REPLY_TO}), sin repetir: la casilla
     *  siempre recibe la respuesta, también cuando el llamador manda las suyas (auxiliares de un edificio). */
    private String resolveReplyTo(NotificationRequest request) {
        Map<String, String> addresses = new LinkedHashMap<>();
        addAll(addresses, request.replyTo());
        addAddress(addresses, properties.getEmail().getReplyTo());
        return addresses.isEmpty() ? null : String.join(",", addresses.values());
    }

    private static String resolveCc(NotificationRequest request) {
        Map<String, String> addresses = new LinkedHashMap<>();
        addAll(addresses, request.cc());
        return addresses.isEmpty() ? null : String.join(",", addresses.values());
    }

    /** La copia oculta sin las direcciones que ya van en copia: nadie recibe el mail dos veces. */
    private static String resolveBcc(NotificationRequest request) {
        Map<String, String> addresses = new LinkedHashMap<>();
        addAll(addresses, request.bcc());
        Map<String, String> cc = new LinkedHashMap<>();
        addAll(cc, request.cc());
        addresses.keySet().removeAll(cc.keySet());
        return addresses.isEmpty() ? null : String.join(",", addresses.values());
    }

    private static void addAll(Map<String, String> addresses, List<String> requested) {
        if (requested != null) {
            requested.forEach(address -> addAddress(addresses, address));
        }
    }

    private static void addAddress(Map<String, String> addresses, String address) {
        if (address != null && !address.isBlank()) {
            addresses.putIfAbsent(address.strip().toLowerCase(Locale.ROOT), address.strip());
        }
    }

    /** La columna {@code asunto} es varchar(255): un asunto más largo haría fallar el insert y tiraría todo el envío. */
    private static String truncateSubject(String subject) {
        return subject != null && subject.length() > MAX_SUBJECT_LENGTH
                ? subject.substring(0, MAX_SUBJECT_LENGTH)
                : subject;
    }

    private static Notification newNotification(
            NotificationRequest request,
            NotificationChannel channel,
            NotificationRecipient recipient,
            RenderedNotification rendered,
            String replyTo) {
        return Notification.builder()
                .template(request.template().name())
                .channel(channel)
                .recipient(recipient.email())
                .recipientName(recipient.displayName())
                .subject(truncateSubject(rendered.subject()))
                .body(rendered.body())
                .replyTo(replyTo)
                .cc(resolveCc(request))
                .bcc(resolveBcc(request))
                .inReplyTo(request.inReplyTo())
                .requestedBy(request.requestedBy())
                .idempotencyKey(request.idempotencyKey())
                .nextAttemptAt(Instant.now())
                .build();
    }
}
