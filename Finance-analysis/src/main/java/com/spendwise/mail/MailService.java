package com.spendwise.mail;

import com.spendwise.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Надсилання листів. Кожен лист зберігається у таблиці outbox_emails (демо-скринька).
 * Якщо налаштовано SMTP (SMTP_HOST), лист також надсилається реально.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    public interface OutboxEmailRepository extends JpaRepository<OutboxEmail, UUID> {
        @Query("select e from OutboxEmail e order by e.createdAt desc")
        List<OutboxEmail> findLatest(org.springframework.data.domain.Pageable page);

        @Query("select e from OutboxEmail e where lower(e.toAddress) = lower(?1) order by e.createdAt desc")
        List<OutboxEmail> findLatestFor(String email, org.springframework.data.domain.Pageable page);
    }

    private final OutboxEmailRepository repository;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final AppProperties props;
    private final String smtpHost;

    public MailService(OutboxEmailRepository repository, ObjectProvider<JavaMailSender> mailSender,
                       AppProperties props, @Value("${spring.mail.host:}") String smtpHost) {
        this.repository = repository;
        this.mailSender = mailSender;
        this.props = props;
        this.smtpHost = smtpHost;
    }

    public String link(String path) {
        return props.publicUrl() + path;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void send(String to, String subject, String body, String actionUrl, String actionLabel) {
        OutboxEmail email = new OutboxEmail(to, subject, body, actionUrl, actionLabel);
        if (smtpHost != null && !smtpHost.isBlank()) {
            JavaMailSender sender = mailSender.getIfAvailable();
            if (sender != null) {
                try {
                    SimpleMailMessage msg = new SimpleMailMessage();
                    msg.setFrom(props.mailFrom());
                    msg.setTo(to);
                    msg.setSubject(subject);
                    msg.setText(body + (actionUrl != null ? "\n\n" + actionLabel + ": " + actionUrl : ""));
                    sender.send(msg);
                    email.setDelivered(true);
                } catch (Exception e) {
                    log.warn("SMTP delivery to {} failed: {}", to, e.getMessage());
                }
            }
        }
        repository.save(email);
        log.info("Email '{}' queued for {}{}", subject, to, actionUrl != null ? " → " + actionUrl : "");
    }
}
