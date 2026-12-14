package com.spendwise.group;

import com.spendwise.common.ApiException;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.GroupRepositories.GroupRepository;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * FR-20 / RBAC: перевірка членства та ролі в групі для кожної операції.
 * Учасник групи — перегляд і додавання витрат; адміністратор групи — запрошення та завершення.
 */
@Component
public class GroupAccess {

    private final GroupRepository groups;
    private final GroupMemberRepository members;
    private final UserRepository users;

    public GroupAccess(GroupRepository groups, GroupMemberRepository members, UserRepository users) {
        this.groups = groups;
        this.members = members;
        this.users = users;
    }

    public ExpenseGroup requireGroup(UUID groupId) {
        return groups.findById(groupId).orElseThrow(() -> ApiException.notFound("Групу не знайдено."));
    }

    /** Блокує рядок групи (SELECT … FOR UPDATE) — усі фінансові зміни групи серіалізуються. */
    public ExpenseGroup lockGroup(UUID groupId) {
        return groups.findByIdForUpdate(groupId).orElseThrow(() -> ApiException.notFound("Групу не знайдено."));
    }

    public GroupMember requireMember(UUID groupId, UUID userId) {
        return members.findByGroupIdAndUserId(groupId, userId)
                .filter(GroupMember::isActive)
                .orElseThrow(() -> ApiException.forbidden("GROUP_ACCESS_DENIED", "Ви не є учасником цієї групи."));
    }

    public GroupMember requireAdmin(UUID groupId, UUID userId) {
        GroupMember m = requireMember(groupId, userId);
        if (!m.isAdmin()) {
            throw ApiException.forbidden("GROUP_ADMIN_REQUIRED", "Операція доступна лише адміністратору групи.");
        }
        return m;
    }

    public void requireActive(ExpenseGroup g) {
        if (!g.isActive()) {
            throw ApiException.conflict("GROUP_CLOSED", "Групу завершено: нові витрати та зміни заборонені.");
        }
    }

    public Map<UUID, User> usersById(Collection<UUID> ids) {
        Map<UUID, User> map = new HashMap<>();
        users.findAllById(new HashSet<>(ids)).forEach(u -> map.put(u.getId(), u));
        return map;
    }

    public static String nameOf(Map<UUID, User> users, UUID id) {
        User u = users.get(id);
        return u == null ? "Невідомий користувач" : u.getDisplayName();
    }
}
