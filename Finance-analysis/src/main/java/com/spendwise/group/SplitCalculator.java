package com.spendwise.group;

import com.spendwise.common.ApiException;
import com.spendwise.common.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * FR-13: рівний, фіксований, відсотковий та пропорційний (за частками) розподіл витрати.
 * Обчислення ведуться в цілих копійках; сума часток завжди точно дорівнює сумі витрати.
 * Правило округлення: 100 грн на трьох = 33,34 + 33,33 + 33,33 (залишкові копійки — першим учасникам
 * або учасникам з найбільшою дробовою частиною).
 */
public final class SplitCalculator {

    public enum SplitType { EQUAL, EXACT, PERCENT, SHARES }

    public record Participant(UUID userId, BigDecimal amount, BigDecimal percent, Integer weight) {
        public static Participant of(UUID userId) {
            return new Participant(userId, null, null, null);
        }
    }

    public record Share(UUID userId, BigDecimal amount, BigDecimal percent, Integer weight) {}

    private SplitCalculator() {}

    public static List<Share> split(BigDecimal total, SplitType type, List<Participant> participants) {
        if (participants == null || participants.isEmpty()) {
            throw ApiException.fieldError("participants", "Оберіть хоча б одного учасника розподілу.");
        }
        Set<UUID> seen = new HashSet<>();
        for (Participant p : participants) {
            if (p.userId() == null || !seen.add(p.userId())) {
                throw ApiException.fieldError("participants", "Учасники розподілу не повинні повторюватися.");
            }
        }
        long cents = Money.toCents(total);
        return switch (type) {
            case EQUAL -> equal(cents, participants);
            case EXACT -> exact(cents, participants);
            case PERCENT -> percent(cents, participants);
            case SHARES -> weighted(cents, participants);
        };
    }

    private static List<Share> equal(long cents, List<Participant> ps) {
        int n = ps.size();
        long base = cents / n;
        long remainder = cents % n;
        List<Share> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long c = base + (i < remainder ? 1 : 0);
            out.add(new Share(ps.get(i).userId(), Money.fromCents(c), null, null));
        }
        return out;
    }

    private static List<Share> exact(long cents, List<Participant> ps) {
        long sum = 0;
        List<Share> out = new ArrayList<>();
        for (Participant p : ps) {
            if (p.amount() == null || p.amount().signum() < 0) {
                throw ApiException.fieldError("participants", "Для фіксованого розподілу вкажіть суму кожного учасника (≥ 0).");
            }
            if (!Money.hasValidScale(p.amount())) {
                throw ApiException.fieldError("participants", "Суми часток — не більше двох знаків після коми.");
            }
            long c = Money.toCents(p.amount());
            sum += c;
            if (c > 0) out.add(new Share(p.userId(), Money.fromCents(c), null, null));
        }
        if (sum != cents) {
            throw ApiException.unprocessable("SPLIT_SUM_MISMATCH", "Сума часток (" + Money.fromCents(sum)
                    + ") має точно дорівнювати сумі витрати (" + Money.fromCents(cents) + ").");
        }
        if (out.isEmpty()) {
            throw ApiException.fieldError("participants", "Хоча б одна частка має бути більшою за 0.");
        }
        return out;
    }

    private static List<Share> percent(long cents, List<Participant> ps) {
        BigDecimal sum = BigDecimal.ZERO;
        double[] weights = new double[ps.size()];
        for (int i = 0; i < ps.size(); i++) {
            BigDecimal pct = ps.get(i).percent();
            if (pct == null || pct.signum() <= 0 || pct.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw ApiException.fieldError("participants", "Відсоток кожного учасника має бути в межах (0; 100].");
            }
            if (pct.stripTrailingZeros().scale() > 4) {
                throw ApiException.fieldError("participants", "Відсоток — не більше чотирьох знаків після коми.");
            }
            sum = sum.add(pct);
        }
        if (sum.compareTo(BigDecimal.valueOf(100)) != 0) {
            throw ApiException.unprocessable("PERCENT_SUM_MISMATCH",
                    "Сума відсотків має дорівнювати 100% (зараз " + sum.stripTrailingZeros().toPlainString() + "%).");
        }
        // Найбільший залишок у точній десятковій арифметиці
        BigDecimal total = BigDecimal.valueOf(cents);
        long[] alloc = new long[ps.size()];
        BigDecimal[] fractions = new BigDecimal[ps.size()];
        long allocated = 0;
        for (int i = 0; i < ps.size(); i++) {
            BigDecimal exact = total.multiply(ps.get(i).percent()).divide(BigDecimal.valueOf(100), 8, RoundingMode.DOWN);
            alloc[i] = exact.setScale(0, RoundingMode.DOWN).longValueExact();
            fractions[i] = exact.subtract(BigDecimal.valueOf(alloc[i]));
            allocated += alloc[i];
            weights[i] = 0;
        }
        distributeRemainder(alloc, fractions, cents - allocated);
        List<Share> out = new ArrayList<>();
        for (int i = 0; i < ps.size(); i++) {
            out.add(new Share(ps.get(i).userId(), Money.fromCents(alloc[i]),
                    ps.get(i).percent().setScale(4, RoundingMode.UNNECESSARY), null));
        }
        return out;
    }

    private static List<Share> weighted(long cents, List<Participant> ps) {
        long totalWeight = 0;
        for (Participant p : ps) {
            if (p.weight() == null || p.weight() <= 0 || p.weight() > 1000) {
                throw ApiException.fieldError("participants", "Кількість часток кожного учасника — ціле число від 1 до 1000.");
            }
            totalWeight += p.weight();
        }
        long[] alloc = new long[ps.size()];
        BigDecimal[] fractions = new BigDecimal[ps.size()];
        long allocated = 0;
        for (int i = 0; i < ps.size(); i++) {
            BigDecimal exact = BigDecimal.valueOf(cents).multiply(BigDecimal.valueOf(ps.get(i).weight()))
                    .divide(BigDecimal.valueOf(totalWeight), 8, RoundingMode.DOWN);
            alloc[i] = exact.setScale(0, RoundingMode.DOWN).longValueExact();
            fractions[i] = exact.subtract(BigDecimal.valueOf(alloc[i]));
            allocated += alloc[i];
        }
        distributeRemainder(alloc, fractions, cents - allocated);
        List<Share> out = new ArrayList<>();
        for (int i = 0; i < ps.size(); i++) {
            out.add(new Share(ps.get(i).userId(), Money.fromCents(alloc[i]), null, ps.get(i).weight()));
        }
        return out;
    }

    /** Розподіл залишкових копійок за найбільшою дробовою частиною (за рівності — за порядком). */
    private static void distributeRemainder(long[] alloc, BigDecimal[] fractions, long remainder) {
        Integer[] order = new Integer[alloc.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> {
            int cmp = fractions[b].compareTo(fractions[a]);
            return cmp != 0 ? cmp : Integer.compare(a, b);
        });
        for (int k = 0; k < remainder; k++) {
            alloc[order[k % order.length]]++;
        }
    }
}
