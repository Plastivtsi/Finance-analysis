package com.spendwise.mail;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** Журнал надісланих листів. У демо-режимі слугує «поштовою скринькою» розробника. */
@Entity
@Table(name = "outbox_emails")
public class OutboxEmail {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "to_address", nullable = false, length = 254)
    private String toAddress;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, length = 20000)
    private String body;

    @Column(name = "action_url", length = 1000)
    private String actionUrl;

    @Column(name = "action_label", length = 100)
    private String actionLabel;

    @Column(nullable = false)
    private boolean delivered;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected OutboxEmail() {}

    public OutboxEmail(String toAddress, String subject, String body, String actionUrl, String actionLabel) {
        this.toAddress = toAddress;
        this.subject = subject;
        this.body = body;
        this.actionUrl = actionUrl;
        this.actionLabel = actionLabel;
    }

    public UUID getId() { return id; }
    public String getToAddress() { return toAddress; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public String getActionUrl() { return actionUrl; }
    public String getActionLabel() { return actionLabel; }
    public boolean isDelivered() { return delivered; }
    public void setDelivered(boolean delivered) { this.delivered = delivered; }
    public Instant getCreatedAt() { return createdAt; }
}
