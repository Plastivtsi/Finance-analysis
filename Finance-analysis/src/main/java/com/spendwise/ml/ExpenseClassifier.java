package com.spendwise.ml;

import com.spendwise.ml.ModelEvaluator.EvaluationReport;
import com.spendwise.ml.TfidfVectorizer.SparseVector;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ML-класифікатор категорій витрат: TF-IDF + мультиноміальна логістична регресія (розділ 9 SRS).
 * Вхід — опис транзакції українською, вихід — категорія, confidence і версія моделі.
 */
@Service
public class ExpenseClassifier {

    private static final Logger log = LoggerFactory.getLogger(ExpenseClassifier.class);

    public static final int TRAIN_PER_CLASS = 170;
    public static final int TEST_PER_CLASS = 30;
    private static final long TRAIN_SEED = 42L;
    private static final long TEST_SEED = 20261211L;

    public record Alternative(String systemKey, double probability) {}

    public record Prediction(String systemKey, double confidence, List<Alternative> alternatives, String modelVersion) {}

    public record ModelInfo(String version, String algorithm, Instant trainedAt, long trainingMillis, int trainSize,
                            int feedbackSamples, int features, List<String> labels,
                            EvaluationReport syntheticTest, EvaluationReport handwrittenTest) {}

    private record Model(TfidfVectorizer vectorizer, SoftmaxRegression regression, List<String> labels,
                         ModelInfo info) {}

    private volatile Model model;
    private final AtomicInteger revision = new AtomicInteger(0);

    @PostConstruct
    void init() {
        try {
            train(List.of());
        } catch (Exception e) {
            // Якщо ML недоступний — ручне введення категорії залишається доступним (розділ 3.1 SRS).
            log.error("ML model training failed; classification will be unavailable", e);
        }
    }

    public boolean isReady() {
        return model != null;
    }

    public synchronized ModelInfo train(List<TrainingDataGenerator.Sample> feedback) {
        long started = System.currentTimeMillis();
        List<String> labels = TrainingDataGenerator.labels();
        List<TrainingDataGenerator.Sample> train = new ArrayList<>(
                TrainingDataGenerator.generate(TRAIN_PER_CLASS, TRAIN_SEED, true));
        // Виправлення користувачів (лише за згодою) мають більшу вагу — додаємо їх кілька разів.
        for (TrainingDataGenerator.Sample s : feedback) {
            if (labels.contains(s.label())) {
                for (int i = 0; i < 3; i++) train.add(s);
            }
        }
        TfidfVectorizer vectorizer = new TfidfVectorizer();
        vectorizer.fit(train.stream().map(TrainingDataGenerator.Sample::text).toList());
        List<SparseVector> xs = new ArrayList<>(train.size());
        int[] ys = new int[train.size()];
        for (int i = 0; i < train.size(); i++) {
            xs.add(vectorizer.transform(train.get(i).text()));
            ys[i] = labels.indexOf(train.get(i).label());
        }
        SoftmaxRegression regression = new SoftmaxRegression(labels.size(), vectorizer.dimension());
        regression.train(xs, ys, 18, 0.6, 1e-6, 7L);

        String version = "tfidf-lr-1." + revision.getAndIncrement();
        java.util.function.Function<String, String> predictor = text -> {
            double[] p = regression.predictProba(vectorizer.transform(text));
            return labels.get(argmax(p));
        };
        EvaluationReport synthetic = ModelEvaluator.evaluate("Синтетичний незалежний набір (інший seed, з опечатками)",
                TrainingDataGenerator.generate(TEST_PER_CLASS, TEST_SEED, true), labels, predictor);
        EvaluationReport handwritten = ModelEvaluator.evaluate("Ручно складений набір реальних описів",
                loadHandwritten(), labels, predictor);
        long elapsed = System.currentTimeMillis() - started;
        ModelInfo info = new ModelInfo(version, "TF-IDF (слова, біграми, символьні 3–5-грами) + Softmax Logistic Regression",
                Instant.now(), elapsed, train.size(), feedback.size(), vectorizer.dimension(), labels, synthetic, handwritten);
        this.model = new Model(vectorizer, regression, labels, info);
        log.info("ML model {} trained in {} ms: synthetic macro-F1={}, handwritten macro-F1={}",
                version, elapsed, synthetic.macroF1(), handwritten.macroF1());
        return info;
    }

    public Optional<Prediction> predict(String text) {
        Model m = model;
        if (m == null) {
            throw new IllegalStateException("ML model is not ready");
        }
        if (TextNormalizer.tokens(text).isEmpty()) {
            return Optional.empty();
        }
        SparseVector x = m.vectorizer().transform(text);
        if (x.indices().length == 0) {
            return Optional.empty();
        }
        double[] p = m.regression().predictProba(x);
        Integer[] order = new Integer[p.length];
        for (int i = 0; i < p.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Double.compare(p[b], p[a]));
        List<Alternative> alternatives = new ArrayList<>();
        for (int i = 1; i < Math.min(4, order.length); i++) {
            alternatives.add(new Alternative(m.labels().get(order[i]), round(p[order[i]])));
        }
        return Optional.of(new Prediction(m.labels().get(order[0]), round(p[order[0]]), alternatives,
                m.info().version()));
    }

    public ModelInfo info() {
        Model m = model;
        return m == null ? null : m.info();
    }

    public String modelVersion() {
        Model m = model;
        return m == null ? "unavailable" : m.info().version();
    }

    static List<TrainingDataGenerator.Sample> loadHandwritten() {
        List<TrainingDataGenerator.Sample> out = new ArrayList<>();
        try (var in = new ClassPathResource("ml/handwritten-test.tsv").getInputStream();
             var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] parts = line.split("\t");
                if (parts.length == 2) out.add(new TrainingDataGenerator.Sample(parts[0].trim(), parts[1].trim()));
            }
        } catch (Exception e) {
            log.warn("Cannot load handwritten test set: {}", e.getMessage());
        }
        return out;
    }

    private static int argmax(double[] v) {
        int best = 0;
        for (int i = 1; i < v.length; i++) if (v[i] > v[best]) best = i;
        return best;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
