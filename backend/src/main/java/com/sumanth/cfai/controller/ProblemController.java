package com.sumanth.cfai.controller;

import com.sumanth.cfai.prediction.PredictionService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class ProblemController {

    private final PredictionService predictionService;

    public ProblemController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @GetMapping("/problems/{handle}/{contestId}/{index}")
    public PredictionService.ProblemIntelligence analyzeProblem(
            @PathVariable String handle,
            @PathVariable int contestId,
            @PathVariable String index
    ) {
        return predictionService.analyzeProblem(handle, contestId, index);
    }

    @GetMapping("/recommendations/{handle}")
    public List<PredictionService.RecommendedProblem> recommendations(
            @PathVariable String handle,
            @RequestParam(defaultValue = "5") int limit
    ) {
        return predictionService.recommendProblems(handle, limit);
    }
}
