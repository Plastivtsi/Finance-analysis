package com.spendwise.ml;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.common.ApiException;
import com.spendwise.expense.Expense;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Пропозиція категорії (FR-06): спершу — власна історія користувача (той самий опис уже категоризовано),
 * інакше — ML-модель. Користувач завжди може виправити пропозицію.
 */
@Service
public class SuggestionService {

    public record AlternativeDto(UUID categoryId, String name, String color, String icon, double probability) {}

    public record Suggestion(UUID categoryId, String categoryName, String color, String icon, double confidence,
                             String source, String modelVersion, List<AlternativeDto> alternatives) {}

    private final ExpenseClassifier classifier;
    private final CategoryRepository categories;
    private final EntityManager em;
    private final Map<String, Category> bySystemKey = new ConcurrentHashMap<>();

    public SuggestionService(ExpenseClassifier classifier, CategoryRepository categories, EntityManager em) {
        this.classifier = classifier;
        this.categories = categories;
        this.em = em;
    }

    public Category systemCategory(String key) {
        if (bySystemKey.isEmpty()) {
            categories.findBySystemKeyIsNotNull().forEach(c -> bySystemKey.put(c.getSystemKey(), c));
        }
        return bySystemKey.get(key);
    }

    /** Лише ML-прогноз (без історії). Порожній результат — якщо опис не містить значущих слів. */
    public Optional<ExpenseClassifier.Prediction> mlPredict(String description) {
        if (!classifier.isReady()) {
            throw ApiException.unavailable("ML-класифікатор тимчасово недоступний. Оберіть категорію вручну.", 30);
        }
        return classifier.predict(description);
    }

    @Transactional(readOnly = true)
    public Optional<Suggestion> suggest(UUID userId, String description) {
        if (description == null || description.isBlank()) return Optional.empty();
        Optional<Suggestion> fromHistory = fromHistory(userId, description);
        if (fromHistory.isPresent()) return fromHistory;
        return mlPredict(description).map(this::toSuggestion);
    }

    public Suggestion toSuggestion(ExpenseClassifier.Prediction p) {
        Category c = systemCategory(p.systemKey());
        List<AlternativeDto> alts = new ArrayList<>();
        for (ExpenseClassifier.Alternative a : p.alternatives()) {
            Category ac = systemCategory(a.systemKey());
            if (ac != null) {
                alts.add(new AlternativeDto(ac.getId(), ac.getName(), ac.getColor(), ac.getIcon(), a.probability()));
            }
        }
        return new Suggestion(c.getId(), c.getName(), c.getColor(), c.getIcon(), p.confidence(), "ML",
                p.modelVersion(), alts);
    }

    private Optional<Suggestion> fromHistory(UUID userId, String description) {
        List<Expense> found = em.createQuery(
                        "select e from Expense e where e.ownerId = :u and e.categoryId is not null "
                                + "and lower(e.description) = :d order by e.updatedAt desc", Expense.class)
                .setParameter("u", userId)
                .setParameter("d", description.trim().toLowerCase(Locale.ROOT))
                .setMaxResults(1)
                .getResultList();
        if (found.isEmpty()) return Optional.empty();
        Category c = em.find(Category.class, found.get(0).getCategoryId());
        if (c == null || !(c.isSystem() || userId.equals(c.getOwnerId()))) return Optional.empty();
        return Optional.of(new Suggestion(c.getId(), c.getName(), c.getColor(), c.getIcon(), 0.97, "HISTORY",
                classifier.modelVersion(), List.of()));
    }
}
