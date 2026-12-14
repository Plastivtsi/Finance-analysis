package com.spendwise.analytics;

import com.spendwise.budget.BudgetService;
import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.category.CategoryService.CategoryRef;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.expense.LedgerRow;
import com.spendwise.group.BalanceService;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.GroupRepositories.GroupRepository;
import com.spendwise.group.GroupRepositories.SettlementRepository;
import com.spendwise.group.SettlementCalculator;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * FR-08, FR-18: аналітика витрат за періодами та категоріями. Враховуються особисті витрати та лише власні
 * частки групових витрат. Різні валюти не підсумовуються. CF-04: панель будується в одній read-only транзакції
 * REPEATABLE READ — усі показники узгоджені між собою (MVCC snapshot).
 */
@Service
public class AnalyticsService {

    public record Period(LocalDate dateFrom, LocalDate dateTo, long days) {}

    public record Summary(String currency, BigDecimal totalAmount, long expenseCount, BigDecimal personalAmount,
                          BigDecimal groupShareAmount, BigDecimal averagePerDay, BigDecimal largestExpense,
                          BigDecimal previousPeriodTotal, Double changePercent, Map<String, BigDecimal> totalsByCurrency,
                          List<String> availableCurrencies, Period period, Period previousPeriod) {}

    public record CategoryAmount(UUID categoryId, String categoryName, String color, String icon,
                                 BigDecimal totalAmount, long count, double percentage) {}

    public record TimelinePoint(String period, BigDecimal amount, BigDecimal personal, BigDecimal group) {}

    public record CompareRow(UUID categoryId, String categoryName, String color, String icon, BigDecimal current,
                             BigDecimal previous, BigDecimal difference, Double changePercent) {}

    public record TopExpense(UUID expenseId, String description, LocalDate date, BigDecimal amount,
                             CategoryRef category, String source, UUID groupId) {}

    public record GroupBalance(UUID groupId, String groupName, String currency, String status, BigDecimal balance) {}

    public record GroupOverview(List<GroupBalance> balances, long activeGroups, long pendingConfirmations) {}

    public record Dashboard(Summary summary, List<CategoryAmount> byCategory, List<TimelinePoint> timeline,
                            String granularity, List<CompareRow> comparison, List<TopExpense> topExpenses,
                            BudgetService.BudgetStatus budget, GroupOverview groups) {}

    private static final UUID UNCATEGORIZED = new UUID(0, 0);

    private final ExpenseRepository expenses;
    private final CategoryRepository categories;
    private final UserRepository users;
    private final BudgetService budgets;
    private final GroupRepository groups;
    private final GroupMemberRepository members;
    private final SettlementRepository settlements;
    private final BalanceService balanceService;

    public AnalyticsService(ExpenseRepository expenses, CategoryRepository categories, UserRepository users,
                            BudgetService budgets, GroupRepository groups, GroupMemberRepository members,
                            SettlementRepository settlements, BalanceService balanceService) {
        this.expenses = expenses;
        this.categories = categories;
        this.users = users;
        this.budgets = budgets;
        this.groups = groups;
        this.members = members;
        this.settlements = settlements;
        this.balanceService = balanceService;
    }

    // ------------------------------------------------------------------ публічні операції

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Summary summary(UUID userId, LocalDate from, LocalDate to, String currency) {
        Ctx ctx = context(userId, from, to, currency);
        return buildSummary(ctx);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CategoryAmount> byCategory(UUID userId, LocalDate from, LocalDate to, String currency) {
        Ctx ctx = context(userId, from, to, currency);
        return buildByCategory(ctx.rows, ctx.categories);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<TimelinePoint> timeline(UUID userId, LocalDate from, LocalDate to, String currency, String granularity) {
        Ctx ctx = context(userId, from, to, currency);
        return buildTimeline(ctx, resolveGranularity(ctx, granularity));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<CompareRow> compare(UUID userId, LocalDate from, LocalDate to, String currency) {
        Ctx ctx = context(userId, from, to, currency);
        return buildComparison(ctx);
    }

    /** Уся панель — в одному узгодженому знімку бази (CF-04). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard dashboard(UUID userId, LocalDate from, LocalDate to, String currency, String granularity) {
        Ctx ctx = context(userId, from, to, currency);
        String gran = resolveGranularity(ctx, granularity);
        List<TopExpense> top = ctx.rows.stream()
                .sorted(Comparator.comparing(LedgerRow::amount).reversed())
                .limit(5)
                .map(r -> new TopExpense(r.expenseId(), r.description(), r.date(), r.amount(),
                        CategoryRef.of(r.categoryId() == null ? null : ctx.categories.get(r.categoryId())),
                        r.groupId() == null ? "PERSONAL" : "GROUP", r.groupId()))
                .toList();
        return new Dashboard(buildSummary(ctx), buildByCategory(ctx.rows, ctx.categories), buildTimeline(ctx, gran),
                gran, buildComparison(ctx), top, budgets.status(userId, YearMonth.from(ctx.to)), groupOverview(userId));
    }

    // ------------------------------------------------------------------ обчислення

    private final class Ctx {
        UUID userId;
        String currency;
        LocalDate from;
        LocalDate to;
        LocalDate prevFrom;
        LocalDate prevTo;
        List<LedgerRow> rows;
        List<LedgerRow> prevRows;
        Map<UUID, Category> categories;
        List<String> currencies;
    }

    private Ctx context(UUID userId, LocalDate from, LocalDate to, String currency) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        LocalDate today = LocalDate.now();
        LocalDate f = from != null ? from : today.withDayOfMonth(1);
        LocalDate t = to != null ? to : (from != null ? f.plusMonths(1).minusDays(1) : today);
        if (f.isAfter(t)) {
            throw ApiException.fieldError("dateFrom", "Дата початку має бути не пізніше дати завершення.");
        }
        if (ChronoUnit.DAYS.between(f, t) > 3660) {
            throw ApiException.fieldError("dateTo", "Період аналітики не може перевищувати 10 років.");
        }
        Ctx ctx = new Ctx();
        ctx.userId = userId;
        ctx.currency = currency == null || currency.isBlank() ? user.getPreferredCurrency() : Money.normalizeCurrency(currency);
        ctx.from = f;
        ctx.to = t;
        long days = ChronoUnit.DAYS.between(f, t) + 1;
        ctx.prevTo = f.minusDays(1);
        ctx.prevFrom = ctx.prevTo.minusDays(days - 1);
        ctx.rows = ledger(userId, ctx.currency, f, t);
        ctx.prevRows = ledger(userId, ctx.currency, ctx.prevFrom, ctx.prevTo);
        ctx.categories = new HashMap<>();
        Set<UUID> catIds = new HashSet<>();
        ctx.rows.forEach(r -> { if (r.categoryId() != null) catIds.add(r.categoryId()); });
        ctx.prevRows.forEach(r -> { if (r.categoryId() != null) catIds.add(r.categoryId()); });
        categories.findAllById(catIds).forEach(c -> ctx.categories.put(c.getId(), c));
        TreeSet<String> cur = new TreeSet<>(expenses.personalCurrencies(userId));
        cur.addAll(expenses.shareCurrencies(userId));
        cur.add(user.getPreferredCurrency());
        ctx.currencies = new ArrayList<>(cur);
        return ctx;
    }

    private List<LedgerRow> ledger(UUID userId, String currency, LocalDate from, LocalDate to) {
        List<LedgerRow> rows = new ArrayList<>(expenses.personalLedger(userId, currency, from, to));
        rows.addAll(expenses.groupShareLedger(userId, currency, from, to));
        return rows;
    }

    private Summary buildSummary(Ctx ctx) {
        BigDecimal personal = Money.zero(), group = Money.zero(), largest = Money.zero();
        for (LedgerRow r : ctx.rows) {
            if (r.groupId() == null) personal = personal.add(r.amount()); else group = group.add(r.amount());
            if (r.amount().compareTo(largest) > 0) largest = r.amount();
        }
        BigDecimal total = personal.add(group);
        BigDecimal prev = ctx.prevRows.stream().map(LedgerRow::amount).reduce(Money.zero(), BigDecimal::add);
        long days = ChronoUnit.DAYS.between(ctx.from, ctx.to) + 1;
        BigDecimal avg = total.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
        Double change = prev.signum() == 0 ? null
                : total.subtract(prev).multiply(BigDecimal.valueOf(100)).divide(prev, 1, RoundingMode.HALF_UP).doubleValue();
        Map<String, BigDecimal> byCurrency = new LinkedHashMap<>();
        for (String c : ctx.currencies) {
            BigDecimal sum = c.equals(ctx.currency) ? total
                    : ledger(ctx.userId, c, ctx.from, ctx.to).stream().map(LedgerRow::amount)
                    .reduce(Money.zero(), BigDecimal::add);
            if (sum.signum() != 0 || c.equals(ctx.currency)) byCurrency.put(c, Money.of(sum));
        }
        return new Summary(ctx.currency, Money.of(total), ctx.rows.size(), Money.of(personal), Money.of(group), avg,
                Money.of(largest), Money.of(prev), change, byCurrency, ctx.currencies,
                new Period(ctx.from, ctx.to, days), new Period(ctx.prevFrom, ctx.prevTo, days));
    }

    private List<CategoryAmount> buildByCategory(List<LedgerRow> rows, Map<UUID, Category> cats) {
        Map<UUID, BigDecimal> sums = new HashMap<>();
        Map<UUID, Long> counts = new HashMap<>();
        BigDecimal total = Money.zero();
        for (LedgerRow r : rows) {
            UUID key = r.categoryId() == null ? UNCATEGORIZED : r.categoryId();
            sums.merge(key, r.amount(), BigDecimal::add);
            counts.merge(key, 1L, Long::sum);
            total = total.add(r.amount());
        }
        List<CategoryAmount> out = new ArrayList<>();
        for (Map.Entry<UUID, BigDecimal> e : sums.entrySet()) {
            Category c = cats.get(e.getKey());
            out.add(new CategoryAmount(c == null ? null : c.getId(), c == null ? "Без категорії" : c.getName(),
                    c == null ? "#94A3B8" : c.getColor(), c == null ? "circle-help" : c.getIcon(), Money.of(e.getValue()),
                    counts.get(e.getKey()), pct(e.getValue(), total)));
        }
        out.sort(Comparator.comparing(CategoryAmount::totalAmount).reversed());
        return out;
    }

    private String resolveGranularity(Ctx ctx, String requested) {
        if ("day".equals(requested) || "month".equals(requested) || "week".equals(requested)) return requested;
        long days = ChronoUnit.DAYS.between(ctx.from, ctx.to) + 1;
        return days <= 62 ? "day" : days <= 190 ? "week" : "month";
    }

    private List<TimelinePoint> buildTimeline(Ctx ctx, String granularity) {
        TreeMap<LocalDate, BigDecimal[]> buckets = new TreeMap<>();
        LocalDate cursor = bucketStart(ctx.from, granularity);
        while (!cursor.isAfter(ctx.to)) {
            buckets.put(cursor, new BigDecimal[]{Money.zero(), Money.zero()});
            cursor = switch (granularity) {
                case "month" -> cursor.plusMonths(1);
                case "week" -> cursor.plusWeeks(1);
                default -> cursor.plusDays(1);
            };
        }
        for (LedgerRow r : ctx.rows) {
            BigDecimal[] b = buckets.computeIfAbsent(bucketStart(r.date(), granularity),
                    k -> new BigDecimal[]{Money.zero(), Money.zero()});
            if (r.groupId() == null) b[0] = b[0].add(r.amount()); else b[1] = b[1].add(r.amount());
        }
        List<TimelinePoint> out = new ArrayList<>();
        buckets.forEach((k, v) -> out.add(new TimelinePoint(
                "month".equals(granularity) ? YearMonth.from(k).toString() : k.toString(),
                Money.of(v[0].add(v[1])), Money.of(v[0]), Money.of(v[1]))));
        return out;
    }

    private static LocalDate bucketStart(LocalDate d, String granularity) {
        return switch (granularity) {
            case "month" -> d.withDayOfMonth(1);
            case "week" -> d.minusDays(d.getDayOfWeek().getValue() - 1L);
            default -> d;
        };
    }

    private List<CompareRow> buildComparison(Ctx ctx) {
        Map<UUID, BigDecimal> cur = new HashMap<>(), prev = new HashMap<>();
        ctx.rows.forEach(r -> cur.merge(r.categoryId() == null ? UNCATEGORIZED : r.categoryId(), r.amount(), BigDecimal::add));
        ctx.prevRows.forEach(r -> prev.merge(r.categoryId() == null ? UNCATEGORIZED : r.categoryId(), r.amount(), BigDecimal::add));
        Set<UUID> keys = new HashSet<>(cur.keySet());
        keys.addAll(prev.keySet());
        List<CompareRow> out = new ArrayList<>();
        for (UUID k : keys) {
            Category c = ctx.categories.get(k);
            BigDecimal a = cur.getOrDefault(k, Money.zero()), b = prev.getOrDefault(k, Money.zero());
            Double change = b.signum() == 0 ? null
                    : a.subtract(b).multiply(BigDecimal.valueOf(100)).divide(b, 1, RoundingMode.HALF_UP).doubleValue();
            out.add(new CompareRow(c == null ? null : c.getId(), c == null ? "Без категорії" : c.getName(),
                    c == null ? "#94A3B8" : c.getColor(), c == null ? "circle-help" : c.getIcon(), Money.of(a),
                    Money.of(b), Money.of(a.subtract(b)), change));
        }
        out.sort(Comparator.comparing((CompareRow r) -> r.current().max(r.previous())).reversed());
        return out;
    }

    private GroupOverview groupOverview(UUID userId) {
        List<GroupBalance> list = new ArrayList<>();
        long active = 0;
        for (GroupMember m : members.findActiveByUser(userId)) {
            ExpenseGroup g = groups.findById(m.getGroupId()).orElse(null);
            if (g == null) continue;
            if (g.isActive()) active++;
            SettlementCalculator.Balance b = balanceService.balances(g.getId()).get(userId);
            BigDecimal net = b == null ? Money.zero() : b.net();
            if (net.signum() != 0 || g.isActive()) {
                list.add(new GroupBalance(g.getId(), g.getName(), g.getBaseCurrency(), g.getStatus(), net));
            }
        }
        list.sort(Comparator.comparing((GroupBalance x) -> x.balance().abs()).reversed());
        return new GroupOverview(list, active, settlements.countPendingForCreditor(userId));
    }

    private static double pct(BigDecimal part, BigDecimal total) {
        if (total.signum() == 0) return 0;
        return part.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP).doubleValue();
    }
}
