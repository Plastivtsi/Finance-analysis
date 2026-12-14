package com.spendwise.ml;

import java.util.*;

/**
 * TF-IDF векторизатор: слова, біграми слів і символьні n-грами (3–5) всередині слів.
 * Символьні n-грами роблять модель стійкою до відмінків, опечаток та нових форм слів.
 */
public final class TfidfVectorizer {

    /** Розріджений вектор ознак. */
    public record SparseVector(int[] indices, double[] values) {}

    private final Map<String, Integer> vocabulary = new HashMap<>();
    private double[] idf = new double[0];

    public static List<String> features(String text) {
        List<String> tokens = TextNormalizer.tokens(text);
        List<String> feats = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            String w = tokens.get(i);
            feats.add("w:" + w);
            if (i + 1 < tokens.size()) {
                feats.add("b:" + w + "_" + tokens.get(i + 1));
            }
            String padded = "^" + w + "$";
            for (int n = 3; n <= 5; n++) {
                for (int j = 0; j + n <= padded.length(); j++) {
                    feats.add("c:" + padded.substring(j, j + n));
                }
            }
        }
        return feats;
    }

    public void fit(List<String> documents) {
        Map<String, Integer> df = new HashMap<>();
        for (String doc : documents) {
            for (String f : new HashSet<>(features(doc))) {
                df.merge(f, 1, Integer::sum);
            }
        }
        List<String> sorted = new ArrayList<>(df.keySet());
        Collections.sort(sorted);
        vocabulary.clear();
        idf = new double[sorted.size()];
        int n = documents.size();
        for (int i = 0; i < sorted.size(); i++) {
            vocabulary.put(sorted.get(i), i);
            idf[i] = Math.log((1.0 + n) / (1.0 + df.get(sorted.get(i)))) + 1.0;
        }
    }

    public SparseVector transform(String text) {
        Map<Integer, Integer> counts = new TreeMap<>();
        for (String f : features(text)) {
            Integer idx = vocabulary.get(f);
            if (idx != null) {
                counts.merge(idx, 1, Integer::sum);
            }
        }
        int[] indices = new int[counts.size()];
        double[] values = new double[counts.size()];
        double norm = 0;
        int k = 0;
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            indices[k] = e.getKey();
            values[k] = (1.0 + Math.log(e.getValue())) * idf[e.getKey()];
            norm += values[k] * values[k];
            k++;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < values.length; i++) values[i] /= norm;
        }
        return new SparseVector(indices, values);
    }

    public int dimension() {
        return idf.length;
    }
}
