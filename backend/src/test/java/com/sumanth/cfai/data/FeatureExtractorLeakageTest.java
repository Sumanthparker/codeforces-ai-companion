package com.sumanth.cfai.data;

import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.TrainingExample;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FeatureExtractorLeakageTest {

    @Test
    void futureSolvesDoNotLeakIntoPastTrainingExamples() {
        FeatureExtractor extractor = new FeatureExtractor(7);

        CfProblem p1 = new CfProblem("100A", 100, "A", "Early DP", 1200, List.of("dp"), 1000);
        CfProblem p2 = new CfProblem("200A", 200, "A", "Later DP", 1200, List.of("dp"), 1000);
        Map<String, CfProblem> problems = Map.of("100A", p1, "200A", p2);

        List<RatingChange> ratings = List.of(
                new RatingChange("Sumanth_019", 50, "Round 50", 500, 1200, 1200, 100L),
                new RatingChange("Sumanth_019", 150, "Round 150", 100, 1200, 1800, 20000L)
        );

        List<CfSubmission> subs = List.of(
                new CfSubmission(1L, "Sumanth_019", "100A", 100, "A", "OK", "Java", 1000L, 100, 1024, "PRACTICE"),
                new CfSubmission(2L, "Sumanth_019", "200A", 200, "A", "OK", "Java", 30000L, 100, 1024, "PRACTICE")
        );

        List<TrainingExample> examples = extractor.buildTrainingDataset(subs, ratings, problems, 2_000_000L);
        assertEquals(2, examples.size());

        TrainingExample first = examples.get(0);
        TrainingExample second = examples.get(1);

        // At t=1000 (first problem), user has 0 prior DP solves and rating 1200 -> relative difficulty = 0.5
        assertEquals(0.5, first.features()[0], 1e-6);
        assertEquals(0.5, first.features()[1], 1e-6); // Laplace (0+1)/(0+2) = 0.5
        assertEquals(0.0, first.features()[3], 1e-6); // 0 prior experience

        // At t=30000 (second problem), user has rating 1800 and 1 prior DP solve
        assertTrue(second.features()[0] < 0.5); // 1200 - 1800 < 0 -> easier!
        assertTrue(second.features()[1] > 0.5); // Laplace (1+1)/(1+2) = 0.667
        assertTrue(second.features()[3] > 0.0); // >0 prior DP experience
    }
}
