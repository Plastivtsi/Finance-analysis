package com.spendwise.ml;

import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Сутності ML-модуля: прогноз для витрати та виправлення користувачів (за згодою). */
public final class MlEntities {

    private MlEntities() {}

    @Entity(name = "MlPrediction")
    @Table(name = "ml_predictions")
    public static class MlPrediction {
        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;

        @Column(name = "expense_id", nullable = false)
        private UUID expenseId;

        @Column(name = "suggested_category_id")
        private UUID suggestedCategoryId;

        @Column(nullable = false)
        private double confidence;

        @Column(name = "model_version", nullable = false, length = 40)
        private String modelVersion;

        @Column(name = "source_version", nullable = false)
        private long sourceVersion;

        @Column
        private Boolean accepted;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();

        protected MlPrediction() {}

        public MlPrediction(UUID expenseId) {
            this.expenseId = expenseId;
        }

        public void update(UUID suggestedCategoryId, double confidence, String modelVersion, long sourceVersion,
                           Boolean accepted) {
            this.suggestedCategoryId = suggestedCategoryId;
            this.confidence = confidence;
            this.modelVersion = modelVersion;
            this.sourceVersion = sourceVersion;
            this.accepted = accepted;
            this.createdAt = Instant.now();
        }

        public UUID getId() { return id; }
        public UUID getExpenseId() { return expenseId; }
        public UUID getSuggestedCategoryId() { return suggestedCategoryId; }
        public double getConfidence() { return confidence; }
        public String getModelVersion() { return modelVersion; }
        public long getSourceVersion() { return sourceVersion; }
        public Boolean getAccepted() { return accepted; }
        public void setAccepted(Boolean accepted) { this.accepted = accepted; }
        public Instant getCreatedAt() { return createdAt; }
    }

    @Entity(name = "MlFeedback")
    @Table(name = "ml_feedback")
    public static class MlFeedback {
        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;

        @Column(name = "user_id", nullable = false)
        private UUID userId;

        @Column(nullable = false, length = 500)
        private String description;

        @Column(name = "category_id", nullable = false)
        private UUID categoryId;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();

        protected MlFeedback() {}

        public MlFeedback(UUID userId, String description, UUID categoryId) {
            this.userId = userId;
            this.description = description;
            this.categoryId = categoryId;
        }

        public UUID getUserId() { return userId; }
        public String getDescription() { return description; }
        public UUID getCategoryId() { return categoryId; }
    }

    public interface MlPredictionRepository extends JpaRepository<MlPrediction, UUID> {
        Optional<MlPrediction> findByExpenseId(UUID expenseId);

        List<MlPrediction> findByExpenseIdIn(List<UUID> expenseIds);

        @Query("select count(p) from MlPrediction p where p.accepted = true")
        long countAccepted();

        @Query("select count(p) from MlPrediction p where p.accepted = false")
        long countCorrected();
    }

    public interface MlFeedbackRepository extends JpaRepository<MlFeedback, UUID> {
        /** Виправлення лише від користувачів, які дали згоду на використання даних для донавчання. */
        @Query("select f from MlFeedback f where f.userId in (select u.id from User u where u.mlConsent = true)")
        List<MlFeedback> findConsented();

        void deleteByUserId(@Param("userId") UUID userId);
    }
}
