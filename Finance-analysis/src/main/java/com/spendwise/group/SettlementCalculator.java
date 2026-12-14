package com.spendwise.group;

import com.spendwise.common.Money;

import java.math.BigDecimal;
import java.util.*;

/**
 * Розділ 3.2 SRS: баланс учасника Bᵢ = Pᵢ − Sᵢ (+ надіслані − отримані підтверджені погашення).
 * Додатний баланс — вимога до отримання, від’ємний — борг. Рекомендовані перекази формуються жадібним
 * зіставленням найбільшого боржника з найбільшим кредитором (мінімізує кількість переказів на практиці).
 */
public final class SettlementCalculator {

    public record Balance(UUID userId, BigDecimal paid, BigDecimal share, BigDecimal sent, BigDecimal received,
                         BigDecimal net) {}

    public record Transfer(UUID fromUserId, UUID toUserId, BigDecimal amount) {}

    private SettlementCalculator() {}

    public static Map<UUID, Balance> balances(Collection<UUID> members, Map<UUID, BigDecimal> paid,
                                              Map<UUID, BigDecimal> shares, Map<UUID, BigDecimal> sent,
                                              Map<UUID, BigDecimal> received) {
        Set<UUID> all = new LinkedHashSet<>(members);
        all.addAll(paid.keySet());
        all.addAll(shares.keySet());
        all.addAll(sent.keySet());
        all.addAll(received.keySet());
        Map<UUID, Balance> out = new LinkedHashMap<>();
        for (UUID u : all) {
            BigDecimal p = paid.getOrDefault(u, Money.zero());
            BigDecimal s = shares.getOrDefault(u, Money.zero());
            BigDecimal se = sent.getOrDefault(u, Money.zero());
            BigDecimal re = received.getOrDefault(u, Money.zero());
            BigDecimal net = p.subtract(s).add(se).subtract(re);
            out.put(u, new Balance(u, Money.of(p), Money.of(s), Money.of(se), Money.of(re), Money.of(net)));
        }
        return out;
    }

    public static List<Transfer> plan(Map<UUID, BigDecimal> netBalances) {
        record Entry(UUID user, long cents) {}
        List<Entry> creditors = new ArrayList<>();
        List<Entry> debtors = new ArrayList<>();
        for (Map.Entry<UUID, BigDecimal> e : netBalances.entrySet()) {
            long c = Money.toCents(e.getValue());
            if (c > 0) creditors.add(new Entry(e.getKey(), c));
            else if (c < 0) debtors.add(new Entry(e.getKey(), -c));
        }
        Comparator<Entry> byAmount = Comparator.comparingLong(Entry::cents).reversed()
                .thenComparing(x -> x.user().toString());
        creditors.sort(byAmount);
        debtors.sort(byAmount);
        long[] credit = creditors.stream().mapToLong(Entry::cents).toArray();
        long[] debt = debtors.stream().mapToLong(Entry::cents).toArray();
        List<Transfer> transfers = new ArrayList<>();
        int i = 0, j = 0;
        while (i < debtors.size() && j < creditors.size()) {
            long x = Math.min(debt[i], credit[j]);
            if (x > 0) {
                transfers.add(new Transfer(debtors.get(i).user(), creditors.get(j).user(), Money.fromCents(x)));
            }
            debt[i] -= x;
            credit[j] -= x;
            if (debt[i] == 0) i++;
            if (credit[j] == 0) j++;
        }
        return transfers;
    }
}
