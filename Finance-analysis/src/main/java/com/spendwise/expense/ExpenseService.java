package com.spendwise.expense;

import com.spendwise.budget.BudgetService;
import com.spendwise.category.Category;
import com.spendwise.category.CategoryService;
import com.spendwise.category.CategoryService.CategoryRef;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.ExpenseDtos.*;
import com.spendwise.ml.ClassificationJob;
import com.spendwise.ml.ClassificationJobService;
import com.spendwise.ml.ExpenseClassifier;
import com.spendwise.ml.MlEntities.MlFeedback;
import com.spendwise.ml.MlEntities.MlFeedbackRepository;
import com.spendwise.ml.MlEntities.MlPrediction;
import com.spendwise.ml.MlEntities.MlPredictionRepository;
import com.spendwise.ml.NaturalLanguageParser;
import com.spendwise.ml.SuggestionService;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** FR-04, FR-05, FR-06: особисті витрати з ML-пропозицією категорії. */
@Service
public class ExpenseService {

    public static final String OP_CREATE = "POST /api/expenses";

    private final ExpenseRepository expenses;
    private final UserRepository users;
    private final CategoryService categoryService;
    private final SuggestionService suggestions;
    private final ExpenseClassifier classifier;
    private final MlPredictionRepository predictions;
    private final MlFeedbackRepository feedback;
    private final ClassificationJobService jobs;
    private final BudgetService budgets;
    private final IdempotencyService idempotency;

    public ExpenseService(ExpenseRepository expenses, UserRepository users, CategoryService categoryService,
                          SuggestionService suggestions, ExpenseClassifier classifier,
                          MlPredictionRepository predictions, MlFeedbackRepository feedback,
                          ClassificationJobService jobs, BudgetService budgets, IdempotencyService idempotency) {
        this.expenses = expenses;
        this.users = users;
        this.categoryService = categoryService;
        this.suggestions = suggestions;
        this.classifier = classifier;
        this.predictions = predictions;
        this.feedback = feedback;
        this.jobs = jobs;
        this.budgets = budgets;
        this.idempotency = idempotency;
    }

    // ------------------------------------------------------------------ читання

    @Transactional(readOnly = true)
    public PageDto<ExpenseDto> list(UUID userId, LocalDate from, LocalDate to, String categoryId, String q,
                                    BigDecimal minAmount, BigDecimal maxAmount, String sort, int limit, int offset) {
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.fieldError("dateFrom", "Дата початку має бути не пізніше дати завершення.");
        }
        if (limit < 1 || limit > 100) throw ApiException.fieldError("limit", "limit має бути від 1 до 100.");
        if (offset < 0) throw ApiException.fieldError("offset", "offset не може бути від’ємним.");
        Specification<Expense> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("ownerId"), userId));
            ps.add(cb.isNull(root.get("groupId")));
            if (from != null) ps.add(cb.greaterThanOrEqualTo(root.get("expenseDate"), from));
            if (to != null) ps.add(cb.lessThanOrEqualTo(root.get("expenseDate"), to));
            if (categoryId != null && !categoryId.isBlank()) {
                if ("none".equalsIgnoreCase(categoryId)) {
                    ps.add(cb.isNull(root.get("categoryId")));
                } else {
                    ps.add(cb.equal(root.get("categoryId"), parseUuid("categoryId", categoryId)));
                }
            }
            if (q != null && !q.isBlank()) {
                ps.add(cb.like(cb.lower(root.get("description")), "%" + q.trim().toLowerCase(Locale.ROOT)
                        .replace("%", "\\%").replace("_", "\\_") + "%", '\\'));
            }
            if (minAmount != null) ps.add(cb.greaterThanOrEqualTo(root.get("amount"), minAmount));
            if (maxAmount != null) ps.add(cb.lessThanOrEqualTo(root.get("amount"), maxAmount));
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Sort order = switch (sort == null ? "date_desc" : sort) {
            case "date_asc" -> Sort.by("expenseDate").ascending().and(Sort.by("createdAt").ascending());
            case "amount_desc" -> Sort.by("amount").descending();
            case "amount_asc" -> Sort.by("amount").ascending();
            default -> Sort.by("expenseDate").descending().and(Sort.by("createdAt").descending());
        };
        Page<Expense> page = expenses.findAll(spec, PageRequest.of(offset / limit, limit, order));
        // offset не кратний limit — дочитуємо вручну
        List<Expense> items = page.getContent();
        if (offset % limit != 0) {
            items = expenses.findAll(spec, order).stream().skip(offset).limit(limit).toList();
        }
        return new PageDto<>(toDtos(userId, items), page.getTotalElements(), limit, offset);
    }

    @Transactional(readOnly = true)
    public ExpenseDto get(UUID userId, UUID id) {
        return toDto(userId, requireOwn(userId, id), null, null);
    }

    /** Приватна витрата іншого користувача повертає 404 — не розкриваємо її існування (NFR-11, TC-06). */
    Expense requireOwn(UUID userId, UUID id) {
        return expenses.findPersonal(id, userId).orElseThrow(() -> ApiException.notFound("Витрату не знайдено."));
    }

    // ------------------------------------------------------------------ створення

    @Transactional
    public IdempotencyService.Result createIdempotent(UUID userId, String key, ExpenseRequest req) {
        return idempotency.execute(userId, OP_CREATE, key, req, 201, () -> createInternal(userId, req));
    }

    @Transactional
    public ExpenseDto create(UUID userId, ExpenseRequest req) {
        return createInternal(userId, req);
    }

    @Transactional
    public List<ExpenseDto> createBatch(UUID userId, BatchRequest req) {
        List<ExpenseDto> out = new ArrayList<>();
        for (int i = 0; i < req.items().size(); i++) {
            try {
                out.add(createInternal(userId, req.items().get(i)));
            } catch (ApiException e) {
                Map<String, List<String>> errors = new LinkedHashMap<>();
                errors.put("items[" + i + "]", List.of(e.getMessage()));
                throw new ApiException(e.getStatus(), e.getCode(), e.getTitle(),
                        "Витрата №" + (i + 1) + ": " + e.getMessage(), errors, null);
            }
        }
        return out;
    }

    private ExpenseDto createInternal(UUID userId, ExpenseRequest req) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        validateDate(req.date());
        Money.requirePositive("amount", req.amount());
        Category category = req.categoryId() == null ? null : categoryService.requireVisible(req.categoryId(), userId);
        Expense e = new Expense();
        e.setOwnerId(userId);
        e.setPayerId(userId);
        e.setAmount(Money.of(req.amount()));
        e.setCurrency(req.currency() == null ? user.getPreferredCurrency() : Money.normalizeCurrency(req.currency()));
        e.setDescription(req.description().trim());
        e.setExpenseDate(req.date());
        e.setCategoryId(category == null ? null : category.getId());
        expenses.saveAndFlush(e);

        UUID jobId = null;
        if (category != null) {
            recordPrediction(user, e, category.getId());
        } else if (classifier.isReady()) {
            // Без категорії — ставимо фонову задачу класифікації (CF-05).
            ClassificationJob job = jobs.enqueue(e, userId, classifier.modelVersion());
            jobId = job.getId();
        }
        return toDto(userId, e, jobId, budgets.warningsFor(userId, e.getExpenseDate()));
    }

    // ------------------------------------------------------------------ оновлення / видалення

    /** CF-02: оптимістичне блокування — зміна лише якщо version == expectedVersion. */
    @Transactional
    public ExpenseDto update(UUID userId, UUID id, UpdateExpenseRequest req) {
        Expense e = requireOwn(userId, id);
        if (!Objects.equals(e.getVersion(), req.expectedVersion())) {
            throw ApiException.conflict("VERSION_CONFLICT", "Витрату вже змінено (поточна версія "
                    + e.getVersion() + ", ви редагували " + req.expectedVersion() + "). Оновіть дані та повторіть.");
        }
        User user = users.findById(userId).orElseThrow();
        if (req.amount() != null) {
            Money.requirePositive("amount", req.amount());
            e.setAmount(Money.of(req.amount()));
        }
        if (req.currency() != null) e.setCurrency(Money.normalizeCurrency(req.currency()));
        if (req.description() != null) e.setDescription(req.description().trim());
        if (req.date() != null) {
            validateDate(req.date());
            e.setExpenseDate(req.date());
        }
        if (Boolean.TRUE.equals(req.clearCategory())) {
            e.setCategoryId(null);
        } else if (req.categoryId() != null && !req.categoryId().equals(e.getCategoryId())) {
            Category c = categoryService.requireVisible(req.categoryId(), userId);
            e.setCategoryId(c.getId());
            recordPrediction(user, e, c.getId());
        }
        expenses.flush(); // UPDATE … WHERE id=? AND version=? — конкурентна зміна дасть 409
        return toDto(userId, e, null, budgets.warningsFor(userId, e.getExpenseDate()));
    }

    @Transactional
    public void delete(UUID userId, UUID id, Long expectedVersion) {
        Expense e = requireOwn(userId, id);
        if (expectedVersion != null && !Objects.equals(e.getVersion(), expectedVersion)) {
            throw ApiException.conflict("VERSION_CONFLICT", "Витрату вже змінено. Оновіть дані перед видаленням.");
        }
        expenses.delete(e);
    }

    // ------------------------------------------------------------------ ML

    /**
     * Фіксує прогноз ML для витрати та порівнює з категорією, яку обрав користувач.
     * Виправлення зберігаються для донавчання лише за згоди користувача (розділ 9 SRS).
     */
    private void recordPrediction(User user, Expense e, UUID chosenCategoryId) {
        if (!classifier.isReady()) return;
        Optional<ExpenseClassifier.Prediction> p = classifier.predict(e.getDescription());
        if (p.isEmpty()) return;
        Category suggested = suggestions.systemCategory(p.get().systemKey());
        if (suggested == null) return;
        boolean accepted = suggested.getId().equals(chosenCategoryId);
        MlPrediction mp = predictions.findByExpenseId(e.getId()).orElseGet(() -> new MlPrediction(e.getId()));
        mp.update(suggested.getId(), p.get().confidence(), p.get().modelVersion(),
                e.getVersion() == null ? 0 : e.getVersion(), accepted);
        predictions.save(mp);
        if (!accepted && user.isMlConsent()) {
            feedback.save(new MlFeedback(user.getId(), e.getDescription(), chosenCategoryId));
        }
    }

    @Transactional
    public ClassificationJobService.JobDto classify(UUID userId, UUID id) {
        Expense e = requireOwn(userId, id);
        if (!classifier.isReady()) {
            throw ApiException.unavailable("ML-класифікатор тимчасово недоступний. Оберіть категорію вручну.", 30);
        }
        return jobs.toDto(jobs.enqueue(e, userId, classifier.modelVersion()));
    }

    @Transactional
    public ClassifyAllResponse classifyUncategorized(UUID userId) {
        if (!classifier.isReady()) {
            throw ApiException.unavailable("ML-класифікатор тимчасово недоступний.", 30);
        }
        List<UUID> ids = new ArrayList<>();
        for (Expense e : expenses.findUncategorizedPersonal(userId)) {
            ClassificationJob j = jobs.enqueue(e, userId, classifier.modelVersion());
            if (!ClassificationJob.DONE.equals(j.getStatus()) || !j.isApplied()) ids.add(j.getId());
        }
        return new ClassifyAllResponse(ids.size(), ids);
    }

    @Transactional(readOnly = true)
    /** Дата клієнта приймається, лише якщо вона в межах ±1 дня від серверної (часові пояси). */
    private static LocalDate today(LocalDate client) {
        LocalDate server = LocalDate.now();
        if (client == null || client.isBefore(server.minusDays(1)) || client.isAfter(server.plusDays(1))) return server;
        return client;
    }

    public NaturalResponse parseNatural(UUID userId, String text, LocalDate clientToday) {
        User user = users.findById(userId).orElseThrow();
        boolean ml = classifier.isReady();
        List<NaturalDraft> drafts = new ArrayList<>();
        for (NaturalLanguageParser.ParsedItem item : NaturalLanguageParser.parse(text, today(clientToday),
                user.getPreferredCurrency())) {
            SuggestionService.Suggestion s = ml ? suggestions.suggest(userId, item.description()).orElse(null) : null;
            drafts.add(new NaturalDraft(item.description(), item.amount(), item.currency(), item.date(),
                    item.sourceText(), s));
        }
        if (drafts.isEmpty()) {
            throw ApiException.unprocessable("NOTHING_PARSED",
                    "Не вдалося розпізнати жодної витрати. Спробуйте формат «кава 65 грн, таксі 180».");
        }
        return new NaturalResponse(drafts, classifier.modelVersion(), ml);
    }

    // ------------------------------------------------------------------ DTO

    private List<ExpenseDto> toDtos(UUID userId, List<Expense> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Category> cats = categoryService.visibleMap(userId);
        Map<UUID, MlPrediction> preds = predictions.findByExpenseIdIn(list.stream().map(Expense::getId).toList())
                .stream().collect(Collectors.toMap(MlPrediction::getExpenseId, p -> p, (a, b) -> a));
        return list.stream().map(e -> toDto(e, cats, preds.get(e.getId()), null, null)).toList();
    }

    ExpenseDto toDto(UUID userId, Expense e, UUID jobId, List<BudgetService.Warning> warnings) {
        Map<UUID, Category> cats = categoryService.visibleMap(userId);
        return toDto(e, cats, predictions.findByExpenseId(e.getId()).orElse(null), jobId, warnings);
    }

    private ExpenseDto toDto(Expense e, Map<UUID, Category> cats, MlPrediction p, UUID jobId,
                             List<BudgetService.Warning> warnings) {
        Category c = e.getCategoryId() == null ? null : cats.get(e.getCategoryId());
        PredictionDto pd = null;
        if (p != null) {
            Category sc = p.getSuggestedCategoryId() == null ? null : cats.get(p.getSuggestedCategoryId());
            pd = new PredictionDto(p.getSuggestedCategoryId(), sc == null ? null : sc.getName(), p.getConfidence(),
                    p.getModelVersion(), p.getAccepted());
        }
        return new ExpenseDto(e.getId(), e.getAmount(), e.getCurrency(), e.getDescription(), e.getExpenseDate(),
                e.getCategoryId(), CategoryRef.of(c), e.getVersion() == null ? 0 : e.getVersion(), e.getCreatedAt(),
                e.getUpdatedAt(), pd, jobId, warnings == null ? List.of() : warnings);
    }

    static void validateDate(LocalDate date) {
        if (date == null) throw ApiException.fieldError("date", "Вкажіть дату.");
        if (date.isAfter(LocalDate.now().plusDays(1))) {
            throw ApiException.fieldError("date", "Дата витрати не може бути в майбутньому.");
        }
        if (date.isBefore(LocalDate.of(2000, 1, 1))) {
            throw ApiException.fieldError("date", "Дата витрати занадто давня.");
        }
    }

    static UUID parseUuid(String field, String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.fieldError(field, "Некоректний ідентифікатор.");
        }
    }
}
