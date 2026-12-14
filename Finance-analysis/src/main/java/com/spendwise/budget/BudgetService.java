package com.spendwise.budget;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryService;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.expense.LedgerRow;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** FR-09: місячний бюджет (загальний і за категоріями) та попередження про перевищення. */
@Service
public class BudgetService {

    @Entity(name = "CategoryBudget")
    @Table(name = "category_budgets")
    public static class CategoryBudget {
        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(name = "user_id", nullable = false)
        private UUID userId;
        @Column(name = "category_id", nullable = false)
        private UUID categoryId;
        @Column(nullable = false, precision = 14, scale = 2)
        private BigDecimal amount;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();

        protected CategoryBudget() {}

        public CategoryBudget(UUID userId, UUID categoryId, BigDecimal amount) {
            this.userId = userId;
            this.categoryId = categoryId;
            this.amount = amount;
        }

        public UUID getCategoryId() { return categoryId; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
    }

    public interface CategoryBudgetRepository extends JpaRepository<CategoryBudget, UUID> {
        List<CategoryBudget> findByUserId(UUID userId);

        Optional<CategoryBudget> findByUserIdAndCategoryId(UUID userId, UUID categoryId);
    }

    public record Warning(String scope, UUID categoryId, String categoryName, BigDecimal budget, BigDecimal spent,
                          double percent, String level, String message) {}

    public record CategoryBudgetStatus(UUID categoryId, String name, String color, String icon, BigDecimal budget,
                                       BigDecimal spent, double percent, String level) {}

    public record BudgetStatus(String month, String currency, BigDecimal monthlyBudget, BigDecimal spent,
                               BigDecimal remaining, double percent, String level, int daysLeft,
                               BigDecimal dailyAllowance, List<CategoryBudgetStatus> categories,
                               List<Warning> warnings) {}

    private final UserRepository users;
    private final CategoryBudgetRepository budgets;
    private final ExpenseRepository expenses;
    private final CategoryService categoryService;

    public BudgetService(UserRepository users, CategoryBudgetRepository budgets, ExpenseRepository expenses,
                         CategoryService categoryService) {
        this.users = users;
        this.budgets = budgets;
        this.expenses = expenses;
        this.categoryService = categoryService;
    }

    @Transactional(readOnly = true)
    public BudgetStatus status(UUID userId, YearMonth month) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        String currency = user.getPreferredCurrency();
        LocalDate from = month.atDay(1), to = month.atEndOfMonth();
        List<LedgerRow> rows = new ArrayList<>(expenses.personalLedger(userId, currency, from, to));
        rows.addAll(expenses.groupShareLedger(userId, currency, from, to));

        BigDecimal spent = Money.zero();
        Map<UUID, BigDecimal> byCategory = new HashMap<>();
        for (LedgerRow r : rows) {
            spent = spent.add(r.amount());
            if (r.categoryId() != null) byCategory.merge(r.categoryId(), r.amount(), BigDecimal::add);
        }

        Map<UUID, Category> cats = categoryService.visibleMap(userId);
        List<CategoryBudgetStatus> catStatuses = new ArrayList<>();
        List<Warning> warnings = new ArrayList<>();
        BigDecimal total = user.getMonthlyBudget();
        double totalPct = percent(spent, total);
        String totalLevel = level(totalPct, total);
        if (total != null && !"OK".equals(totalLevel)) {
            warnings.add(new Warning("TOTAL", null, null, total, spent, totalPct, totalLevel,
                    "EXCEEDED".equals(totalLevel) ? "Місячний бюджет перевищено." : "Використано понад 80% місячного бюджету."));
        }
        for (CategoryBudget b : budgets.findByUserId(userId)) {
            Category c = cats.get(b.getCategoryId());
            if (c == null) continue;
            BigDecimal s = byCategory.getOrDefault(c.getId(), Money.zero());
            double pct = percent(s, b.getAmount());
            String lvl = level(pct, b.getAmount());
            catStatuses.add(new CategoryBudgetStatus(c.getId(), c.getName(), c.getColor(), c.getIcon(), b.getAmount(),
                    Money.of(s), pct, lvl));
            if (!"OK".equals(lvl)) {
                warnings.add(new Warning("CATEGORY", c.getId(), c.getName(), b.getAmount(), Money.of(s), pct, lvl,
                        "EXCEEDED".equals(lvl) ? "Перевищено бюджет категорії «" + c.getName() + "»."
                                : "Використано понад 80% бюджету категорії «" + c.getName() + "»."));
            }
        }
        catStatuses.sort(Comparator.comparingDouble(CategoryBudgetStatus::percent).reversed());

        LocalDate today = LocalDate.now();
        int daysLeft = month.equals(YearMonth.from(today)) ? month.lengthOfMonth() - today.getDayOfMonth() + 1
                : (month.isAfter(YearMonth.from(today)) ? month.lengthOfMonth() : 0);
        BigDecimal remaining = total == null ? null : Money.of(total.subtract(spent));
        BigDecimal daily = remaining == null || daysLeft == 0 || remaining.signum() <= 0 ? null
                : remaining.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.DOWN);
        return new BudgetStatus(month.toString(), currency, total, Money.of(spent), remaining, totalPct, totalLevel,
                daysLeft, daily, catStatuses, warnings);
    }

    @Transactional(readOnly = true)
    public List<Warning> warningsFor(UUID userId, LocalDate date) {
        return status(userId, YearMonth.from(date)).warnings();
    }

    @Transactional
    public void setTotal(UUID userId, BigDecimal amount) {
        if (amount != null) Money.requirePositive("amount", amount);
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        user.setMonthlyBudget(Money.of(amount));
    }

    @Transactional
    public void setCategory(UUID userId, UUID categoryId, BigDecimal amount) {
        Money.requirePositive("amount", amount);
        categoryService.requireVisible(categoryId, userId);
        CategoryBudget b = budgets.findByUserIdAndCategoryId(userId, categoryId)
                .orElseGet(() -> new CategoryBudget(userId, categoryId, Money.of(amount)));
        b.setAmount(Money.of(amount));
        budgets.save(b);
    }

    @Transactional
    public void deleteCategory(UUID userId, UUID categoryId) {
        CategoryBudget b = budgets.findByUserIdAndCategoryId(userId, categoryId)
                .orElseThrow(() -> ApiException.notFound("Бюджет для категорії не задано."));
        budgets.delete(b);
    }

    private static double percent(BigDecimal spent, BigDecimal budget) {
        if (budget == null || budget.signum() == 0) return 0;
        return spent.multiply(BigDecimal.valueOf(100)).divide(budget, 1, RoundingMode.HALF_UP).doubleValue();
    }

    private static String level(double pct, BigDecimal budget) {
        if (budget == null) return "NONE";
        if (pct >= 100) return "EXCEEDED";
        if (pct >= 80) return "WARNING";
        return "OK";
    }
}
