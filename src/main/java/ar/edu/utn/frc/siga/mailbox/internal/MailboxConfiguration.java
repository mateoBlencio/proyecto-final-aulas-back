package ar.edu.utn.frc.siga.mailbox.internal;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MailboxProperties.class)
class MailboxConfiguration {
}
