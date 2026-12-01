package com.sumanth.cfai.prediction;

import com.sumanth.cfai.data.AnalyticsService;
import com.sumanth.cfai.data.CfRepository;
import com.sumanth.cfai.data.FeatureExtractor;
import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.Perceptron;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class PredictionService {

    private final CfRepository repository;
    private final FeatureExtractor featureExtractor;
    private final AnalyticsService analyticsService;

    public record FeatureContribution(String name, double value, double weight, double contribution) {}

    public record PredictionOutput(
            boolean modelTrained,
            Integer predictedLabel,
            Double rawScoreZ,
            String summary,
            String calibrationDisclaimer,
            List<FeatureContribution> featureBreakdown
    ) {}

    public record ProblemIntelligence(
            String problemKey,
            String name,
            Integer rating,
            List<String> tags,
            int previousAttempts,
            boolean alreadySolved,
            double similarRatingSuccessRate,
            Map<String, Double> topicSolveRates,
            String relativeDifficulty,
            List<String> insights,
            PredictionOutput prediction
    ) {}

    public record RecommendedProblem(
            String problemKey,
            String name,
            Integer rating,
            List<String> tags,
            String reason,
            Integer perceptronLabel,
            Double perceptronScoreZ,
            String url
    ) {}

    public PredictionService(
            CfRepository repository,
            FeatureExtractor featureExtractor,
            AnalyticsService analyticsService
    ) {
        this.repository = repository;
        this.featureExtractor = featureExtractor;
        this.analyticsService = analyticsService;
    }

    public ProblemIntelligence analyzeProblem(String handle, int contestId, String index) {
        String problemKey = contestId + index;
        UserProfile profile = repository.findUser(handle)
                .orElseThrow(() -> new IllegalStateException("Please sync user first: " + handle));

        CfProblem problem = repository.findProblem(problemKey)
                .orElse(new CfProblem(problemKey, contestId, index, "Problem " + problemKey, null, List.of(), 0));

        List<CfSubmission> subs = repository.findSubmissionsChronological(profile.handle());
        List<RatingChange> ratings = repository.findRatingHistoryChronological(profile.handle());
        Map<String, CfProblem> allProblems = repository.findAllProblemsAsMap();

        int attempts = 0;
        boolean solved = false;
        for (CfSubmission s : subs) {
            if (s.problemKey().equalsIgnoreCase(problemKey)) {
                attempts++;
                if ("OK".equals(s.verdict())) {
                    solved = true;
                }
            }
        }

        double[] features = featureExtractor.extractLiveFeatures(
                subs, ratings, allProblems, problem, profile.currentRating());

        AnalyticsService.AnalyticsDashboard dash = analyticsService.buildDashboard(profile.handle());
        Map<String, Double> topicRates = new HashMap<>();
        for (AnalyticsService.TopicStat t : dash.allTopics()) {
            if (problem.tags().contains(t.tag())) {
                topicRates.put(t.tag(), t.solveRate());
            }
        }

        String relativeDiff = describeRelativeDifficulty(problem.rating(), profile.currentRating());
        List<String> insights = buildInsights(problem, profile, attempts, solved, features, topicRates);

        Optional<CfRepository.SavedModel> savedModelOpt = repository.findModel(profile.handle());
        PredictionOutput prediction;
        if (savedModelOpt.isPresent()) {
            CfRepository.SavedModel m = savedModelOpt.get();
            Perceptron perceptron = new Perceptron(m.weights(), m.bias());
            double z = perceptron.weightedSum(features);
            int label = perceptron.activate(z);

            List<FeatureContribution> breakdown = new ArrayList<>();
            for (int i = 0; i < features.length; i++) {
                breakdown.add(new FeatureContribution(
                        Perceptron.FEATURE_NAMES[i],
                        features[i],
                        m.weights()[i],
                        features[i] * m.weights()[i]
                ));
            }
            repository.logPrediction(profile.handle(), problemKey, z, label, features);

            String summary = label == 1
                    ? "Likely to solve within 7 days (linear score z >= 0)"
                    : "Challenging: predicted < 7-day solve unlikely (z < 0)";

            prediction = new PredictionOutput(
                    true,
                    label,
                    z,
                    summary,
                    "Note: Raw perceptron score z is a distance from the linear boundary, not a calibrated probability.",
                    breakdown
            );
        } else {
            List<FeatureContribution> breakdown = new ArrayList<>();
            for (int i = 0; i < features.length; i++) {
                breakdown.add(new FeatureContribution(Perceptron.FEATURE_NAMES[i], features[i], 0.0, 0.0));
            }
            prediction = new PredictionOutput(
                    false,
                    null,
                    null,
                    "Model not trained yet. Click 'Train Perceptron' in the Model tab.",
                    "Train the Perceptron on your history to generate predictions.",
                    breakdown
            );
        }

        return new ProblemIntelligence(
                problem.problemKey(),
                problem.name(),
                problem.rating(),
                problem.tags(),
                attempts,
                solved,
                features[2], // historical success rate at similar rating
                topicRates,
                relativeDiff,
                insights,
                prediction
        );
    }

    public List<RecommendedProblem> recommendProblems(String handle, int limit) {
        UserProfile profile = repository.findUser(handle)
                .orElseThrow(() -> new IllegalStateException("Please sync user first: " + handle));

        AnalyticsService.AnalyticsDashboard dash = analyticsService.buildDashboard(profile.handle());
        List<CfSubmission> subs = repository.findSubmissionsChronological(profile.handle());
        List<RatingChange> ratings = repository.findRatingHistoryChronological(profile.handle());
        Map<String, CfProblem> allProblems = repository.findAllProblemsAsMap();

        Set<String> solvedKeys = new HashSet<>();
        for (CfSubmission s : subs) {
            if ("OK".equals(s.verdict())) {
                solvedKeys.add(s.problemKey());
            }
        }

        int baseRating = profile.currentRating() > 0 ? profile.currentRating() : 1000;
        int minRating = Math.max(800, ((baseRating - 100) / 100) * 100);
        int maxRating = ((baseRating + 250) / 100) * 100;

        Set<String> weakTags = new HashSet<>();
        for (AnalyticsService.TopicStat t : dash.weakestTopics()) {
            weakTags.add(t.tag());
        }

        List<CfProblem> candidates = repository.findRatedProblemsBetween(minRating, maxRating, 250);
        Optional<CfRepository.SavedModel> modelOpt = repository.findModel(profile.handle());
        Perceptron perceptron = modelOpt.map(m -> new Perceptron(m.weights(), m.bias())).orElse(null);
        FeatureExtractor.ChronologicalState currentState =
                featureExtractor.buildStateUpToNow(subs, ratings, allProblems);

        record ScoredCandidate(RecommendedProblem rec, double rankScore) {}
        List<ScoredCandidate> scored = new ArrayList<>();

        for (CfProblem p : candidates) {
            if (solvedKeys.contains(p.problemKey())) {
                continue;
            }
            List<String> matchedWeak = p.tags().stream().filter(weakTags::contains).toList();
            double[] f = featureExtractor.extractFeaturesFromState(currentState, p);

            Integer label = null;
            Double z = null;
            if (perceptron != null) {
                z = perceptron.weightedSum(f);
                label = perceptron.activate(z);
            }

            // Prefer problems targeting weak topics in the growth zone [baseRating, baseRating + 200]
            double growthBonus = (p.rating() != null && p.rating() >= baseRating && p.rating() <= baseRating + 200) ? 1.5 : 0.5;
            double weakBonus = matchedWeak.size() * 2.0;
            double mlBonus = z != null ? Math.max(-1.0, Math.min(1.5, z)) : 0.0;
            double totalScore = growthBonus + weakBonus + mlBonus;

            String reason = matchedWeak.isEmpty()
                    ? String.format("Optimal growth rating (%d vs your %d)", p.rating(), baseRating)
                    : String.format("Targets weak topic(s): %s at rating %d", String.join(", ", matchedWeak), p.rating());

            String url = String.format("https://codeforces.com/problemset/problem/%d/%s", p.contestId(), p.problemIndex());
            scored.add(new ScoredCandidate(
                    new RecommendedProblem(p.problemKey(), p.name(), p.rating(), p.tags(), reason, label, z, url),
                    totalScore
            ));
        }

        return scored.stream()
                .sorted(Comparator.comparingDouble(ScoredCandidate::rankScore).reversed())
                .limit(limit)
                .map(ScoredCandidate::rec)
                .toList();
    }

    private String describeRelativeDifficulty(Integer problemRating, int userRating) {
        if (problemRating == null || userRating <= 0) {
            return "Unknown (rating unavailable)";
        }
        int delta = problemRating - userRating;
        if (delta <= -300) return "Comfort Zone (" + delta + ")";
        if (delta <= -100) return "Accessible (" + delta + ")";
        if (delta <= 150) return "Target Growth Zone (" + (delta >= 0 ? "+" : "") + delta + ")";
        if (delta <= 350) return "Stretch Challenge (+" + delta + ")";
        return "Hard Reach (+" + delta + ")";
    }

    private List<String> buildInsights(
            CfProblem p,
            UserProfile profile,
            int attempts,
            boolean solved,
            double[] features,
            Map<String, Double> topicRates
    ) {
        List<String> insights = new ArrayList<>();
        if (solved) {
            insights.add("You have already solved this problem (" + attempts + " total submission(s)).");
        } else if (attempts > 0) {
            insights.add("Previously attempted " + attempts + " time(s) without AC yet — review edge cases.");
        } else {
            insights.add("Fresh problem: no prior submissions recorded.");
        }

        if (p.rating() != null && profile.currentRating() > 0) {
            int delta = p.rating() - profile.currentRating();
            if (delta >= 100 && delta <= 250) {
                insights.add("Ideal practice difficulty (+" + delta + " above your current rating).");
            } else if (delta > 300) {
                insights.add("High difficulty gap (+" + delta + "); consider breaking subproblems down first.");
            }
        }

        topicRates.entrySet().stream()
                .min(Map.Entry.comparingByValue())
                .ifPresent(weakest -> {
                    if (weakest.getValue() < 0.5) {
                        insights.add(String.format("Weak topic alert: '%s' solve rate is %.0f%%.",
                                weakest.getKey(), weakest.getValue() * 100));
                    }
                });

        insights.add(String.format("Recent form (last 15 problems): %.0f%% smoothed solve rate.", features[4] * 100));
        return insights;
    }
}
