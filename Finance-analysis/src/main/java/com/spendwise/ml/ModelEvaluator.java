package com.spendwise.ml;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Метрики якості класифікатора: accuracy, precision, recall, F1 (macro) і матриця помилок. */
public final class ModelEvaluator {

    public record ClassMetrics(String label, double precision, double recall, double f1, int support) {}

    public record EvaluationReport(String dataset, int size, double accuracy, double macroPrecision,
                                   double macroRecall, double macroF1, List<String> labels,
                                   List<ClassMetrics> perClass, int[][] confusionMatrix) {}

    private ModelEvaluator() {}

    public static EvaluationReport evaluate(String dataset, List<TrainingDataGenerator.Sample> samples,
                                            List<String> labels, Function<String, String> predictor) {
        int k = labels.size();
        int[][] cm = new int[k][k];
        int correct = 0;
        for (TrainingDataGenerator.Sample s : samples) {
            int actual = labels.indexOf(s.label());
            int predicted = labels.indexOf(predictor.apply(s.text()));
            if (actual < 0 || predicted < 0) continue;
            cm[actual][predicted]++;
            if (actual == predicted) correct++;
        }
        List<ClassMetrics> per = new ArrayList<>();
        double sumP = 0, sumR = 0, sumF = 0;
        int counted = 0;
        for (int c = 0; c < k; c++) {
            int tp = cm[c][c];
            int fp = 0, fn = 0;
            for (int j = 0; j < k; j++) {
                if (j != c) {
                    fp += cm[j][c];
                    fn += cm[c][j];
                }
            }
            int support = tp + fn;
            double p = tp + fp == 0 ? 0 : (double) tp / (tp + fp);
            double r = support == 0 ? 0 : (double) tp / support;
            double f = p + r == 0 ? 0 : 2 * p * r / (p + r);
            per.add(new ClassMetrics(labels.get(c), round(p), round(r), round(f), support));
            if (support > 0) {
                sumP += p;
                sumR += r;
                sumF += f;
                counted++;
            }
        }
        double acc = samples.isEmpty() ? 0 : (double) correct / samples.size();
        return new EvaluationReport(dataset, samples.size(), round(acc), round(sumP / Math.max(1, counted)),
                round(sumR / Math.max(1, counted)), round(sumF / Math.max(1, counted)), labels, per, cm);
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
