package com.spendwise.group;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.category.CategoryService;
import com.spendwise.category.CategoryService.CategoryRef;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.Expense;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.expense.ExpenseShare;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.ml.ClassificationJobService;
import com.spendwise.ml.ExpenseClassifier;
import com.spendwise.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** FR-12, FR-13, FR-14, FR-22: групові витрати з розподілом часток та журналом змін. */
@Service
public class GroupExpenseService {

    private final ExpenseRepository expenses;
    private final GroupMemberRepository members;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final GroupAccess access;
    private final AuditService audit;
    private final ClassificationJobService jobs;
    private final ExpenseClassifier classifier;

    public GroupExpenseService(ExpenseRepository expenses, GroupMemberRepository members,
                               CategoryRepository categories, CategoryService categoryService, GroupAccess access,
                               AuditService audit, ClassificationJobService jobs, ExpenseClassifier classifier) {
        this.expenses = expenses;
        this.members = members;
        this.categories = categories;
        this.categoryService = categoryService;
        this.access = access;
        this.audit = audit;
        this.jobs = jobs;
        this.classifier = classifier;
    }

    @Transactional(readOnly = true)
    public List<GroupExpenseDto> list(UUID userId, UUID groupId) {
        access.requireGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        List<Expense> list = expenses.findByGroup(groupId);
        Set<UUID> userIds = new HashSet<>();
        list.forEach(e -> {
            userIds.add(e.getPayerId());
            userIds.add(e.getOwnerId());
            e.getShares().forEach(s -> userIds.add(s.getUserId()));
        });
        Map<UUID, User> us = access.usersById(userIds);
        Map<UUID, Category> cats = categoryMap(list);
        return list.stream().map(e -> toDto(e, us, cats, userId, me.isAdmin())).toList();
    }

    @Transactional(readOnly = true)
    public GroupExpenseDto get(UUID userId, UUID groupId, UUID expenseId) {
        GroupMember me = access.requireMember(groupId, userId);
        Expense e = expenses.findInGroup(expenseId, groupId)
                .orElseThrow(() -> ApiException.notFound("Витрату не знайдено."));
        return single(e, userId, me.isAdmin());
    }

    @Transactional
    public GroupExpenseDto create(UUID userId, UUID groupId, GroupExpenseRequest req) {
        ExpenseGroup g = access.lockGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        access.requireActive(g);
        validateDate(req.date());
        Category category = req.categoryId() == null ? null : categoryService.requireVisible(req.categoryId(), userId);
        List<SplitCalculator.Share> shares = computeShares(groupId, req);

        Expense e = new Expense();
        e.setOwnerId(userId);
        e.setGroupId(groupId);
        e.setPayerId(req.payerId());
        e.setAmount(Money.of(req.amount()));
        e.setCurrency(g.getBaseCurrency());
        e.setDescription(req.description().trim());
        e.setExpenseDate(req.date());
        e.setCategoryId(category == null ? null : category.getId());
        e.setSplitType(req.splitType());
        for (SplitCalculator.Share s : shares) {
            e.getShares().add(new ExpenseShare(e, s.userId(), s.amount(), s.percent(), s.weight()));
        }
        expenses.saveAndFlush(e);
        Map<UUID, User> us = access.usersById(collectUsers(e));
        audit.log(groupId, userId, "EXPENSE_CREATED", "EXPENSE", e.getId(),
                "Додано витрату «" + e.getDescription() + "» на " + e.getAmount() + " " + e.getCurrency()
                        + " (платник: " + GroupAccess.nameOf(us, e.getPayerId()) + ", " + splitLabel(e.getSplitType()) + ")",
                snapshot(e, us));
        if (category == null && classifier.isReady()) {
            jobs.enqueue(e, userId, classifier.modelVersion());
        }
        return single(e, userId, me.isAdmin());
    }

    @Transactional
    public GroupExpenseDto update(UUID userId, UUID groupId, UUID expenseId, GroupExpenseRequest req) {
        ExpenseGroup g = access.lockGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        access.requireActive(g);
        Expense e = expenses.findInGroup(expenseId, groupId)
                .orElseThrow(() -> ApiException.notFound("Витрату не знайдено."));
        requireCanEdit(e, userId, me);
        if (req.expectedVersion() == null) {
            throw ApiException.fieldError("expectedVersion", "Вкажіть expectedVersion — версію, яку ви редагуєте.");
        }
        if (!Objects.equals(e.getVersion(), req.expectedVersion())) {
            throw ApiException.conflict("VERSION_CONFLICT",
                    "Витрату вже змінив інший учасник. Оновіть дані та повторіть зміну.");
        }
        validateDate(req.date());
        Map<UUID, User> before = access.usersById(collectUsers(e));
        Map<String, Object> old = snapshot(e, before);
        Category category = req.categoryId() == null ? null : categoryService.requireVisible(req.categoryId(), userId);
        List<SplitCalculator.Share> shares = computeShares(groupId, req);

        e.setDescription(req.description().trim());
        e.setAmount(Money.of(req.amount()));
        e.setExpenseDate(req.date());
        e.setPayerId(req.payerId());
        e.setCategoryId(category == null ? null : category.getId());
        e.setSplitType(req.splitType());
        // Оновлення часток «на місці» (щоб не порушити UNIQUE(expense_id, user_id))
        Map<UUID, ExpenseShare> existing = new HashMap<>();
        e.getShares().forEach(s -> existing.put(s.getUserId(), s));
        Set<UUID> keep = new HashSet<>();
        for (SplitCalculator.Share s : shares) {
            keep.add(s.userId());
            ExpenseShare cur = existing.get(s.userId());
            if (cur != null) {
                cur.setAmount(s.amount());
                cur.setPercent(s.percent());
                cur.setWeight(s.weight());
            } else {
                e.getShares().add(new ExpenseShare(e, s.userId(), s.amount(), s.percent(), s.weight()));
            }
        }
        e.getShares().removeIf(s -> !keep.contains(s.getUserId()));
        expenses.flush();
        Map<UUID, User> us = access.usersById(collectUsers(e));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", old);
        details.put("after", snapshot(e, us));
        audit.log(groupId, userId, "EXPENSE_UPDATED", "EXPENSE", e.getId(),
                "Змінено витрату «" + e.getDescription() + "»: " + old.get("amount") + " → " + e.getAmount() + " "
                        + e.getCurrency(), details);
        return single(e, userId, me.isAdmin());
    }

    @Transactional
    public void delete(UUID userId, UUID groupId, UUID expenseId, Long expectedVersion) {
        ExpenseGroup g = access.lockGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        access.requireActive(g);
        Expense e = expenses.findInGroup(expenseId, groupId)
                .orElseThrow(() -> ApiException.notFound("Витрату не знайдено."));
        requireCanEdit(e, userId, me);
        if (expectedVersion != null && !Objects.equals(e.getVersion(), expectedVersion)) {
            throw ApiException.conflict("VERSION_CONFLICT", "Витрату вже змінено. Оновіть дані перед видаленням.");
        }
        Map<UUID, User> us = access.usersById(collectUsers(e));
        audit.log(groupId, userId, "EXPENSE_DELETED", "EXPENSE", e.getId(),
                "Видалено витрату «" + e.getDescription() + "» на " + e.getAmount() + " " + e.getCurrency(),
                snapshot(e, us));
        expenses.delete(e);
    }

    // ------------------------------------------------------------------ допоміжне

    private void requireCanEdit(Expense e, UUID userId, GroupMember me) {
        if (!e.getOwnerId().equals(userId) && !me.isAdmin()) {
            throw ApiException.forbidden("GROUP_EXPENSE_EDIT_DENIED",
                    "Змінювати витрату може лише її автор або адміністратор групи.");
        }
    }

    private List<SplitCalculator.Share> computeShares(UUID groupId, GroupExpenseRequest req) {
        Money.requirePositive("amount", req.amount());
        Set<UUID> active = new HashSet<>();
        members.findByGroupIdOrderByJoinedAtAsc(groupId).stream().filter(GroupMember::isActive)
                .forEach(m -> active.add(m.getUserId()));
        if (!active.contains(req.payerId())) {
            throw ApiException.fieldError("payerId", "Платник має бути учасником групи.");
        }
        List<SplitCalculator.Participant> ps = new ArrayList<>();
        for (ParticipantRequest p : req.participants()) {
            if (!active.contains(p.userId())) {
                throw ApiException.fieldError("participants", "Усі учасники розподілу мають бути учасниками групи.");
            }
            ps.add(new SplitCalculator.Participant(p.userId(), p.amount(), p.percent(), p.weight()));
        }
        return SplitCalculator.split(req.amount(), SplitCalculator.SplitType.valueOf(req.splitType()), ps);
    }

    private GroupExpenseDto single(Expense e, UUID userId, boolean admin) {
        Map<UUID, User> us = access.usersById(collectUsers(e));
        return toDto(e, us, categoryMap(List.of(e)), userId, admin);
    }

    private Map<UUID, Category> categoryMap(List<Expense> list) {
        Set<UUID> ids = new HashSet<>();
        list.forEach(e -> { if (e.getCategoryId() != null) ids.add(e.getCategoryId()); });
        Map<UUID, Category> map = new HashMap<>();
        categories.findAllById(ids).forEach(c -> map.put(c.getId(), c));
        return map;
    }

    private static Set<UUID> collectUsers(Expense e) {
        Set<UUID> ids = new HashSet<>();
        ids.add(e.getPayerId());
        ids.add(e.getOwnerId());
        e.getShares().forEach(s -> ids.add(s.getUserId()));
        return ids;
    }

    private GroupExpenseDto toDto(Expense e, Map<UUID, User> us, Map<UUID, Category> cats, UUID me, boolean admin) {
        List<ShareDto> shares = e.getShares().stream()
                .map(s -> new ShareDto(s.getUserId(), GroupAccess.nameOf(us, s.getUserId()), s.getAmount(),
                        s.getPercent(), s.getWeight()))
                .toList();
        BigDecimal myShare = e.getShares().stream().filter(s -> s.getUserId().equals(me)).map(ExpenseShare::getAmount)
                .findFirst().orElse(Money.zero());
        Category c = e.getCategoryId() == null ? null : cats.get(e.getCategoryId());
        return new GroupExpenseDto(e.getId(), e.getGroupId(), e.getDescription(), e.getAmount(), e.getCurrency(),
                e.getExpenseDate(), e.getCategoryId(), CategoryRef.of(c), e.getPayerId(),
                GroupAccess.nameOf(us, e.getPayerId()), e.getSplitType(), shares, myShare, e.getOwnerId(),
                GroupAccess.nameOf(us, e.getOwnerId()), admin || e.getOwnerId().equals(me),
                e.getVersion() == null ? 0 : e.getVersion(), e.getCreatedAt(), e.getUpdatedAt());
    }

    private static Map<String, Object> snapshot(Expense e, Map<UUID, User> us) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("description", e.getDescription());
        m.put("amount", e.getAmount());
        m.put("currency", e.getCurrency());
        m.put("date", e.getExpenseDate().toString());
        m.put("payer", GroupAccess.nameOf(us, e.getPayerId()));
        m.put("splitType", e.getSplitType());
        List<Map<String, Object>> shares = new ArrayList<>();
        for (ExpenseShare s : e.getShares()) {
            shares.add(Map.of("user", GroupAccess.nameOf(us, s.getUserId()), "amount", s.getAmount()));
        }
        m.put("shares", shares);
        return m;
    }

    static String splitLabel(String type) {
        return switch (type == null ? "" : type) {
            case "EQUAL" -> "порівну";
            case "EXACT" -> "фіксовані суми";
            case "PERCENT" -> "у відсотках";
            case "SHARES" -> "за частками";
            default -> "розподіл";
        };
    }

    private static void validateDate(LocalDate date) {
        if (date.isAfter(LocalDate.now().plusDays(1))) {
            throw ApiException.fieldError("date", "Дата витрати не може бути в майбутньому.");
        }
        if (date.isBefore(LocalDate.of(2000, 1, 1))) {
            throw ApiException.fieldError("date", "Дата витрати занадто давня.");
        }
    }
}
