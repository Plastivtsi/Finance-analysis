package com.spendwise.group;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryRepository;
import com.spendwise.common.Money;
import com.spendwise.expense.Expense;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.expense.ExpenseShare;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupEntities.AuditEntry;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.AuditRepository;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.GroupRepositories.SettlementRepository;
import com.spendwise.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** FR-17: групова статистика та історія; FR-22: журнал; підсумковий звіт (Activity Diagram 7.4). */
@Service
public class GroupStatsService {

    private final ExpenseRepository expenses;
    private final CategoryRepository categories;
    private final GroupMemberRepository members;
    private final SettlementRepository settlements;
    private final AuditRepository auditRepository;
    private final GroupAccess access;
    private final GroupService groupService;
    private final SettlementService settlementService;

    public GroupStatsService(ExpenseRepository expenses, CategoryRepository categories, GroupMemberRepository members,
                             SettlementRepository settlements, AuditRepository auditRepository, GroupAccess access,
                             GroupService groupService, SettlementService settlementService) {
        this.expenses = expenses;
        this.categories = categories;
        this.members = members;
        this.settlements = settlements;
        this.auditRepository = auditRepository;
        this.access = access;
        this.groupService = groupService;
        this.settlementService = settlementService;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GroupStatsDto stats(UUID userId, UUID groupId) {
        ExpenseGroup g = access.requireGroup(groupId);
        access.requireMember(groupId, userId);
        return compute(g);
    }

    GroupStatsDto compute(ExpenseGroup g) {
        List<Expense> list = expenses.findByGroup(g.getId());
        BigDecimal total = Money.zero();
        Map<UUID, BigDecimal> byCat = new HashMap<>();
        Map<UUID, Long> countByCat = new HashMap<>();
        Map<UUID, BigDecimal> paid = new HashMap<>();
        Map<UUID, BigDecimal> share = new HashMap<>();
        LocalDate first = null, last = null;
        for (Expense e : list) {
            total = total.add(e.getAmount());
            UUID key = e.getCategoryId() == null ? new UUID(0, 0) : e.getCategoryId();
            byCat.merge(key, e.getAmount(), BigDecimal::add);
            countByCat.merge(key, 1L, Long::sum);
            paid.merge(e.getPayerId(), e.getAmount(), BigDecimal::add);
            for (ExpenseShare s : e.getShares()) share.merge(s.getUserId(), s.getAmount(), BigDecimal::add);
            if (first == null || e.getExpenseDate().isBefore(first)) first = e.getExpenseDate();
            if (last == null || e.getExpenseDate().isAfter(last)) last = e.getExpenseDate();
        }
        Map<UUID, Category> cats = new HashMap<>();
        categories.findAllById(byCat.keySet()).forEach(c -> cats.put(c.getId(), c));
        List<NamedAmount> categoryStats = new ArrayList<>();
        for (Map.Entry<UUID, BigDecimal> e : byCat.entrySet()) {
            Category c = cats.get(e.getKey());
            categoryStats.add(new NamedAmount(c == null ? null : c.getId(), c == null ? "Без категорії" : c.getName(),
                    c == null ? "#94A3B8" : c.getColor(), c == null ? "circle-help" : c.getIcon(), Money.of(e.getValue()),
                    countByCat.get(e.getKey()), pct(e.getValue(), total)));
        }
        categoryStats.sort(Comparator.comparing(NamedAmount::amount).reversed());

        Set<UUID> userIds = new LinkedHashSet<>();
        members.findByGroupIdOrderByJoinedAtAsc(g.getId()).forEach(m -> userIds.add(m.getUserId()));
        Map<UUID, User> us = access.usersById(userIds);
        List<MemberStat> memberStats = new ArrayList<>();
        for (UUID u : userIds) {
            memberStats.add(new MemberStat(u, GroupAccess.nameOf(us, u), Money.of(paid.getOrDefault(u, Money.zero())),
                    Money.of(share.getOrDefault(u, Money.zero()))));
        }

        List<PeriodAmount> timeline = new ArrayList<>();
        if (first != null) {
            boolean daily = ChronoUnit.DAYS.between(first, last) <= 62;
            TreeMap<String, BigDecimal> buckets = new TreeMap<>();
            if (daily) {
                for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) buckets.put(d.toString(), Money.zero());
            } else {
                for (YearMonth m = YearMonth.from(first); !m.isAfter(YearMonth.from(last)); m = m.plusMonths(1)) {
                    buckets.put(m.toString(), Money.zero());
                }
            }
            for (Expense e : list) {
                String key = daily ? e.getExpenseDate().toString() : YearMonth.from(e.getExpenseDate()).toString();
                buckets.merge(key, e.getAmount(), BigDecimal::add);
            }
            buckets.forEach((k, v) -> timeline.add(new PeriodAmount(k, Money.of(v))));
        }
        BigDecimal avg = list.isEmpty() ? Money.zero()
                : total.divide(BigDecimal.valueOf(list.size()), 2, RoundingMode.HALF_UP);
        return new GroupStatsDto(g.getBaseCurrency(), Money.of(total), list.size(), avg, categoryStats, memberStats,
                timeline, first, last);
    }

    @Transactional(readOnly = true)
    public List<AuditDto> audit(UUID userId, UUID groupId) {
        access.requireGroup(groupId);
        access.requireMember(groupId, userId);
        List<AuditEntry> entries = auditRepository.findByGroup(groupId);
        Set<UUID> ids = new HashSet<>();
        entries.forEach(a -> { if (a.getActorId() != null) ids.add(a.getActorId()); });
        Map<UUID, User> us = access.usersById(ids);
        return entries.stream().map(a -> new AuditDto(a.getId(), a.getAction(), a.getEntityType(), a.getEntityId(),
                a.getSummary(), a.getActorId(), a.getActorId() == null ? "Система" : GroupAccess.nameOf(us, a.getActorId()),
                a.getCreatedAt(), a.getDetails())).toList();
    }

    /** Підсумковий звіт: баланси, перекази, погашення та статистика в одному узгодженому знімку (CF-04). */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GroupReportDto report(UUID userId, UUID groupId) {
        ExpenseGroup g = access.requireGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        List<BalanceDto> balances = settlementService.balanceDtos(groupId);
        List<TransferDto> transfers = settlementService.suggestedTransfers(g);
        BigDecimal outstanding = transfers.stream().map(TransferDto::amount).reduce(Money.zero(), BigDecimal::add);
        return new GroupReportDto(groupService.summary(g, userId, me), balances, transfers,
                settlementService.toDtos(settlements.findByGroup(groupId), userId), transfers.isEmpty(),
                outstanding, compute(g));
    }

    private static double pct(BigDecimal part, BigDecimal total) {
        if (total.signum() == 0) return 0;
        return part.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP).doubleValue();
    }
}
