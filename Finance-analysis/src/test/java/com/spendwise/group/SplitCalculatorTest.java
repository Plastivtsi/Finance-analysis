package com.spendwise.group;

import com.spendwise.common.ApiException;
import com.spendwise.group.SplitCalculator.Participant;
import com.spendwise.group.SplitCalculator.Share;
import com.spendwise.group.SplitCalculator.SplitType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** TC-04: розподіл витрати між учасниками (FR-13). Сума часток завжди дорівнює сумі витрати до копійки. */
class SplitCalculatorTest {

    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    private static BigDecimal sum(List<Share> shares) {
        return shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void equalSplitDistributesRemainderByLargestRemainder() {
        List<Share> s = SplitCalculator.split(new BigDecimal("100.00"), SplitType.EQUAL,
                List.of(Participant.of(a), Participant.of(b), Participant.of(c)));
        assertThat(s).extracting(Share::amount).map(BigDecimal::toPlainString)
                .containsExactlyInAnyOrder("33.34", "33.33", "33.33");
        assertThat(sum(s)).isEqualByComparingTo("100.00");
    }

    @Test
    void equalSplitOfOneCentBetweenThree() {
        List<Share> s = SplitCalculator.split(new BigDecimal("0.01"), SplitType.EQUAL,
                List.of(Participant.of(a), Participant.of(b), Participant.of(c)));
        assertThat(sum(s)).isEqualByComparingTo("0.01");
    }

    @Test
    void exactSplitMustMatchTotal() {
        List<Share> ok = SplitCalculator.split(new BigDecimal("300"), SplitType.EXACT, List.of(
                new Participant(a, new BigDecimal("100"), null, null),
                new Participant(b, new BigDecimal("150"), null, null),
                new Participant(c, new BigDecimal("50"), null, null)));
        assertThat(sum(ok)).isEqualByComparingTo("300");

        assertThatThrownBy(() -> SplitCalculator.split(new BigDecimal("300"), SplitType.EXACT, List.of(
                new Participant(a, new BigDecimal("100"), null, null),
                new Participant(b, new BigDecimal("100"), null, null))))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("SPLIT_SUM_MISMATCH");
    }

    @Test
    void percentSplit() {
        List<Share> s = SplitCalculator.split(new BigDecimal("2400"), SplitType.PERCENT, List.of(
                new Participant(a, null, new BigDecimal("40"), null),
                new Participant(b, null, new BigDecimal("30"), null),
                new Participant(c, null, new BigDecimal("30"), null)));
        assertThat(s).extracting(Share::amount).map(BigDecimal::toPlainString)
                .containsExactly("960.00", "720.00", "720.00");
    }

    @Test
    void percentSplitWithRoundingStillSumsToTotal() {
        List<Share> s = SplitCalculator.split(new BigDecimal("99.99"), SplitType.PERCENT, List.of(
                new Participant(a, null, new BigDecimal("33.33"), null),
                new Participant(b, null, new BigDecimal("33.33"), null),
                new Participant(c, null, new BigDecimal("33.34"), null)));
        assertThat(sum(s)).isEqualByComparingTo("99.99");
    }

    @Test
    void percentMustSumTo100() {
        assertThatThrownBy(() -> SplitCalculator.split(new BigDecimal("100"), SplitType.PERCENT, List.of(
                new Participant(a, null, new BigDecimal("50"), null),
                new Participant(b, null, new BigDecimal("30"), null))))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getCode()).isEqualTo("PERCENT_SUM_MISMATCH");
    }

    @Test
    void sharesSplitByWeights() {
        List<Share> s = SplitCalculator.split(new BigDecimal("870"), SplitType.SHARES, List.of(
                new Participant(a, null, null, 1),
                new Participant(b, null, null, 2),
                new Participant(c, null, null, 1)));
        assertThat(s).extracting(Share::amount).map(BigDecimal::toPlainString)
                .containsExactly("217.50", "435.00", "217.50");
    }

    @Test
    void duplicateParticipantsRejected() {
        assertThatThrownBy(() -> SplitCalculator.split(new BigDecimal("10"), SplitType.EQUAL,
                List.of(Participant.of(a), Participant.of(a))))
                .isInstanceOf(ApiException.class);
    }
}
