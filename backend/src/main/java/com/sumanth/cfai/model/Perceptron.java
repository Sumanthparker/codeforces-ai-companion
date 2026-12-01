package com.sumanth.cfai.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Binary Perceptron implemented completely from scratch in pure Java.
 *
 * Mathematical model:
 *   Weighted sum:   z = w_1*x_1 + w_2*x_2 + ... + w_n*x_n + b
 *   Activation:     y_hat = 1 if z >= 0, else 0
 *   Weight update:  w_i(new) = w_i(old) + learningRate * (actual - predicted) * x_i
 *   Bias update:    b(new)   = b(old)   + learningRate * (actual - predicted)
 *
 * Note: z is the signed margin before the step function, NOT a calibrated probability.
 */
public class Perceptron {

    public static final String[] FEATURE_NAMES = {
            "Relative Difficulty",
            "Tag Familiarity",
            "Similar-Rating Success",
            "Prior Tag Experience",
            "Recent Form"
    };

    private final double[] weights;
    private double bias;

    public record EpochLog(int epoch, int mistakes, double trainAccuracy, double[] weightsSnapshot, double biasSnapshot) {}

    public Perceptron(int featureCount) {
        if (featureCount <= 0) {
            throw new IllegalArgumentException("featureCount must be positive");
        }
        this.weights = new double[featureCount];
        this.bias = 0.0;
    }

    public Perceptron(double[] initialWeights, double initialBias) {
        this.weights = Arrays.copyOf(initialWeights, initialWeights.length);
        this.bias = initialBias;
    }

    public double weightedSum(double[] features) {
        validateFeatures(features);
        double z = this.bias;
        for (int i = 0; i < weights.length; i++) {
            z += weights[i] * features[i];
        }
        return z;
    }

    public int activate(double z) {
        return z >= 0.0 ? 1 : 0;
    }

    public int predict(double[] features) {
        return activate(weightedSum(features));
    }

    /**
     * Executes a single perceptron learning step and returns the error (actual - predicted).
     */
    public int trainStep(double[] features, int actualLabel, double learningRate) {
        validateFeatures(features);
        if (actualLabel != 0 && actualLabel != 1) {
            throw new IllegalArgumentException("actualLabel must be 0 or 1");
        }
        int predicted = predict(features);
        int error = actualLabel - predicted;

        if (error != 0) {
            for (int i = 0; i < weights.length; i++) {
                weights[i] += learningRate * error * features[i];
            }
            bias += learningRate * error;
        }
        return error;
    }

    /**
     * Trains over the provided training examples for a fixed number of epochs.
     */
    public List<EpochLog> fit(List<TrainingExample> trainExamples, double learningRate, int epochs) {
        if (trainExamples.isEmpty()) {
            throw new IllegalArgumentException("Cannot train on an empty dataset");
        }
        if (learningRate <= 0.0) {
            throw new IllegalArgumentException("learningRate must be > 0");
        }
        if (epochs <= 0) {
            throw new IllegalArgumentException("epochs must be > 0");
        }

        List<EpochLog> history = new ArrayList<>(epochs);
        for (int epoch = 1; epoch <= epochs; epoch++) {
            int mistakes = 0;
            for (TrainingExample ex : trainExamples) {
                int error = trainStep(ex.features(), ex.label(), learningRate);
                if (error != 0) {
                    mistakes++;
                }
            }
            double acc = 1.0 - ((double) mistakes / trainExamples.size());
            history.add(new EpochLog(
                    epoch,
                    mistakes,
                    acc,
                    Arrays.copyOf(weights, weights.length),
                    bias
            ));
            // Early exit if training data is linearly separable and converged with 0 mistakes
            if (mistakes == 0) {
                break;
            }
        }
        return history;
    }

    public EvaluationMetrics evaluate(List<TrainingExample> examples) {
        if (examples.isEmpty()) {
            return new EvaluationMetrics(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        int tp = 0, fp = 0, tn = 0, fn = 0;
        int positives = 0;

        for (TrainingExample ex : examples) {
            int actual = ex.label();
            if (actual == 1) {
                positives++;
            }
            int predicted = predict(ex.features());
            if (actual == 1 && predicted == 1) tp++;
            else if (actual == 0 && predicted == 1) fp++;
            else if (actual == 0 && predicted == 0) tn++;
            else fn++;
        }

        int total = examples.size();
        int negatives = total - positives;
        double accuracy = (double) (tp + tn) / total;
        double precision = (tp + fp) == 0 ? 0.0 : (double) tp / (tp + fp);
        double recall = (tp + fn) == 0 ? 0.0 : (double) tp / (tp + fn);
        double f1 = (precision + recall) == 0.0 ? 0.0 : (2.0 * precision * recall) / (precision + recall);
        double majorityBaseline = (double) Math.max(positives, negatives) / total;

        return new EvaluationMetrics(
                total, tp, fp, tn, fn,
                accuracy, precision, recall, f1, majorityBaseline
        );
    }

    public double[] getWeights() {
        return Arrays.copyOf(weights, weights.length);
    }

    public double getBias() {
        return bias;
    }

    private void validateFeatures(double[] features) {
        if (features == null || features.length != weights.length) {
            throw new IllegalArgumentException(
                    "Expected " + weights.length + " features, got " + (features == null ? "null" : features.length));
        }
    }
}
