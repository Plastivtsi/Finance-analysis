package com.spendwise.ml;

import com.spendwise.category.Category;
import com.spendwise.config.AppProperties;
import com.spendwise.expense.Expense;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Пул фонових воркерів класифікації (competing consumers). Кожен воркер опитує таблицю classification_jobs.
 */
@Component
public class ClassificationWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ClassificationWorker.class);

    private final ClassificationJobService jobService;
    private final ExpenseClassifier classifier;
    private final SuggestionService suggestions;
    private final EntityManagerFactory emf;
    private final AppProperties props;
    private ScheduledExecutorService executor;
    private volatile boolean running;

    public ClassificationWorker(ClassificationJobService jobService, ExpenseClassifier classifier,
                                SuggestionService suggestions, EntityManagerFactory emf, AppProperties props) {
        this.jobService = jobService;
        this.classifier = classifier;
        this.suggestions = suggestions;
        this.emf = emf;
        this.props = props;
    }

    @Override
    public void start() {
        int workers = Math.max(1, props.ml().workers());
        AtomicInteger n = new AtomicInteger(1);
        executor = Executors.newScheduledThreadPool(workers, r -> {
            Thread t = new Thread(r, "ml-worker-" + n.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
        for (int i = 0; i < workers; i++) {
            executor.scheduleWithFixedDelay(this::drain, 1000 + i * 100L, props.ml().pollIntervalMs(),
                    TimeUnit.MILLISECONDS);
        }
        running = true;
        log.info("Started {} ML classification workers", workers);
    }

    private void drain() {
        try {
            for (int i = 0; i < 20 && running; i++) {
                Optional<ClassificationJobService.ClaimedJob> claimed = jobService.claim();
                if (claimed.isEmpty()) return;
                process(claimed.get());
            }
        } catch (Throwable t) {
            log.warn("ML worker iteration failed: {}", t.getMessage());
        }
    }

    private void process(ClassificationJobService.ClaimedJob job) {
        try {
            String description = loadDescription(job);
            if (description == null) {
                jobService.complete(job, Optional.empty(), null, classifier.modelVersion());
                return;
            }
            if (props.ml().failureRate() > 0 && ThreadLocalRandom.current().nextDouble() < props.ml().failureRate()) {
                throw new IllegalStateException("ML timeout (симуляція збою)");
            }
            // Виклик ML виконується без відкритої транзакції.
            Optional<ExpenseClassifier.Prediction> prediction = classifier.predict(description);
            Category category = prediction.map(p -> suggestions.systemCategory(p.systemKey())).orElse(null);
            jobService.complete(job, prediction, category, classifier.modelVersion());
        } catch (Exception e) {
            jobService.fail(job, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private String loadDescription(ClassificationJobService.ClaimedJob job) {
        EntityManager em = emf.createEntityManager();
        try {
            Expense e = em.find(Expense.class, job.expenseId());
            return e == null ? null : e.getDescription();
        } finally {
            em.close();
        }
    }

    @Override
    public void stop() {
        running = false;
        if (executor != null) {
            executor.shutdown();
            try {
                executor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
