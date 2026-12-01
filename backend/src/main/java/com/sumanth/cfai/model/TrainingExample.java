package com.sumanth.cfai.model;

public record TrainingExample(
        String problemKey,
        long attemptStartSeconds,
        int label,
        double[] features
) {}
