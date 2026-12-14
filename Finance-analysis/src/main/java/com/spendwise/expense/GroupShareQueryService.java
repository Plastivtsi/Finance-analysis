package com.spendwise.expense;

import com.spendwise.category.Category;
import com.spendwise.category.CategoryService.CategoryRef;
import com.spendwise.expense.ExpenseDtos.GroupShareDto;
import com.spendwise.group.GroupEntities.ExpenseGroup;
import com.spendwise.user.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/** FR-18: частки користувача у групових витратах (у персональній аналітиці враховується лише власна частка). */
@Service
public class GroupShareQueryService {

    private final EntityManager em;

    public GroupShareQueryService(EntityManager em) {
        this.em = em;
    }

    @Transactional(readOnly = true)
    public List<GroupShareDto> myShares(UUID userId, LocalDate from, LocalDate to) {
        StringBuilder jpql = new StringBuilder("select s from ExpenseShare s join fetch s.expense e "
                + "where s.userId = :u and e.groupId is not null");
        if (from != null) jpql.append(" and e.expenseDate >= :from");
        if (to != null) jpql.append(" and e.expenseDate <= :to");
        jpql.append(" order by e.expenseDate desc, e.createdAt desc");
        TypedQuery<ExpenseShare> q = em.createQuery(jpql.toString(), ExpenseShare.class).setParameter("u", userId);
        if (from != null) q.setParameter("from", from);
        if (to != null) q.setParameter("to", to);
        List<ExpenseShare> shares = q.setMaxResults(500).getResultList();

        Set<UUID> groupIds = new HashSet<>(), catIds = new HashSet<>(), userIds = new HashSet<>();
        for (ExpenseShare s : shares) {
            groupIds.add(s.getExpense().getGroupId());
            userIds.add(s.getExpense().getPayerId());
            if (s.getExpense().getCategoryId() != null) catIds.add(s.getExpense().getCategoryId());
        }
        Map<UUID, String> groupNames = new HashMap<>();
        if (!groupIds.isEmpty()) {
            em.createQuery("select g from ExpenseGroup g where g.id in :ids", ExpenseGroup.class)
                    .setParameter("ids", groupIds).getResultList().forEach(g -> groupNames.put(g.getId(), g.getName()));
        }
        Map<UUID, Category> cats = new HashMap<>();
        if (!catIds.isEmpty()) {
            em.createQuery("select c from Category c where c.id in :ids", Category.class)
                    .setParameter("ids", catIds).getResultList().forEach(c -> cats.put(c.getId(), c));
        }
        Map<UUID, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            em.createQuery("select u from User u where u.id in :ids", User.class)
                    .setParameter("ids", userIds).getResultList().forEach(u -> names.put(u.getId(), u.getDisplayName()));
        }
        List<GroupShareDto> out = new ArrayList<>();
        for (ExpenseShare s : shares) {
            Expense e = s.getExpense();
            out.add(new GroupShareDto(e.getId(), e.getGroupId(), groupNames.get(e.getGroupId()), e.getDescription(),
                    e.getExpenseDate(), s.getAmount(), e.getAmount(), e.getCurrency(),
                    CategoryRef.of(e.getCategoryId() == null ? null : cats.get(e.getCategoryId())), e.getPayerId(),
                    names.get(e.getPayerId())));
        }
        return out;
    }
}
