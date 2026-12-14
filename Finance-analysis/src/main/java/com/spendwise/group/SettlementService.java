package com.spendwise.group;

import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupEntities.Settlement;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.GroupRepositories.SettlementRepository;
import com.spendwise.group.SettlementCalculator.Balance;
import com.spendwise.mail.MailService;
import com.spendwise.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * FR-15, FR-16: рекомендовані перекази та підтвердження погашення боргу одержувачем.
 * CF-03: Pessimistic Locking — спершу блокується група, потім settlement; перехід PENDING → CONFIRMED
 * виконується не більше одного разу, повторне підтвердження повертає той самий результат.
 */
@Service
public class SettlementService {

    private final SettlementRepository settlements;
    private final GroupMemberRepository members;
    private final GroupAccess access;
    private final BalanceService balanceService;
    private final AuditService audit;
    private final MailService mail;

    public SettlementService(SettlementRepository settlements, GroupMemberRepository members, GroupAccess access,
                             BalanceService balanceService, AuditService audit, MailService mail) {
        this.settlements = settlements;
        this.members = members;
        this.access = access;
        this.balanceService = balanceService;
        this.audit = audit;
        this.mail = mail;
    }

    @Transactional(readOnly = true)
    public List<BalanceDto> balances(UUID userId, UUID groupId) {
        access.requireGroup(groupId);
        access.requireMember(groupId, userId);
        return balanceDtos(groupId);
    }

    List<BalanceDto> balanceDtos(UUID groupId) {
        Map<UUID, Balance> balances = balanceService.balances(groupId);
        Map<UUID, User> us = access.usersById(balances.keySet());
        Map<UUID, String> statuses = new HashMap<>();
        members.findByGroupIdOrderByJoinedAtAsc(groupId).forEach(m -> statuses.put(m.getUserId(), m.getStatus()));
        return balances.values().stream()
                .filter(b -> GroupMember.ACTIVE.equals(statuses.get(b.userId())) || b.net().signum() != 0
                        || b.paid().signum() != 0 || b.share().signum() != 0)
                .map(b -> new BalanceDto(b.userId(), GroupAccess.nameOf(us, b.userId()),
                        statuses.getOrDefault(b.userId(), GroupMember.LEFT), b.paid(), b.share(), b.sent(),
                        b.received(), b.net()))
                .sorted(Comparator.comparing(BalanceDto::balance).reversed())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TransferDto> suggested(UUID userId, UUID groupId) {
        ExpenseGroup g = access.requireGroup(groupId);
        access.requireMember(groupId, userId);
        return suggestedTransfers(g);
    }

    List<TransferDto> suggestedTransfers(ExpenseGroup g) {
        Map<UUID, Balance> balances = balanceService.balances(g.getId());
        List<SettlementCalculator.Transfer> plan = balanceService.plan(balances);
        Map<UUID, User> us = access.usersById(balances.keySet());
        List<Settlement> pending = settlements.findByGroup(g.getId()).stream()
                .filter(s -> Settlement.PENDING.equals(s.getStatus())).toList();
        List<TransferDto> out = new ArrayList<>();
        for (SettlementCalculator.Transfer t : plan) {
            UUID pendingId = pending.stream()
                    .filter(s -> s.getDebtorId().equals(t.fromUserId()) && s.getCreditorId().equals(t.toUserId()))
                    .map(Settlement::getId).findFirst().orElse(null);
            out.add(new TransferDto(t.fromUserId(), GroupAccess.nameOf(us, t.fromUserId()), t.toUserId(),
                    GroupAccess.nameOf(us, t.toUserId()), t.amount(), g.getBaseCurrency(), pendingId));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<SettlementDto> list(UUID userId, UUID groupId) {
        access.requireGroup(groupId);
        access.requireMember(groupId, userId);
        return toDtos(settlements.findByGroup(groupId), userId);
    }

    /**
     * Створення погашення. Якщо його фіксує боржник — статус PENDING (очікує підтвердження одержувача).
     * Якщо одержувач — одразу CONFIRMED (він підтверджує, що отримав кошти).
     */
    @Transactional
    public SettlementDto create(UUID userId, UUID groupId, SettlementRequest req) {
        ExpenseGroup g = access.lockGroup(groupId);
        access.requireMember(groupId, userId);
        if (req.debtorId().equals(req.creditorId())) {
            throw ApiException.fieldError("creditorId", "Боржник і отримувач мають бути різними учасниками.");
        }
        if (!userId.equals(req.debtorId()) && !userId.equals(req.creditorId())) {
            throw ApiException.forbidden("SETTLEMENT_PARTY_REQUIRED",
                    "Зафіксувати погашення може лише боржник або отримувач.");
        }
        requireParticipant(groupId, req.debtorId());
        requireParticipant(groupId, req.creditorId());
        Money.requirePositive("amount", req.amount());
        BigDecimal amount = Money.of(req.amount());
        checkAmount(groupId, req.debtorId(), req.creditorId(), amount);

        Settlement s = new Settlement();
        s.setGroupId(groupId);
        s.setDebtorId(req.debtorId());
        s.setCreditorId(req.creditorId());
        s.setAmount(amount);
        s.setCurrency(g.getBaseCurrency());
        s.setNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
        s.setCreatedBy(userId);
        boolean byCreditor = userId.equals(req.creditorId());
        if (byCreditor) {
            s.setStatus(Settlement.CONFIRMED);
            s.setResolvedAt(Instant.now());
            s.setResolvedBy(userId);
        }
        settlements.saveAndFlush(s);
        Map<UUID, User> us = access.usersById(List.of(s.getDebtorId(), s.getCreditorId()));
        String debtor = GroupAccess.nameOf(us, s.getDebtorId());
        String creditor = GroupAccess.nameOf(us, s.getCreditorId());
        if (byCreditor) {
            audit.log(groupId, userId, "SETTLEMENT_CONFIRMED", "SETTLEMENT", s.getId(),
                    creditor + " підтвердив(-ла) отримання " + amount + " " + s.getCurrency() + " від " + debtor,
                    null, "SETTLEMENT_CONFIRMED:" + s.getId());
        } else {
            audit.log(groupId, userId, "SETTLEMENT_CREATED", "SETTLEMENT", s.getId(),
                    debtor + " повідомив(-ла) про переказ " + amount + " " + s.getCurrency() + " для " + creditor
                            + " — очікує підтвердження", null);
            User c = us.get(s.getCreditorId());
            if (c != null) {
                mail.send(c.getEmail(), "Підтвердіть отримання коштів — SpendWise",
                        debtor + " повідомляє, що переказав(-ла) вам " + amount + " " + s.getCurrency()
                                + " у групі «" + g.getName() + "». Підтвердіть отримання, щоб баланс оновився.",
                        mail.link("/groups/" + groupId + "?tab=balances"), "Підтвердити отримання");
            }
        }
        return toDtos(List.of(s), userId).get(0);
    }

    @Transactional
    public SettlementDto confirm(UUID userId, UUID groupId, UUID settlementId) {
        access.lockGroup(groupId);                                       // 1. lock group
        access.requireMember(groupId, userId);
        Settlement s = settlements.findForUpdate(settlementId, groupId)  // 2. lock settlement
                .orElseThrow(() -> ApiException.notFound("Погашення не знайдено."));
        if (!userId.equals(s.getCreditorId())) {
            throw ApiException.forbidden("ONLY_CREDITOR_CAN_CONFIRM", "Підтвердити погашення може лише його отримувач.");
        }
        if (Settlement.CONFIRMED.equals(s.getStatus())) {
            return toDtos(List.of(s), userId).get(0);                    // ідемпотентний повтор
        }
        if (!Settlement.PENDING.equals(s.getStatus())) {
            throw ApiException.conflict("SETTLEMENT_STATE_CONFLICT", "Погашення вже " + statusLabel(s.getStatus()) + ".");
        }
        checkAmount(groupId, s.getDebtorId(), s.getCreditorId(), s.getAmount());
        s.setStatus(Settlement.CONFIRMED);
        s.setResolvedAt(Instant.now());
        s.setResolvedBy(userId);
        Map<UUID, User> us = access.usersById(List.of(s.getDebtorId(), s.getCreditorId()));
        audit.log(groupId, userId, "SETTLEMENT_CONFIRMED", "SETTLEMENT", s.getId(),
                GroupAccess.nameOf(us, s.getCreditorId()) + " підтвердив(-ла) отримання " + s.getAmount() + " "
                        + s.getCurrency() + " від " + GroupAccess.nameOf(us, s.getDebtorId()),
                null, "SETTLEMENT_CONFIRMED:" + s.getId());
        return toDtos(List.of(s), userId).get(0);
    }

    @Transactional
    public SettlementDto reject(UUID userId, UUID groupId, UUID settlementId) {
        return resolve(userId, groupId, settlementId, false);
    }

    @Transactional
    public SettlementDto cancel(UUID userId, UUID groupId, UUID settlementId) {
        return resolve(userId, groupId, settlementId, true);
    }

    private SettlementDto resolve(UUID userId, UUID groupId, UUID settlementId, boolean cancelByDebtor) {
        access.lockGroup(groupId);
        access.requireMember(groupId, userId);
        Settlement s = settlements.findForUpdate(settlementId, groupId)
                .orElseThrow(() -> ApiException.notFound("Погашення не знайдено."));
        UUID required = cancelByDebtor ? s.getDebtorId() : s.getCreditorId();
        if (!userId.equals(required)) {
            throw ApiException.forbidden(cancelByDebtor ? "ONLY_DEBTOR_CAN_CANCEL" : "ONLY_CREDITOR_CAN_REJECT",
                    cancelByDebtor ? "Скасувати погашення може лише боржник." : "Відхилити погашення може лише отримувач.");
        }
        String target = cancelByDebtor ? Settlement.CANCELLED : Settlement.REJECTED;
        if (target.equals(s.getStatus())) return toDtos(List.of(s), userId).get(0);
        if (!Settlement.PENDING.equals(s.getStatus())) {
            throw ApiException.conflict("SETTLEMENT_STATE_CONFLICT", "Погашення вже " + statusLabel(s.getStatus()) + ".");
        }
        s.setStatus(target);
        s.setResolvedAt(Instant.now());
        s.setResolvedBy(userId);
        Map<UUID, User> us = access.usersById(List.of(s.getDebtorId(), s.getCreditorId()));
        audit.log(groupId, userId, cancelByDebtor ? "SETTLEMENT_CANCELLED" : "SETTLEMENT_REJECTED", "SETTLEMENT",
                s.getId(), (cancelByDebtor ? GroupAccess.nameOf(us, s.getDebtorId()) + " скасував(-ла) погашення "
                        : GroupAccess.nameOf(us, s.getCreditorId()) + " відхилив(-ла) погашення ")
                        + s.getAmount() + " " + s.getCurrency(), null);
        return toDtos(List.of(s), userId).get(0);
    }

    /** Сума погашення не може перевищувати поточний борг боржника та вимогу отримувача. */
    private void checkAmount(UUID groupId, UUID debtorId, UUID creditorId, BigDecimal amount) {
        Map<UUID, Balance> balances = balanceService.balances(groupId);
        BigDecimal debt = Optional.ofNullable(balances.get(debtorId)).map(Balance::net).orElse(Money.zero()).negate();
        BigDecimal credit = Optional.ofNullable(balances.get(creditorId)).map(Balance::net).orElse(Money.zero());
        if (debt.signum() <= 0) {
            throw ApiException.unprocessable("NOTHING_TO_SETTLE", "У боржника немає непогашеного боргу в цій групі.");
        }
        if (credit.signum() <= 0) {
            throw ApiException.unprocessable("NOTHING_TO_SETTLE", "Отримувачу ніхто не винен у цій групі.");
        }
        BigDecimal max = debt.min(credit);
        if (amount.compareTo(max) > 0) {
            throw ApiException.unprocessable("SETTLEMENT_AMOUNT_EXCEEDS_DEBT",
                    "Сума перевищує допустимий залишок боргу (максимум " + max + ").");
        }
    }

    private void requireParticipant(UUID groupId, UUID userId) {
        members.findByGroupIdAndUserId(groupId, userId)
                .orElseThrow(() -> ApiException.fieldError("participants", "Учасника не знайдено в групі."));
    }

    List<SettlementDto> toDtos(List<Settlement> list, UUID me) {
        Set<UUID> ids = new HashSet<>();
        list.forEach(s -> {
            ids.add(s.getDebtorId());
            ids.add(s.getCreditorId());
            if (s.getResolvedBy() != null) ids.add(s.getResolvedBy());
        });
        Map<UUID, User> us = access.usersById(ids);
        return list.stream().map(s -> new SettlementDto(s.getId(), s.getGroupId(), s.getDebtorId(),
                GroupAccess.nameOf(us, s.getDebtorId()), s.getCreditorId(), GroupAccess.nameOf(us, s.getCreditorId()),
                s.getAmount(), s.getCurrency(), s.getStatus(), s.getNote(), s.getCreatedBy(), s.getCreatedAt(),
                s.getResolvedAt(), s.getResolvedBy() == null ? null : GroupAccess.nameOf(us, s.getResolvedBy()),
                Settlement.PENDING.equals(s.getStatus()) && me.equals(s.getCreditorId()),
                Settlement.PENDING.equals(s.getStatus()) && me.equals(s.getDebtorId()))).toList();
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case Settlement.CONFIRMED -> "підтверджене";
            case Settlement.REJECTED -> "відхилене";
            case Settlement.CANCELLED -> "скасоване";
            default -> "в іншому стані";
        };
    }
}
