package com.spendwise.ml;

import com.spendwise.ml.TfidfVectorizer.SparseVector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Мультиноміальна логістична регресія (softmax) з L2-регуляризацією,
 * навчання стохастичним градієнтним спуском по розріджених TF-IDF векторах.
 */
public final class SoftmaxRegression {

    private final int classes;
    private final int dims;
    private final double[][] weights;
    private final double[] bias;

    public SoftmaxRegression(int classes, int dims) {
        this.classes = classes;
        this.dims = dims;
        this.weights = new double[classes][dims];
        this.bias = new double[classes];
    }

    public void train(List<SparseVector> xs, int[] ys, int epochs, double learningRate, double l2, long seed) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < xs.size(); i++) order.add(i);
        Random random = new Random(seed);
        double[] probs = new double[classes];
        for (int epoch = 0; epoch < epochs; epoch++) {
            Collections.shuffle(order, random);
            double lr = learningRate / (1.0 + 0.15 * epoch);
            for (int idx : order) {
                SparseVector x = xs.get(idx);
                scores(x, probs);
                softmaxInPlace(probs);
                int y = ys[idx];
                for (int c = 0; c < classes; c++) {
                    double grad = probs[c] - (c == y ? 1.0 : 0.0);
                    double[] w = weights[c];
                    for (int k = 0; k < x.indices().length; k++) {
                        int j = x.indices()[k];
                        w[j] -= lr * (grad * x.values()[k] + l2 * w[j]);
                    }
                    bias[c] -= lr * grad;
                }
            }
        }
    }

    public double[] predictProba(SparseVector x) {
        double[] p = new double[classes];
        scores(x, p);
        softmaxInPlace(p);
        return p;
    }

    private void scores(SparseVector x, double[] out) {
        for (int c = 0; c < classes; c++) {
            double s = bias[c];
            double[] w = weights[c];
            for (int k = 0; k < x.indices().length; k++) {
                s += w[x.indices()[k]] * x.values()[k];
            }
            out[c] = s;
        }
    }

    private static void softmaxInPlace(double[] v) {
        double max = Double.NEGATIVE_INFINITY;
        for (double d : v) max = Math.max(max, d);
        double sum = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] = Math.exp(v[i] - max);
            sum += v[i];
        }
        for (int i = 0; i < v.length; i++) v[i] /= sum;
    }

    public int dims() {
        return dims;
    }
}
