package com.spendwise.group;

import com.spendwise.group.SettlementCalculator.Balance;
import com.spendwise.group.SettlementCalculator.Transfer;
import com.spendwise.group.SplitCalculator.Participant;
import com.spendwise.group.SplitCalculator.Share;
import com.spendwise.group.SplitCalculator.SplitType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-05: баланси та мінімізація переказів (FR-14, FR-15); NFR-02: продуктивність розрахунку. */
class SettlementCalculatorTest {

    @Test
    void srsExampleFromSection44() {
        UUID andrii = UUID.randomUUID(), maria = UUID.randomUUID(), olena = UUID.randomUUID();
        List<UUID> members = List.of(andrii, maria, olena);
        Map<UUID, BigDecimal> paid = Map.of(andrii, new BigDecimal("6000"), maria, new BigDecimal("1500"),
                olena, new BigDecimal("900"));
        Map<UUID, BigDecimal> shares = Map.of(andrii, new BigDecimal("2800"), maria, new BigDecimal("2800"),
                olena, new BigDecimal("2800"));
        Map<UUID, Balance> balances = SettlementCalculator.balances(members, paid, shares, Map.of(), Map.of());
        assertThat(balances.get(andrii).net()).isEqualByComparingTo("3200");
        assertThat(balances.get(maria).net()).isEqualByComparingTo("-1300");
        assertThat(balances.get(olena).net()).isEqualByComparingTo("-1900");

        List<Transfer> plan = SettlementCalculator.plan(net(balances));
        assertThat(plan).hasSize(2);
        assertThat(plan).anySatisfy(t -> {
            assertThat(t.fromUserId()).isEqualTo(olena);
            assertThat(t.toUserId()).isEqualTo(andrii);
            assertThat(t.amount()).isEqualByComparingTo("1900");
        });
        assertThat(plan).anySatisfy(t -> {
            assertThat(t.fromUserId()).isEqualTo(maria);
            assertThat(t.toUserId()).isEqualTo(andrii);
            assertThat(t.amount()).isEqualByComparingTo("1300");
        });
    }

    @Test
    void confirmedSettlementReducesDebt() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Map<UUID, Balance> bal = SettlementCalculator.balances(List.of(a, b),
                Map.of(a, new BigDecimal("100")), Map.of(a, new BigDecimal("50"), b, new BigDecimal("50")),
                Map.of(b, new BigDecimal("50")), Map.of(a, new BigDecimal("50")));
        assertThat(bal.get(a).net()).isEqualByComparingTo("0");
        assertThat(bal.get(b).net()).isEqualByComparingTo("0");
        assertThat(SettlementCalculator.plan(net(bal))).isEmpty();
    }

    @Test
    void largeGroupPerformanceNfr02() {
        // NFR-02: 10 000 витрат для 50 учасників — до 3 с (розподіл + баланси + план переказів).
        Random rnd = new Random(42);
        List<UUID> members = new ArrayList<>();
        for (int i = 0; i < 50; i++) members.add(UUID.randomUUID());
        List<Participant> participants = members.stream().map(Participant::of).toList();
        long started = System.nanoTime();
        Map<UUID, BigDecimal> paid = new HashMap<>(), shares = new HashMap<>();
        for (int i = 0; i < 10_000; i++) {
            BigDecimal amount = BigDecimal.valueOf(100 + rnd.nextInt(500_000), 2);
            paid.merge(members.get(rnd.nextInt(members.size())), amount, BigDecimal::add);
            for (Share s : SplitCalculator.split(amount, SplitType.EQUAL, participants)) {
                shares.merge(s.userId(), s.amount(), BigDecimal::add);
            }
        }
        Map<UUID, Balance> balances = SettlementCalculator.balances(members, paid, shares, Map.of(), Map.of());
        List<Transfer> plan = SettlementCalculator.plan(net(balances));
        long ms = (System.nanoTime() - started) / 1_000_000;

        BigDecimal totalNet = balances.values().stream().map(Balance::net).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalNet).isEqualByComparingTo("0");
        assertThat(plan.size()).isLessThanOrEqualTo(members.size() - 1);
        BigDecimal positive = balances.values().stream().map(Balance::net).filter(v -> v.signum() > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal transferred = plan.stream().map(Transfer::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(transferred).isEqualByComparingTo(positive);
        assertThat(ms).as("calculation time, ms").isLessThan(3000);
    }

    private static Map<UUID, BigDecimal> net(Map<UUID, Balance> balances) {
        Map<UUID, BigDecimal> m = new LinkedHashMap<>();
        balances.forEach((k, v) -> m.put(k, v.net()));
        return m;
    }
}
