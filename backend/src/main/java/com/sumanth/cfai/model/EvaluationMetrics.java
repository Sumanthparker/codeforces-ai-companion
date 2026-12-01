package com.sumanth.cfai.model;

public record EvaluationMetrics(
        int totalSamples,
        int truePositives,
        int falsePositives,
        int trueNegatives,
        int falseNegatives,
        double accuracy,
        double precision,
        double recall,
        double f1Score,
        double majorityBaselineAccuracy
) {}
