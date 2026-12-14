package com.spendwise.ml;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-03 та NFR-09: ML-категоризація повертає категорію і confidence; macro-F1 ≥ 0.80 на 500+ прикладах. */
class ExpenseClassifierTest {

    static ExpenseClassifier classifier;
    static ExpenseClassifier.ModelInfo info;

    @BeforeAll
    static void train() {
        classifier = new ExpenseClassifier();
        info = classifier.train(List.of());
    }

    @Test
    void macroF1OnIndependentSyntheticSetIsAtLeast080() {
        System.out.printf("Synthetic: n=%d acc=%.4f macroF1=%.4f%n", info.syntheticTest().size(),
                info.syntheticTest().accuracy(), info.syntheticTest().macroF1());
        info.syntheticTest().perClass().forEach(c -> System.out.printf("  %-14s P=%.2f R=%.2f F1=%.2f%n",
                c.label(), c.precision(), c.recall(), c.f1()));
        assertThat(info.syntheticTest().size()).isGreaterThanOrEqualTo(500);
        assertThat(info.syntheticTest().macroF1()).isGreaterThanOrEqualTo(0.80);
    }

    @Test
    void macroF1OnHandwrittenSetIsAtLeast080() {
        System.out.printf("Handwritten: n=%d acc=%.4f macroF1=%.4f%n", info.handwrittenTest().size(),
                info.handwrittenTest().accuracy(), info.handwrittenTest().macroF1());
        var labels = info.labels();
        int[][] cm = info.handwrittenTest().confusionMatrix();
        for (int i = 0; i < cm.length; i++) for (int j = 0; j < cm.length; j++)
            if (i != j && cm[i][j] > 0) System.out.printf("  %s -> %s : %d%n", labels.get(i), labels.get(j), cm[i][j]);
        assertThat(info.handwrittenTest().size()).isGreaterThanOrEqualTo(500);
        assertThat(info.handwrittenTest().macroF1()).isGreaterThanOrEqualTo(0.80);
    }

    @Test
    void predictsCategoryWithConfidence() {
        var p = classifier.predict("Капучино в Aroma Kava").orElseThrow();
        assertThat(p.systemKey()).isEqualTo("restaurants");
        assertThat(p.confidence()).isBetween(0.0, 1.0);
        assertThat(p.modelVersion()).startsWith("tfidf-lr-");
        assertThat(classifier.predict("таксі Uklon до роботи").orElseThrow().systemKey()).isEqualTo("transport");
        assertThat(classifier.predict("АТБ молоко хліб").orElseThrow().systemKey()).isEqualTo("groceries");
    }

    @Test
    void emptyDescriptionGivesNoPrediction() {
        assertThat(classifier.predict("123 !!!")).isEmpty();
    }
}
