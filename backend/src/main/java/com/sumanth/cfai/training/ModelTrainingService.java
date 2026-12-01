package com.sumanth.cfai.training;

import com.sumanth.cfai.data.CfRepository;
import com.sumanth.cfai.data.FeatureExtractor;
import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.EvaluationMetrics;
import com.sumanth.cfai.model.Perceptron;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.TrainingExample;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class ModelTrainingService {

    private final CfRepository repository;
    private final FeatureExtractor featureExtractor;

    public record TrainingReport(
            String handle,
            String[] featureNames,
            double[] weights,
            double bias,
            double learningRate,
            int epochsRequested,
            int epochsRun,
            int totalEpisodes,
            int trainSize,
            int testSize,
            EvaluationMetrics trainMetrics,
            EvaluationMetrics testMetrics,
            List<Perceptron.EpochLog> epochLogs,
            String modelLimitationNote
    ) {}

    public ModelTrainingService(CfRepository repository, FeatureExtractor featureExtractor) {
        this.repository = repository;
        this.featureExtractor = featureExtractor;
    }

    public TrainingReport trainForUser(String handle, double learningRate, int epochs) {
        UserProfile profile = repository.findUser(handle)
                .orElseThrow(() -> new IllegalStateException("Please sync user first: " + handle));

        List<CfSubmission> subs = repository.findSubmissionsChronological(profile.handle());
        List<RatingChange> ratings = repository.findRatingHistoryChronological(profile.handle());
        Map<String, CfProblem> problems = repository.findAllProblemsAsMap();

        long now = Instant.now().getEpochSecond();
        List<TrainingExample> allExamples = featureExtractor.buildTrainingDataset(subs, ratings, problems, now);

        if (allExamples.size() < 5) {
            throw new IllegalStateException(
                    "Need at least 5 rated problem episodes to train Perceptron (found " + allExamples.size() + ").");
        }

        repository.replaceTrainingExamples(profile.handle(), allExamples);

        // Chronological 80 / 20 split to prevent future leakage
        int splitIdx = Math.max(1, (int) Math.floor(allExamples.size() * 0.8));
        if (splitIdx >= allExamples.size()) {
            splitIdx = allExamples.size() - 1;
        }
        List<TrainingExample> trainSet = allExamples.subList(0, splitIdx);
        List<TrainingExample> testSet = allExamples.subList(splitIdx, allExamples.size());

        Perceptron perceptron = new Perceptron(Perceptron.FEATURE_NAMES.length);
        List<Perceptron.EpochLog> logs = perceptron.fit(trainSet, learningRate, epochs);

        EvaluationMetrics trainMetrics = perceptron.evaluate(trainSet);
        EvaluationMetrics testMetrics = perceptron.evaluate(testSet);

        CfRepository.SavedModel saved = new CfRepository.SavedModel(
                profile.handle().toLowerCase() + "::perceptron-v1",
                profile.handle(),
                perceptron.getWeights(),
                perceptron.getBias(),
                learningRate,
                epochs,
                trainMetrics.accuracy(),
                testMetrics.accuracy(),
                testMetrics.precision(),
                testMetrics.recall(),
                testMetrics.majorityBaselineAccuracy(),
                trainSet.size(),
                testSet.size(),
                now
        );
        repository.saveModel(saved);

        return new TrainingReport(
                profile.handle(),
                Perceptron.FEATURE_NAMES,
                perceptron.getWeights(),
                perceptron.getBias(),
                learningRate,
                epochs,
                logs.size(),
                allExamples.size(),
                trainSet.size(),
                testSet.size(),
                trainMetrics,
                testMetrics,
                logs,
                "A single-layer perceptron uses a linear decision boundary (z >= 0) and returns a binary class, not a calibrated probability."
        );
    }
}
