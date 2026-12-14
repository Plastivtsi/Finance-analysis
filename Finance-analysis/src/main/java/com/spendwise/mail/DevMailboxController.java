package com.spendwise.mail;

import com.spendwise.common.ApiException;
import com.spendwise.config.AppProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Демо-скринька: перегляд листів (підтвердження email, відновлення пароля, запрошення)
 * без реального SMTP. Вмикається параметром DEV_MAILBOX=true — лише для локального використання.
 */
@RestController
@RequestMapping("/api/dev/mailbox")
@Tag(name = "Dev Mailbox", description = "Демо-скринька листів (лише для локального запуску)")
public class DevMailboxController {

    public record EmailDto(UUID id, String to, String subject, String body, String actionUrl, String actionLabel,
                           boolean delivered, Instant createdAt) {}

    private final MailService.OutboxEmailRepository repository;
    private final AppProperties props;

    public DevMailboxController(MailService.OutboxEmailRepository repository, AppProperties props) {
        this.repository = repository;
        this.props = props;
    }

    @GetMapping
    @Operation(summary = "Останні листи (опційно — для конкретної адреси)")
    public List<EmailDto> list(@RequestParam(required = false) String email) {
        ensureEnabled();
        PageRequest page = PageRequest.of(0, 50);
        List<OutboxEmail> emails = email == null || email.isBlank()
                ? repository.findLatest(page) : repository.findLatestFor(email.trim(), page);
        return emails.stream().map(e -> new EmailDto(e.getId(), e.getToAddress(), e.getSubject(), e.getBody(),
                e.getActionUrl(), e.getActionLabel(), e.isDelivered(), e.getCreatedAt())).toList();
    }

    @DeleteMapping
    @Operation(summary = "Очистити демо-скриньку")
    public ResponseEntity<Void> clear() {
        ensureEnabled();
        repository.deleteAll();
        return ResponseEntity.noContent().build();
    }

    private void ensureEnabled() {
        if (!props.devMailboxEnabled()) {
            throw ApiException.notFound("Демо-скринька вимкнена.");
        }
    }
}
