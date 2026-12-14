package com.spendwise.ml;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable-задача фонової класифікації (CF-05: Producer–Consumer, Competing Consumers, Retry with Backoff).
 * Стани: QUEUED → RUNNING → DONE | RETRY_WAIT → … → FAILED; SUPERSEDED — витрату змінено під час обробки.
 */
@Entity
@Table(name = "classification_jobs")
public class ClassificationJob {

    public static final String QUEUED = "QUEUED";
    public static final String RUNNING = "RUNNING";
    public static final String RETRY_WAIT = "RETRY_WAIT";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";
    public static final String SUPERSEDED = "SUPERSEDED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "expense_id", nullable = false)
    private UUID expenseId;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    @Column(name = "model_version", nullable = false, length = 40)
    private String modelVersion;

    @Column(nullable = false, length = 20)
    private String status = QUEUED;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "available_at", nullable = false)
    private Instant availableAt = Instant.now();

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "lease_token")
    private UUID leaseToken;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "result_category_id")
    private UUID resultCategoryId;

    @Column(name = "result_confidence")
    private Double resultConfidence;

    @Column(nullable = false)
    private boolean applied;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected ClassificationJob() {}

    public ClassificationJob(UUID expenseId, UUID ownerId, long sourceVersion, String modelVersion) {
        this.expenseId = expenseId;
        this.ownerId = ownerId;
        this.sourceVersion = sourceVersion;
        this.modelVersion = modelVersion;
    }

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getExpenseId() { return expenseId; }
    public UUID getOwnerId() { return ownerId; }
    public long getSourceVersion() { return sourceVersion; }
    public String getModelVersion() { return modelVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public Instant getAvailableAt() { return availableAt; }
    public void setAvailableAt(Instant availableAt) { this.availableAt = availableAt; }
    public Instant getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(Instant leaseUntil) { this.leaseUntil = leaseUntil; }
    public UUID getLeaseToken() { return leaseToken; }
    public void setLeaseToken(UUID leaseToken) { this.leaseToken = leaseToken; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public UUID getResultCategoryId() { return resultCategoryId; }
    public void setResultCategoryId(UUID resultCategoryId) { this.resultCategoryId = resultCategoryId; }
    public Double getResultConfidence() { return resultConfidence; }
    public void setResultConfidence(Double resultConfidence) { this.resultConfidence = resultConfidence; }
    public boolean isApplied() { return applied; }
    public void setApplied(boolean applied) { this.applied = applied; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
