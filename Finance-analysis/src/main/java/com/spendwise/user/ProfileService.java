package com.spendwise.user;

import com.spendwise.auth.AuthDtos.*;
import com.spendwise.auth.AuthService;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.group.BalanceService;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.GroupRepositories.GroupRepository;
import com.spendwise.ml.MlEntities.MlFeedbackRepository;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** FR-03: профіль, зміна пароля, згода на ML, видалення акаунта з анонімізацією. */
@Service
public class ProfileService {

    public record ProfileStats(long personalExpenses, long groups, long customCategories) {}

    public record ProfileDto(UserDto user, ProfileStats stats) {}

    private final UserRepository users;
    private final AuthService auth;
    private final ExpenseRepository expenses;
    private final GroupMemberRepository members;
    private final GroupRepository groups;
    private final BalanceService balances;
    private final MlFeedbackRepository feedback;
    private final EntityManager em;

    public ProfileService(UserRepository users, AuthService auth, ExpenseRepository expenses,
                          GroupMemberRepository members, GroupRepository groups, BalanceService balances,
                          MlFeedbackRepository feedback, EntityManager em) {
        this.users = users;
        this.auth = auth;
        this.expenses = expenses;
        this.members = members;
        this.groups = groups;
        this.balances = balances;
        this.feedback = feedback;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public ProfileDto get(UUID userId) {
        User u = require(userId);
        long personal = em.createQuery("select count(e) from Expense e where e.ownerId = :u and e.groupId is null", Long.class)
                .setParameter("u", userId).getSingleResult();
        long cats = em.createQuery("select count(c) from Category c where c.ownerId = :u", Long.class)
                .setParameter("u", userId).getSingleResult();
        return new ProfileDto(UserDto.of(u), new ProfileStats(personal, members.findActiveByUser(userId).size(), cats));
    }

    @Transactional
    public UserDto update(UUID userId, UpdateProfileRequest req) {
        User u = require(userId);
        if (req.displayName() != null) {
            String name = req.displayName().trim();
            if (name.isEmpty()) throw ApiException.fieldError("displayName", "Ім’я не може бути порожнім.");
            u.setDisplayName(name);
        }
        if (req.preferredCurrency() != null) u.setPreferredCurrency(Money.normalizeCurrency(req.preferredCurrency()));
        if (req.mlConsent() != null) {
            u.setMlConsent(req.mlConsent());
            // Відкликання згоди — видаляємо вже збережені виправлення (розділ 9 SRS, принцип мінімізації даних).
            if (!req.mlConsent()) feedback.deleteByUserId(userId);
        }
        return UserDto.of(u);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest req) {
        auth.changePassword(userId, req);
        auth.logoutEverywhere(userId);
    }

    /**
     * Видалення акаунта. Групові витрати та погашення залишаються в історії груп (їх не можна змінити без
     * порушення балансів інших учасників), тому персональні дані користувача анонімізуються, а особисті дані
     * видаляються повністю. Видалення неможливе, поки в групах є незакриті борги.
     */
    @Transactional
    public void delete(UUID userId, String password) {
        User u = require(userId);
        if (!auth.passwordMatches(u, password)) {
            throw ApiException.fieldError("password", "Пароль невірний.");
        }
        List<GroupMember> memberships = members.findActiveByUser(userId);
        List<String> blocking = new ArrayList<>();
        for (GroupMember m : memberships) {
            // Блокування групи (CF-03): баланс не зміниться, поки ми видаляємо учасника.
            ExpenseGroup g = groups.findByIdForUpdate(m.getGroupId()).orElse(null);
            if (g == null) continue;
            BigDecimal net = balances.netOf(g.getId(), userId);
            if (net.signum() != 0) blocking.add(g.getName() + " (" + net.toPlainString() + " " + g.getBaseCurrency() + ")");
        }
        if (!blocking.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_HAS_OPEN_BALANCES", "Є непогашені борги",
                    "Спершу погасіть борги або отримайте повернення в групах: " + String.join(", ", blocking) + ".",
                    null, null);
        }
        Instant now = Instant.now();
        em.createQuery("update Settlement s set s.status = 'CANCELLED', s.resolvedAt = :now, s.resolvedBy = :u, "
                        + "s.version = s.version + 1 where s.status = 'PENDING' and (s.debtorId = :u or s.creditorId = :u)")
                .setParameter("now", now).setParameter("u", userId).executeUpdate();
        for (GroupMember m : memberships) {
            ExpenseGroup g = groups.findById(m.getGroupId()).orElse(null);
            if (g != null && m.isAdmin() && members.countActiveAdmins(g.getId()) == 1) {
                members.findByGroupIdOrderByJoinedAtAsc(g.getId()).stream()
                        .filter(o -> o.isActive() && !o.getUserId().equals(userId))
                        .findFirst().ifPresent(o -> o.setRole(GroupMember.ADMIN));
            }
            m.setStatus(GroupMember.LEFT);
        }
        em.createQuery("update GroupInvitation i set i.status = 'REVOKED' where i.status = 'PENDING' "
                        + "and (i.invitedUserId = :u or lower(i.email) = lower(:email))")
                .setParameter("u", userId).setParameter("email", u.getEmail()).executeUpdate();
        expenses.deleteAllPersonal(userId);
        em.createQuery("delete from CategoryBudget b where b.userId = :u")
                .setParameter("u", userId).executeUpdate();
        feedback.deleteByUserId(userId);
        em.createQuery("delete from EmailToken t where t.userId = :u").setParameter("u", userId).executeUpdate();
        auth.logoutEverywhere(userId);

        u.setStatus(User.STATUS_DELETED);
        u.setEmail("deleted-" + userId + "@deleted.spendwise.local");
        u.setDisplayName("Видалений користувач");
        u.setPasswordHash("!deleted");
        u.setMlConsent(false);
        u.setMonthlyBudget(null);
        u.setEmailVerified(false);
    }

    private User require(UUID userId) {
        return users.findById(userId).filter(User::isActive)
                .orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
    }
}
