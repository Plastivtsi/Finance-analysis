package com.spendwise.group;

import com.spendwise.common.Money;
import com.spendwise.group.GroupEntities.GroupMember;
import com.spendwise.group.GroupRepositories.GroupMemberRepository;
import com.spendwise.group.SettlementCalculator.Balance;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * FR-14: баланси групи обчислюються з витрат, часток і підтверджених погашень агрегуючими запитами
 * (без окремого «лічильника» — тому перерахунок автоматичний після будь-якої зміни). NFR-02.
 */
@Service
public class BalanceService {

    private final EntityManager em;
    private final GroupMemberRepository members;

    public BalanceService(EntityManager em, GroupMemberRepository members) {
        this.em = em;
        this.members = members;
    }

    @Transactional(readOnly = true)
    public Map<UUID, Balance> balances(UUID groupId) {
        List<UUID> memberIds = members.findByGroupIdOrderByJoinedAtAsc(groupId).stream()
                .map(GroupMember::getUserId).toList();
        Map<UUID, BigDecimal> paid = sums("select e.payerId, sum(e.amount) from Expense e where e.groupId = :g "
                + "group by e.payerId", groupId);
        Map<UUID, BigDecimal> shares = sums("select s.userId, sum(s.amount) from ExpenseShare s join s.expense e "
                + "where e.groupId = :g group by s.userId", groupId);
        Map<UUID, BigDecimal> sent = sums("select s.debtorId, sum(s.amount) from Settlement s where s.groupId = :g "
                + "and s.status = 'CONFIRMED' group by s.debtorId", groupId);
        Map<UUID, BigDecimal> received = sums("select s.creditorId, sum(s.amount) from Settlement s "
                + "where s.groupId = :g and s.status = 'CONFIRMED' group by s.creditorId", groupId);
        return SettlementCalculator.balances(memberIds, paid, shares, sent, received);
    }

    public BigDecimal netOf(UUID groupId, UUID userId) {
        Balance b = balances(groupId).get(userId);
        return b == null ? Money.zero() : b.net();
    }

    public List<SettlementCalculator.Transfer> plan(Map<UUID, Balance> balances) {
        Map<UUID, BigDecimal> net = new LinkedHashMap<>();
        balances.forEach((k, v) -> net.put(k, v.net()));
        return SettlementCalculator.plan(net);
    }

    private Map<UUID, BigDecimal> sums(String jpql, UUID groupId) {
        Map<UUID, BigDecimal> out = new HashMap<>();
        for (Object[] row : em.createQuery(jpql, Object[].class).setParameter("g", groupId).getResultList()) {
            out.put((UUID) row[0], Money.of((BigDecimal) row[1]));
        }
        return out;
    }
}
