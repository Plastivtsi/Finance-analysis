package com.spendwise.group;

import com.spendwise.auth.AuthService;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.common.Tokens;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupEntities.*;
import com.spendwise.group.GroupRepositories.*;
import com.spendwise.group.SettlementCalculator.Balance;
import com.spendwise.mail.MailService;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** FR-10, FR-11, FR-21: групи, учасники, запрошення, завершення групи. */
@Service
public class GroupService {

    private static final Duration INVITE_TTL = Duration.ofDays(14);

    private final GroupRepository groups;
    private final GroupMemberRepository members;
    private final InvitationRepository invitations;
    private final SettlementRepository settlements;
    private final UserRepository users;
    private final GroupAccess access;
    private final BalanceService balanceService;
    private final AuditService audit;
    private final MailService mail;
    private final EntityManager em;

    public GroupService(GroupRepository groups, GroupMemberRepository members, InvitationRepository invitations,
                        SettlementRepository settlements, UserRepository users, GroupAccess access,
                        BalanceService balanceService, AuditService audit, MailService mail, EntityManager em) {
        this.groups = groups;
        this.members = members;
        this.invitations = invitations;
        this.settlements = settlements;
        this.users = users;
        this.access = access;
        this.balanceService = balanceService;
        this.audit = audit;
        this.mail = mail;
        this.em = em;
    }

    // ------------------------------------------------------------------ групи

    @Transactional
    public GroupDetailDto create(UUID userId, CreateGroupRequest req) {
        ExpenseGroup g = new ExpenseGroup();
        g.setName(req.name().trim());
        g.setDescription(req.description() == null || req.description().isBlank() ? null : req.description().trim());
        g.setKind(req.kind() == null ? "TRIP" : req.kind());
        g.setBaseCurrency(Money.normalizeCurrency(req.baseCurrency()));
        g.setCreatedBy(userId);
        groups.saveAndFlush(g);
        members.save(new GroupMember(g.getId(), userId, GroupMember.ADMIN));
        audit.log(g.getId(), userId, "GROUP_CREATED", "GROUP", g.getId(), "Створено групу «" + g.getName() + "»", null);
        members.flush();
        return detail(userId, g.getId());
    }

    @Transactional(readOnly = true)
    public List<GroupSummaryDto> listForUser(UUID userId) {
        List<GroupSummaryDto> out = new ArrayList<>();
        for (ExpenseGroup g : groups.findForUser(userId)) {
            Optional<GroupMember> m = members.findByGroupIdAndUserId(g.getId(), userId);
            if (m.isEmpty() || !m.get().isActive()) continue;
            out.add(summary(g, userId, m.get()));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public GroupDetailDto detail(UUID userId, UUID groupId) {
        ExpenseGroup g = access.requireGroup(groupId);
        GroupMember me = access.requireMember(groupId, userId);
        Map<UUID, Balance> balances = balanceService.balances(groupId);
        List<GroupMember> all = members.findByGroupIdOrderByJoinedAtAsc(groupId);
        Map<UUID, User> us = access.usersById(all.stream().map(GroupMember::getUserId).toList());
        List<MemberDto> dtos = new ArrayList<>();
        for (GroupMember m : all) {
            Balance b = balances.get(m.getUserId());
            User u = us.get(m.getUserId());
            dtos.add(new MemberDto(m.getUserId(), GroupAccess.nameOf(us, m.getUserId()),
                    u == null ? null : u.getEmail(), m.getRole(), m.getStatus(), m.getJoinedAt(),
                    b == null ? Money.zero() : b.paid(), b == null ? Money.zero() : b.share(),
                    b == null ? Money.zero() : b.net()));
        }
        String closedBy = g.getClosedBy() == null ? null : GroupAccess.nameOf(access.usersById(List.of(g.getClosedBy())), g.getClosedBy());
        return new GroupDetailDto(summary(g, userId, me), dtos, me.isAdmin(), closedBy);
    }

    GroupSummaryDto summary(ExpenseGroup g, UUID userId, GroupMember me) {
        Map<UUID, Balance> balances = balanceService.balances(g.getId());
        Balance mine = balances.get(userId);
        Object[] totals = em.createQuery("select coalesce(sum(e.amount), 0), count(e) from Expense e where e.groupId = :g",
                Object[].class).setParameter("g", g.getId()).getSingleResult();
        long pendingForMe = em.createQuery("select count(s) from Settlement s where s.groupId = :g and s.status = 'PENDING' "
                + "and s.creditorId = :u", Long.class).setParameter("g", g.getId()).setParameter("u", userId).getSingleResult();
        List<GroupMember> active = members.findByGroupIdOrderByJoinedAtAsc(g.getId()).stream()
                .filter(GroupMember::isActive).toList();
        Map<UUID, User> us = access.usersById(active.stream().map(GroupMember::getUserId).toList());
        List<String> names = active.stream().map(m -> GroupAccess.nameOf(us, m.getUserId())).toList();
        return new GroupSummaryDto(g.getId(), g.getName(), g.getDescription(), g.getKind(), g.getBaseCurrency(),
                g.getStatus(), me.getRole(), active.size(), mine == null ? Money.zero() : mine.net(),
                Money.of((BigDecimal) totals[0]), (Long) totals[1], pendingForMe, g.getCreatedAt(), g.getClosedAt(),
                names);
    }

    @Transactional
    public GroupDetailDto update(UUID userId, UUID groupId, UpdateGroupRequest req) {
        ExpenseGroup g = access.lockGroup(groupId);
        access.requireAdmin(groupId, userId);
        List<String> changes = new ArrayList<>();
        if (req.name() != null && !req.name().isBlank() && !req.name().trim().equals(g.getName())) {
            changes.add("назва: «" + g.getName() + "» → «" + req.name().trim() + "»");
            g.setName(req.name().trim());
        }
        if (req.description() != null) g.setDescription(req.description().isBlank() ? null : req.description().trim());
        if (req.kind() != null) g.setKind(req.kind());
        audit.log(groupId, userId, "GROUP_UPDATED", "GROUP", groupId,
                "Оновлено дані групи" + (changes.isEmpty() ? "" : " (" + String.join(", ", changes) + ")"), null);
        return detail(userId, groupId);
    }

    /** FR-21: завершення групи. Непогашені борги зберігаються, нові витрати блокуються (TC-08). */
    @Transactional
    public GroupDetailDto close(UUID userId, UUID groupId) {
        ExpenseGroup g = access.lockGroup(groupId);
        access.requireAdmin(groupId, userId);
        if (!g.isActive()) {
            return detail(userId, groupId);
        }
        g.setStatus(ExpenseGroup.CLOSED);
        g.setClosedAt(Instant.now());
        g.setClosedBy(userId);
        Map<UUID, Balance> balances = balanceService.balances(groupId);
        long debtors = balances.values().stream().filter(b -> b.net().signum() < 0).count();
        audit.log(groupId, userId, "GROUP_CLOSED", "GROUP", groupId,
                "Групу завершено" + (debtors > 0 ? "; непогашених боргів: " + debtors : "; усі борги погашено"), null);
        Map<UUID, User> us = access.usersById(balances.keySet());
        for (GroupMember m : members.findByGroupIdOrderByJoinedAtAsc(groupId)) {
            if (!m.isActive() || m.getUserId().equals(userId)) continue;
            User u = us.get(m.getUserId());
            if (u == null) continue;
            Balance b = balances.get(m.getUserId());
            String bal = b == null || b.net().signum() == 0 ? "Ваш баланс у групі нульовий."
                    : b.net().signum() > 0 ? "Вам мають повернути " + b.net() + " " + g.getBaseCurrency() + "."
                    : "Ваш борг: " + b.net().negate() + " " + g.getBaseCurrency() + ".";
            mail.send(u.getEmail(), "Групу «" + g.getName() + "» завершено — SpendWise",
                    "Адміністратор завершив групу «" + g.getName() + "». Нові витрати додати вже не можна, "
                            + "але погашення боргів залишається доступним.\n" + bal,
                    mail.link("/groups/" + groupId), "Переглянути підсумки");
        }
        return detail(userId, groupId);
    }

    // ------------------------------------------------------------------ учасники

    @Transactional
    public void removeMember(UUID actorId, UUID groupId, UUID userId) {
        ExpenseGroup g = access.lockGroup(groupId);
        boolean self = actorId.equals(userId);
        if (!self) access.requireAdmin(groupId, actorId); else access.requireMember(groupId, actorId);
        GroupMember m = members.findByGroupIdAndUserId(groupId, userId).filter(GroupMember::isActive)
                .orElseThrow(() -> ApiException.notFound("Учасника не знайдено."));
        BigDecimal net = balanceService.netOf(groupId, userId);
        if (net.signum() != 0) {
            throw ApiException.conflict("MEMBER_HAS_BALANCE", (self ? "Ви не можете вийти" : "Не можна видалити учасника")
                    + ": баланс у групі ненульовий (" + net + " " + g.getBaseCurrency() + "). Спершу погасіть борги.");
        }
        if (m.isAdmin() && members.countActiveAdmins(groupId) <= 1 && members.countActive(groupId) > 1) {
            throw ApiException.conflict("LAST_ADMIN", "Призначте іншого адміністратора перед виходом з групи.");
        }
        m.setStatus(GroupMember.LEFT);
        String name = GroupAccess.nameOf(access.usersById(List.of(userId)), userId);
        audit.log(groupId, actorId, self ? "MEMBER_LEFT" : "MEMBER_REMOVED", "MEMBER", userId,
                self ? name + " вийшов(-ла) з групи" : "Учасника " + name + " видалено з групи", null);
    }

    @Transactional
    public void changeRole(UUID actorId, UUID groupId, UUID userId, String role) {
        access.lockGroup(groupId);
        access.requireAdmin(groupId, actorId);
        if (!GroupMember.ADMIN.equals(role) && !GroupMember.MEMBER.equals(role)) {
            throw ApiException.fieldError("role", "Роль: ADMIN або MEMBER.");
        }
        GroupMember m = members.findByGroupIdAndUserId(groupId, userId).filter(GroupMember::isActive)
                .orElseThrow(() -> ApiException.notFound("Учасника не знайдено."));
        if (GroupMember.MEMBER.equals(role) && m.isAdmin() && members.countActiveAdmins(groupId) <= 1) {
            throw ApiException.conflict("LAST_ADMIN", "У групі має залишитися хоча б один адміністратор.");
        }
        m.setRole(role);
        String name = GroupAccess.nameOf(access.usersById(List.of(userId)), userId);
        audit.log(groupId, actorId, "MEMBER_ROLE_CHANGED", "MEMBER", userId,
                name + (GroupMember.ADMIN.equals(role) ? " тепер адміністратор" : " тепер звичайний учасник"), null);
    }

    // ------------------------------------------------------------------ запрошення (FR-11)

    @Transactional
    public InvitationDto invite(UUID actorId, UUID groupId, String rawEmail) {
        ExpenseGroup g = access.lockGroup(groupId);
        access.requireAdmin(groupId, actorId);
        access.requireActive(g);
        String email = AuthService.normalizeEmail(rawEmail);
        Optional<User> invitee = users.findByEmail(email);
        if (invitee.isPresent()) {
            Optional<GroupMember> existing = members.findByGroupIdAndUserId(groupId, invitee.get().getId());
            if (existing.isPresent() && existing.get().isActive()) {
                throw ApiException.conflict("ALREADY_MEMBER", "Цей користувач уже є учасником групи.");
            }
        }
        String token = Tokens.randomToken();
        GroupInvitation inv = invitations.findPendingForGroupAndEmail(groupId, email).stream().findFirst().orElse(null);
        if (inv == null) {
            inv = new GroupInvitation(groupId, email, invitee.map(User::getId).orElse(null), actorId,
                    Tokens.sha256(token), Instant.now().plus(INVITE_TTL));
            invitations.save(inv);
            audit.log(groupId, actorId, "MEMBER_INVITED", "INVITATION", null, "Надіслано запрошення на " + email, null);
        } else {
            inv.setTokenHash(Tokens.sha256(token));
            inv.setExpiresAt(Instant.now().plus(INVITE_TTL));
        }
        String inviter = GroupAccess.nameOf(access.usersById(List.of(actorId)), actorId);
        String url = mail.link("/invite/" + token);
        mail.send(email, inviter + " запрошує вас до групи «" + g.getName() + "» — SpendWise",
                inviter + " запрошує вас приєднатися до групи «" + g.getName() + "» у SpendWise, щоб разом вести "
                        + "облік спільних витрат і розрахунків. Запрошення дійсне 14 днів.",
                url, "Прийняти запрошення");
        invitations.flush();
        return toDto(inv, g, Map.of(actorId, users.findById(actorId).orElseThrow()), url);
    }

    @Transactional(readOnly = true)
    public List<InvitationDto> groupInvitations(UUID actorId, UUID groupId) {
        ExpenseGroup g = access.requireGroup(groupId);
        access.requireAdmin(groupId, actorId);
        List<GroupInvitation> list = invitations.findByGroupIdOrderByCreatedAtDesc(groupId);
        Map<UUID, User> us = access.usersById(list.stream().map(GroupInvitation::getInvitedBy).toList());
        return list.stream().map(i -> toDto(i, g, us, null)).toList();
    }

    @Transactional
    public void revoke(UUID actorId, UUID groupId, UUID invitationId) {
        access.requireAdmin(groupId, actorId);
        GroupInvitation inv = invitations.findById(invitationId).filter(i -> i.getGroupId().equals(groupId))
                .orElseThrow(() -> ApiException.notFound("Запрошення не знайдено."));
        if (!GroupInvitation.PENDING.equals(inv.getStatus())) {
            throw ApiException.conflict("INVITATION_NOT_PENDING", "Запрошення вже не активне.");
        }
        inv.setStatus(GroupInvitation.REVOKED);
        inv.setRespondedAt(Instant.now());
        audit.log(groupId, actorId, "INVITATION_REVOKED", "INVITATION", inv.getId(),
                "Скасовано запрошення для " + inv.getEmail(), null);
    }

    @Transactional(readOnly = true)
    public List<InvitationDto> myInvitations(UUID userId) {
        User u = users.findById(userId).orElseThrow();
        Instant now = Instant.now();
        List<GroupInvitation> list = invitations.findPendingForEmail(u.getEmail()).stream()
                .filter(i -> i.isPending(now)).toList();
        Map<UUID, User> us = access.usersById(list.stream().map(GroupInvitation::getInvitedBy).toList());
        List<InvitationDto> out = new ArrayList<>();
        for (GroupInvitation i : list) {
            groups.findById(i.getGroupId()).filter(ExpenseGroup::isActive)
                    .ifPresent(g -> out.add(toDto(i, g, us, null)));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public InvitationPreview preview(String token) {
        GroupInvitation inv = invitations.findByTokenHash(Tokens.sha256(token))
                .orElseThrow(() -> ApiException.notFound("Запрошення не знайдено або воно недійсне."));
        ExpenseGroup g = access.requireGroup(inv.getGroupId());
        String inviter = GroupAccess.nameOf(access.usersById(List.of(inv.getInvitedBy())), inv.getInvitedBy());
        return new InvitationPreview(g.getName(), g.getKind(), g.getBaseCurrency(), inviter,
                members.countActive(g.getId()), maskEmail(inv.getEmail()), inv.getStatus(),
                !inv.getExpiresAt().isAfter(Instant.now()));
    }

    @Transactional
    public GroupDetailDto acceptByToken(UUID userId, String token) {
        GroupInvitation inv = invitations.findByTokenHash(Tokens.sha256(token))
                .orElseThrow(() -> ApiException.notFound("Запрошення не знайдено або воно недійсне."));
        return accept(userId, inv);
    }

    @Transactional
    public GroupDetailDto acceptById(UUID userId, UUID invitationId) {
        User u = users.findById(userId).orElseThrow();
        GroupInvitation inv = invitations.findById(invitationId)
                .filter(i -> i.getEmail().equalsIgnoreCase(u.getEmail()))
                .orElseThrow(() -> ApiException.notFound("Запрошення не знайдено."));
        return accept(userId, inv);
    }

    private GroupDetailDto accept(UUID userId, GroupInvitation inv) {
        ExpenseGroup g = access.lockGroup(inv.getGroupId());
        Optional<GroupMember> existing = members.findByGroupIdAndUserId(g.getId(), userId);
        if (existing.isPresent() && existing.get().isActive()) {
            if (GroupInvitation.PENDING.equals(inv.getStatus())) {
                inv.setStatus(GroupInvitation.ACCEPTED);
                inv.setRespondedAt(Instant.now());
            }
            return detail(userId, g.getId());
        }
        if (!inv.isPending(Instant.now())) {
            throw ApiException.conflict("INVITATION_NOT_PENDING", "Запрошення вже використане, скасоване або прострочене.");
        }
        access.requireActive(g);
        if (existing.isPresent()) {
            existing.get().setStatus(GroupMember.ACTIVE);
            existing.get().setRole(GroupMember.MEMBER);
            existing.get().setJoinedAt(Instant.now());
        } else {
            members.save(new GroupMember(g.getId(), userId, GroupMember.MEMBER));
        }
        inv.setStatus(GroupInvitation.ACCEPTED);
        inv.setInvitedUserId(userId);
        inv.setRespondedAt(Instant.now());
        String name = GroupAccess.nameOf(access.usersById(List.of(userId)), userId);
        audit.log(g.getId(), userId, "MEMBER_JOINED", "MEMBER", userId, name + " приєднався(-лася) до групи", null);
        members.flush();
        return detail(userId, g.getId());
    }

    @Transactional
    public void decline(UUID userId, UUID invitationId) {
        User u = users.findById(userId).orElseThrow();
        GroupInvitation inv = invitations.findById(invitationId)
                .filter(i -> i.getEmail().equalsIgnoreCase(u.getEmail()))
                .orElseThrow(() -> ApiException.notFound("Запрошення не знайдено."));
        if (!GroupInvitation.PENDING.equals(inv.getStatus())) {
            throw ApiException.conflict("INVITATION_NOT_PENDING", "Запрошення вже не активне.");
        }
        inv.setStatus(GroupInvitation.DECLINED);
        inv.setRespondedAt(Instant.now());
        audit.log(inv.getGroupId(), userId, "INVITATION_DECLINED", "INVITATION", inv.getId(),
                u.getDisplayName() + " відхилив(-ла) запрошення", null);
    }

    private InvitationDto toDto(GroupInvitation i, ExpenseGroup g, Map<UUID, User> us, String url) {
        boolean registered = i.getInvitedUserId() != null || users.existsByEmail(i.getEmail());
        String status = GroupInvitation.PENDING.equals(i.getStatus()) && !i.getExpiresAt().isAfter(Instant.now())
                ? "EXPIRED" : i.getStatus();
        return new InvitationDto(i.getId(), g.getId(), g.getName(), i.getEmail(), status,
                GroupAccess.nameOf(us, i.getInvitedBy()), registered, i.getCreatedAt(), i.getExpiresAt(), url);
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return email;
        return email.charAt(0) + "•••" + email.substring(at - 1);
    }
}
