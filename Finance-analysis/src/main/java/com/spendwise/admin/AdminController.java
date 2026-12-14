package com.spendwise.admin;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupRepositories.GroupRepository;
import com.spendwise.group.GroupRepositories.SettlementRepository;
import com.spendwise.ml.ClassificationJobService;
import com.spendwise.ml.ExpenseClassifier;
import com.spendwise.ml.MlEntities.MlFeedback;
import com.spendwise.ml.MlEntities.MlFeedbackRepository;
import com.spendwise.ml.MlEntities.MlPredictionRepository;
import com.spendwise.ml.TrainingDataGenerator;
import com.spendwise.security.CurrentUser;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Адміністрування: стан системи, якість ML, ручне перенавчання, керування ролями (ROLE_ADMIN). */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin", description = "Адмін-панель (лише ADMIN)")
public class AdminController {

    public record Overview(long usersTotal, long usersActive, long usersVerified, long groupsActive, long groupsClosed,
                           long personalExpenses, long groupExpenses, BigDecimal confirmedSettlements,
                           Map<String, Long> classificationJobs, long mlAccepted, long mlCorrected,
                           Double mlAcceptanceRate, long feedbackSamples, String modelVersion) {}

    public record AdminUser(UUID id, String email, String displayName, String role, String status,
                            boolean emailVerified, boolean mlConsent, String preferredCurrency, Instant createdAt) {}

    public record RoleRequest(@NotBlank @Pattern(regexp = "USER|ADMIN", message = "Роль: USER або ADMIN") String role) {}

    private final UserRepository users;
    private final GroupRepository groups;
    private final ExpenseRepository expenses;
    private final SettlementRepository settlements;
    private final ClassificationJobService jobs;
    private final MlPredictionRepository predictions;
    private final MlFeedbackRepository feedback;
    private final CategoryRepository categories;
    private final ExpenseClassifier classifier;
    private final BackupService backups;

    public AdminController(UserRepository users, GroupRepository groups, ExpenseRepository expenses,
                           SettlementRepository settlements, ClassificationJobService jobs,
                           MlPredictionRepository predictions, MlFeedbackRepository feedback,
                           CategoryRepository categories, ExpenseClassifier classifier, BackupService backups) {
        this.users = users;
        this.groups = groups;
        this.expenses = expenses;
        this.settlements = settlements;
        this.jobs = jobs;
        this.predictions = predictions;
        this.feedback = feedback;
        this.categories = categories;
        this.classifier = classifier;
        this.backups = backups;
    }

    @GetMapping("/overview")
    @Operation(summary = "Загальний стан системи")
    @Transactional(readOnly = true)
    public Overview overview() {
        long accepted = predictions.countAccepted();
        long corrected = predictions.countCorrected();
        Double rate = accepted + corrected == 0 ? null : Math.round(1000.0 * accepted / (accepted + corrected)) / 10.0;
        return new Overview(users.count(), users.countByStatus(User.STATUS_ACTIVE), users.countVerifiedActive(),
                groups.countByStatus(ExpenseGroup.ACTIVE), groups.countByStatus(ExpenseGroup.CLOSED),
                expenses.countPersonal(), expenses.countGroup(), Money.of(settlements.totalConfirmed()), jobs.stats(),
                accepted, corrected, rate, feedback.count(), classifier.isReady() ? classifier.modelVersion() : null);
    }

    @GetMapping("/ml")
    @Operation(summary = "Метрики моделі: accuracy, macro-F1, матриця помилок")
    public ExpenseClassifier.ModelInfo ml() {
        if (!classifier.isReady()) throw ApiException.unavailable("Модель ще не навчена. Спробуйте за кілька секунд.", 5);
        return classifier.info();
    }

    @PostMapping("/ml/retrain")
    @Operation(summary = "Перенавчити модель з урахуванням виправлень користувачів (лише за згодою)")
    public ExpenseClassifier.ModelInfo retrain() {
        Map<UUID, String> keyById = new HashMap<>();
        for (Category c : categories.findBySystemKeyIsNotNull()) keyById.put(c.getId(), c.getSystemKey());
        List<TrainingDataGenerator.Sample> samples = new ArrayList<>();
        for (MlFeedback f : feedback.findConsented()) {
            String key = keyById.get(f.getCategoryId());
            if (key != null) samples.add(new TrainingDataGenerator.Sample(f.getDescription(), key));
        }
        return classifier.train(samples);
    }

    @GetMapping("/users")
    @Operation(summary = "Список користувачів")
    @Transactional(readOnly = true)
    public List<AdminUser> users(@RequestParam(required = false) String q) {
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        return users.findAll(Sort.by("createdAt").descending()).stream()
                .filter(u -> needle.isEmpty() || u.getEmail().toLowerCase(Locale.ROOT).contains(needle)
                        || u.getDisplayName().toLowerCase(Locale.ROOT).contains(needle))
                .limit(500)
                .map(AdminController::toDto).toList();
    }

    @PutMapping("/users/{id}/role")
    @Operation(summary = "Змінити системну роль користувача")
    @Transactional
    public AdminUser role(@PathVariable UUID id, @Valid @RequestBody RoleRequest req) {
        if (id.equals(CurrentUser.id()) && !User.ROLE_ADMIN.equals(req.role())) {
            throw ApiException.conflict("CANNOT_DEMOTE_SELF", "Не можна зняти роль адміністратора із себе.");
        }
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        u.setRole(req.role());
        return toDto(u);
    }

    @GetMapping("/backups")
    @Operation(summary = "Резервні копії бази (NFR-10) та результати перевірки відновлення")
    public BackupService.BackupList backups() {
        return backups.list();
    }

    @PostMapping("/backups")
    @Operation(summary = "Створити резервну копію зараз і перевірити відновлення")
    public BackupService.BackupInfo backupNow() {
        return backups.backupNow();
    }

    private static AdminUser toDto(User u) {
        return new AdminUser(u.getId(), u.getEmail(), u.getDisplayName(), u.getRole(), u.getStatus(),
                u.isEmailVerified(), u.isMlConsent(), u.getPreferredCurrency(), u.getCreatedAt());
    }
}
