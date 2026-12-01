package com.sumanth.cfai.controller;

import com.sumanth.cfai.data.CfRepository;
import com.sumanth.cfai.model.Perceptron;
import com.sumanth.cfai.training.ModelTrainingService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/ml")
@CrossOrigin(origins = "*")
public class MlController {

    private final ModelTrainingService trainingService;
    private final CfRepository repository;

    public MlController(ModelTrainingService trainingService, CfRepository repository) {
        this.trainingService = trainingService;
        this.repository = repository;
    }

    @PostMapping("/train/{handle}")
    public ModelTrainingService.TrainingReport train(
            @PathVariable String handle,
            @RequestParam(defaultValue = "0.05") double learningRate,
            @RequestParam(defaultValue = "50") int epochs
    ) {
        return trainingService.trainForUser(handle, learningRate, epochs);
    }

    @GetMapping("/status/{handle}")
    public Map<String, Object> status(@PathVariable String handle) {
        return repository.findModel(handle)
                .<Map<String, Object>>map(m -> {
                    Map<String, Object> res = new LinkedHashMap<>();
                    res.put("trained", true);
                    res.put("handle", m.handle());
                    res.put("featureNames", Perceptron.FEATURE_NAMES);
                    res.put("weights", m.weights());
                    res.put("bias", m.bias());
                    res.put("learningRate", m.learningRate());
                    res.put("epochs", m.epochs());
                    res.put("trainAccuracy", m.trainAccuracy());
                    res.put("testAccuracy", m.testAccuracy());
                    res.put("testPrecision", m.testPrecision());
                    res.put("testRecall", m.testRecall());
                    res.put("baselineAccuracy", m.baselineAccuracy());
                    res.put("trainSize", m.trainSize());
                    res.put("testSize", m.testSize());
                    res.put("trainedAtSeconds", m.trainedAtSeconds());
                    return res;
                })
                .orElseGet(() -> Map.of("trained", false, "handle", handle));
    }
}
