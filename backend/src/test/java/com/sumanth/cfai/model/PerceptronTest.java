package com.sumanth.cfai.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PerceptronTest {

    @Test
    void weightedSumAndActivationFollowExactFormula() {
        Perceptron p = new Perceptron(new double[]{0.5, -0.25}, 0.1);
        double z = p.weightedSum(new double[]{2.0, 4.0});
        // z = 0.5*2.0 + (-0.25)*4.0 + 0.1 = 0.1
        assertEquals(0.1, z, 1e-9);
        assertEquals(1, p.activate(z));
        assertEquals(0, p.activate(-0.0001));
    }

    @Test
    void trainStepUpdatesWeightsAndBiasCorrectly() {
        Perceptron p = new Perceptron(2);
        // Initial weights [0, 0], bias 0 -> z=0 -> predicts 1. Actual=0 -> error = -1
        int error = p.trainStep(new double[]{1.0, 0.5}, 0, 0.2);
        assertEquals(-1, error);
        assertEquals(-0.2, p.getWeights()[0], 1e-9);
        assertEquals(-0.1, p.getWeights()[1], 1e-9);
        assertEquals(-0.2, p.getBias(), 1e-9);
    }

    @Test
    void perceptronConvergesOnLinearlySeparableAndGate() {
        List<TrainingExample> andData = List.of(
                new TrainingExample("00", 1, 0, new double[]{0, 0}),
                new TrainingExample("01", 2, 0, new double[]{0, 1}),
                new TrainingExample("10", 3, 0, new double[]{1, 0}),
                new TrainingExample("11", 4, 1, new double[]{1, 1})
        );

        Perceptron p = new Perceptron(2);
        p.fit(andData, 0.1, 30);

        EvaluationMetrics metrics = p.evaluate(andData);
        assertEquals(1.0, metrics.accuracy(), 1e-9);
    }

    @Test
    void singlePerceptronCannotSolveNonLinearXor() {
        List<TrainingExample> xorData = List.of(
                new TrainingExample("00", 1, 0, new double[]{0, 0}),
                new TrainingExample("01", 2, 1, new double[]{0, 1}),
                new TrainingExample("10", 3, 1, new double[]{1, 0}),
                new TrainingExample("11", 4, 0, new double[]{1, 1})
        );

        Perceptron p = new Perceptron(2);
        p.fit(xorData, 0.1, 50);

        EvaluationMetrics metrics = p.evaluate(xorData);
        assertTrue(metrics.accuracy() < 1.0, "Single perceptron cannot separate XOR cleanly");
    }
}
