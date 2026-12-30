package ar.edu.utn.frc.siga.mailbox.internal;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "siga.mailbox")
public class MailboxProperties {

    private String address;
    private Duration lookback = Duration.ofDays(180);
    private int maxMessages = 300;
    private Duration refreshInterval = Duration.ofSeconds(30);
    private Imap imap = new Imap();

    @Getter
    @Setter
    public static class Imap {
        private String host = "";
        private int port = 993;
        private boolean ssl = true;
        private String username;
        private String password;
        private String sentFolder = "";
        private String spamFolder = "";
        private String archiveFolder = "";
        private String trashFolder = "";
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration readTimeout = Duration.ofSeconds(10);
    }
}
