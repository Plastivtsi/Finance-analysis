package com.spendwise.ml;

import com.spendwise.category.Category;
import com.spendwise.common.ApiException;
import com.spendwise.config.AppProperties;
import com.spendwise.expense.Expense;
import com.spendwise.ml.MlEntities.MlPrediction;
import com.spendwise.ml.MlEntities.MlPredictionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * CF-05: API як producer створює durable-задачу в БД; воркери (competing consumers) забирають задачі
 * через SELECT … FOR UPDATE SKIP LOCKED з lease-токеном. ML викликається поза транзакцією;
 * результат фіксується лише за актуального lease і незміненої версії витрати.
 */
@Service
public class ClassificationJobService {

    private static final Logger log = LoggerFactory.getLogger(ClassificationJobService.class);

    public record JobDto(UUID jobId, UUID expenseId, String status, int attempts, String modelVersion,
                         UUID resultCategoryId, String resultCategoryName, Double resultConfidence, boolean applied,
                         String lastError, Instant createdAt, Instant updatedAt) {}

    public record ClaimedJob(UUID id, UUID expenseId, long sourceVersion, UUID leaseToken, int attempts) {}

    private final ClassificationJobRepository jobs;
    private final MlPredictionRepository predictions;
    private final EntityManager em;
    private final AppProperties props;
    private final TransactionTemplate requiresNew;
    private final String claimSql;

    public ClassificationJobService(ClassificationJobRepository jobs, MlPredictionRepository predictions,
                                    EntityManager em, AppProperties props, PlatformTransactionManager txManager,
                                    DataSource dataSource) {
        this.jobs = jobs;
        this.predictions = predictions;
        this.em = em;
        this.props = props;
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.claimSql = buildClaimSql(dataSource);
    }

    private static String buildClaimSql(DataSource dataSource) {
        String product = "";
        try (Connection c = dataSource.getConnection()) {
            product = c.getMetaData().getDatabaseProductName();
        } catch (Exception ignored) {
            // за замовчуванням — PostgreSQL-синтаксис
        }
        String base = "SELECT id FROM classification_jobs "
                + "WHERE (status IN ('QUEUED','RETRY_WAIT') AND available_at <= ?) "
                + "OR (status = 'RUNNING' AND lease_until < ?) "
                + "ORDER BY available_at LIMIT 1 ";
        // PostgreSQL та H2 ≥ 2.2 підтримують SKIP LOCKED: воркери не чекають один на одного (CF-05).
        return base + (product.toLowerCase(Locale.ROOT).contains("h2") && !supportsSkipLocked(dataSource)
                ? "FOR UPDATE" : "FOR UPDATE SKIP LOCKED");
    }

    private static boolean supportsSkipLocked(DataSource dataSource) {
        try (Connection c = dataSource.getConnection()) {
            var md = c.getMetaData();
            return md.getDatabaseMajorVersion() > 2 || (md.getDatabaseMajorVersion() == 2 && md.getDatabaseMinorVersion() >= 2);
        } catch (Exception e) {
            return false;
        }
    }

    /** Створити задачу (дедуплікація за (expense, sourceVersion, modelVersion)). */
    @Transactional(propagation = Propagation.MANDATORY)
    public ClassificationJob enqueue(Expense expense, UUID ownerId, String modelVersion) {
        long sourceVersion = expense.getVersion() == null ? 0 : expense.getVersion();
        return jobs.findByExpenseIdAndSourceVersionAndModelVersion(expense.getId(), sourceVersion, modelVersion)
                .orElseGet(() -> jobs.save(new ClassificationJob(expense.getId(), ownerId, sourceVersion, modelVersion)));
    }

    @Transactional(readOnly = true)
    public JobDto get(UUID jobId, UUID ownerId) {
        ClassificationJob j = jobs.findOwned(jobId, ownerId)
                .orElseThrow(() -> ApiException.notFound("Задачу класифікації не знайдено."));
        return toDto(j);
    }

    public JobDto toDto(ClassificationJob j) {
        String catName = null;
        if (j.getResultCategoryId() != null) {
            Category c = em.find(Category.class, j.getResultCategoryId());
            catName = c == null ? null : c.getName();
        }
        return new JobDto(j.getId(), j.getExpenseId(), j.getStatus(), j.getAttempts(), j.getModelVersion(),
                j.getResultCategoryId(), catName, j.getResultConfidence(), j.isApplied(), j.getLastError(),
                j.getCreatedAt(), j.getUpdatedAt());
    }

    /** Коротка транзакція: забрати одну готову задачу, встановити RUNNING, lease і збільшити attempts. */
    public Optional<ClaimedJob> claim() {
        try {
            return requiresNew.execute(status -> {
                Instant now = Instant.now();
                @SuppressWarnings("unchecked")
                List<Object> ids = em.createNativeQuery(claimSql)
                        .setParameter(1, java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                        .setParameter(2, java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                        .getResultList();
                if (ids.isEmpty()) return Optional.<ClaimedJob>empty();
                UUID id = toUuid(ids.get(0));
                ClassificationJob job = em.find(ClassificationJob.class, id);
                if (job == null) return Optional.<ClaimedJob>empty();
                UUID token = UUID.randomUUID();
                job.setStatus(ClassificationJob.RUNNING);
                job.setLeaseToken(token);
                job.setLeaseUntil(now.plusSeconds(props.ml().leaseSeconds()));
                job.setAttempts(job.getAttempts() + 1);
                return Optional.of(new ClaimedJob(job.getId(), job.getExpenseId(), job.getSourceVersion(), token,
                        job.getAttempts()));
            });
        } catch (RuntimeException e) {
            // Конфлікт блокувань між воркерами — нормальна ситуація; задачу забере наступна ітерація.
            log.debug("Claim failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    static UUID toUuid(Object raw) {
        if (raw instanceof UUID u) return u;
        if (raw instanceof byte[] b && b.length == 16) {
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b);
            return new UUID(bb.getLong(), bb.getLong());
        }
        return UUID.fromString(raw.toString());
    }

    /** Фіксація результату: lock job → перевірка lease → lock expense → перевірка sourceVersion. */
    public void complete(ClaimedJob claimed, Optional<ExpenseClassifier.Prediction> prediction, Category category,
                         String modelVersion) {
        requiresNew.executeWithoutResult(status -> {
            ClassificationJob job = em.find(ClassificationJob.class, claimed.id(), LockModeType.PESSIMISTIC_WRITE);
            if (job == null || !ClassificationJob.RUNNING.equals(job.getStatus())
                    || !claimed.leaseToken().equals(job.getLeaseToken())) {
                log.info("Discarding stale result for job {} (lease lost)", claimed.id());
                return;
            }
            Expense expense = em.find(Expense.class, claimed.expenseId(), LockModeType.PESSIMISTIC_WRITE);
            if (expense == null) {
                job.setStatus(ClassificationJob.SUPERSEDED);
                return;
            }
            if (expense.getVersion() == null || expense.getVersion() != claimed.sourceVersion()) {
                job.setStatus(ClassificationJob.SUPERSEDED);
                job.setLeaseToken(null);
                return;
            }
            if (prediction.isEmpty() || category == null) {
                job.setStatus(ClassificationJob.DONE);
                job.setLastError("Опис не містить значущих слів для класифікації.");
                job.setLeaseToken(null);
                return;
            }
            ExpenseClassifier.Prediction p = prediction.get();
            MlPrediction mp = predictions.findByExpenseId(expense.getId()).orElseGet(() -> new MlPrediction(expense.getId()));
            boolean apply = expense.getCategoryId() == null && p.confidence() >= props.ml().autoApplyThreshold();
            Boolean accepted = expense.getCategoryId() == null ? (apply ? Boolean.TRUE : null)
                    : expense.getCategoryId().equals(category.getId());
            mp.update(category.getId(), p.confidence(), modelVersion, claimed.sourceVersion(), accepted);
            predictions.save(mp);
            if (apply) {
                // Пізній прогноз не перезаписує ручну категорію: застосовуємо лише до витрат без категорії.
                expense.setCategoryId(category.getId());
                job.setApplied(true);
            }
            job.setResultCategoryId(category.getId());
            job.setResultConfidence(p.confidence());
            job.setStatus(ClassificationJob.DONE);
            job.setLeaseToken(null);
            job.setLastError(null);
        });
    }

    /** Помилка ML: retry з експоненційним backoff і jitter; після maxAttempts — FAILED. */
    public void fail(ClaimedJob claimed, String error) {
        try {
            requiresNew.executeWithoutResult(status -> {
                ClassificationJob job = em.find(ClassificationJob.class, claimed.id(), LockModeType.PESSIMISTIC_WRITE);
                if (job == null || !claimed.leaseToken().equals(job.getLeaseToken())) return;
                job.setLastError(error.length() > 480 ? error.substring(0, 480) : error);
                job.setLeaseToken(null);
                if (job.getAttempts() >= props.ml().maxAttempts()) {
                    job.setStatus(ClassificationJob.FAILED);
                } else {
                    long backoffMs = 1000L * (1L << (job.getAttempts() - 1));
                    long jitter = ThreadLocalRandom.current().nextLong(0, 500);
                    job.setStatus(ClassificationJob.RETRY_WAIT);
                    job.setAvailableAt(Instant.now().plus(Duration.ofMillis(backoffMs + jitter)));
                }
            });
        } catch (DataIntegrityViolationException e) {
            log.warn("Cannot record job failure: {}", e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Long> stats() {
        Map<String, Long> out = new TreeMap<>();
        for (Object[] row : jobs.countByStatus()) {
            out.put((String) row[0], (Long) row[1]);
        }
        return out;
    }
}
