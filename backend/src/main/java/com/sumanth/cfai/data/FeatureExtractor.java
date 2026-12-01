package com.sumanth.cfai.data;

import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.TrainingExample;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extracts normalized [0.0, 1.0] numerical features chronologically with zero future data leakage.
 *
 * Feature vector x = [x0, x1, x2, x3, x4]:
 *   x0: Relative difficulty = clamp((problemRating - userRatingAtTime + 800) / 1600, 0, 1)
 *   x1: Tag familiarity     = average Laplace-smoothed prior solve rate across problem's tags
 *   x2: Similar-rating rate = Laplace-smoothed prior solve rate on problems within +/-200 rating
 *   x3: Prior tag experience= log-scaled count of previously solved problems sharing a tag
 *   x4: Recent form         = Laplace-smoothed solve rate on the last 15 distinct problems before t
 */
@Component
public class FeatureExtractor {

    private final long observationWindowSeconds;

    public FeatureExtractor(@Value("${cfai.observation-window-days:7}") long observationWindowDays) {
        this.observationWindowSeconds = observationWindowDays * 86400L;
    }

    public static class ChronologicalState {
        private final List<RatingChange> ratingChanges;
        private int ratingPtr = 0;
        private int currentRating = 1200; // Default initial ability before first rated contest

        private final Set<String> attemptedProblems = new HashSet<>();
        private final Set<String> solvedProblems = new HashSet<>();

        private final Map<String, Set<String>> tagAttempted = new HashMap<>();
        private final Map<String, Set<String>> tagSolved = new HashMap<>();

        private final List<AttemptedMeta> priorProblemOutcomes = new ArrayList<>();
        private final Deque<String> recentProblemOrder = new ArrayDeque<>();
        private final Map<String, Boolean> recentProblemSolved = new HashMap<>();

        private record AttemptedMeta(String problemKey, Integer rating, boolean solved) {}

        public ChronologicalState(List<RatingChange> ratingChanges) {
            this.ratingChanges = ratingChanges;
        }

        public void advanceRatingsBefore(long timestampSeconds) {
            while (ratingPtr < ratingChanges.size()
                    && ratingChanges.get(ratingPtr).ratingUpdateTimeSeconds() < timestampSeconds) {
                currentRating = ratingChanges.get(ratingPtr).newRating();
                ratingPtr++;
            }
        }

        public void recordSubmission(CfSubmission sub, CfProblem problem) {
            advanceRatingsBefore(sub.creationTimeSeconds());

            String key = sub.problemKey();
            boolean isAc = "OK".equals(sub.verdict());

            if (attemptedProblems.add(key)) {
                Integer r = problem != null ? problem.rating() : null;
                priorProblemOutcomes.add(new AttemptedMeta(key, r, isAc));
                recentProblemOrder.addLast(key);
                recentProblemSolved.put(key, isAc);
                while (recentProblemOrder.size() > 15) {
                    String removed = recentProblemOrder.removeFirst();
                    recentProblemSolved.remove(removed);
                }
            } else if (isAc && !solvedProblems.contains(key)) {
                // Upgrade existing attempted problem status to solved at the time of AC
                for (int i = priorProblemOutcomes.size() - 1; i >= 0; i--) {
                    AttemptedMeta m = priorProblemOutcomes.get(i);
                    if (m.problemKey().equals(key)) {
                        priorProblemOutcomes.set(i, new AttemptedMeta(key, m.rating(), true));
                        break;
                    }
                }
                if (recentProblemSolved.containsKey(key)) {
                    recentProblemSolved.put(key, true);
                }
            }

            if (problem != null && problem.tags() != null) {
                for (String tag : problem.tags()) {
                    tagAttempted.computeIfAbsent(tag, k -> new HashSet<>()).add(key);
                    if (isAc) {
                        tagSolved.computeIfAbsent(tag, k -> new HashSet<>()).add(key);
                    }
                }
            }

            if (isAc) {
                solvedProblems.add(key);
            }
        }

        public int getCurrentRating() {
            return currentRating;
        }
    }

    /**
     * Builds leak-free chronological TrainingExamples from a user's submission history.
     */
    public List<TrainingExample> buildTrainingDataset(
            List<CfSubmission> chronologicalSubmissions,
            List<RatingChange> chronologicalRatings,
            Map<String, CfProblem> problemsByKey,
            long nowEpochSeconds
    ) {
        // First pass: find each problem's first attempt timestamp and earliest AC timestamp
        Map<String, Long> firstAttemptTime = new HashMap<>();
        Map<String, Long> firstAcTime = new HashMap<>();

        for (CfSubmission s : chronologicalSubmissions) {
            firstAttemptTime.putIfAbsent(s.problemKey(), s.creationTimeSeconds());
            if ("OK".equals(s.verdict())) {
                firstAcTime.putIfAbsent(s.problemKey(), s.creationTimeSeconds());
            }
        }

        ChronologicalState state = new ChronologicalState(chronologicalRatings);
        Set<String> emittedEpisodes = new HashSet<>();
        List<TrainingExample> dataset = new ArrayList<>();

        for (CfSubmission s : chronologicalSubmissions) {
            String key = s.problemKey();
            CfProblem problem = problemsByKey.get(key);

            if (!emittedEpisodes.contains(key)) {
                emittedEpisodes.add(key);
                long tStart = firstAttemptTime.get(key);
                Long tAc = firstAcTime.get(key);

                boolean solvedWithinWindow = tAc != null && (tAc - tStart) <= observationWindowSeconds;
                boolean windowClosed = (nowEpochSeconds - tStart) >= observationWindowSeconds;

                // Include if solved within window OR if the 7-day window has closed without an AC
                if ((solvedWithinWindow || windowClosed) && problem != null && problem.rating() != null) {
                    state.advanceRatingsBefore(tStart);
                    double[] features = extractFeaturesFromState(state, problem);
                    int label = solvedWithinWindow ? 1 : 0;
                    dataset.add(new TrainingExample(key, tStart, label, features));
                }
            }

            // Only update state AFTER extracting features for this episode start
            state.recordSubmission(s, problem);
        }

        return dataset;
    }

    /**
     * Replays all historical data up to "now" and extracts features for a target problem.
     */
    public double[] extractLiveFeatures(
            List<CfSubmission> chronologicalSubmissions,
            List<RatingChange> chronologicalRatings,
            Map<String, CfProblem> problemsByKey,
            CfProblem targetProblem,
            Integer fallbackRating
    ) {
        ChronologicalState state = buildStateUpToNow(chronologicalSubmissions, chronologicalRatings, problemsByKey);
        if (state.getCurrentRating() == 1200 && fallbackRating != null && fallbackRating > 0) {
            // If no rated contests synced, fall back to profile rating
            return extractFeaturesFromStateWithRating(state, targetProblem, fallbackRating);
        }
        return extractFeaturesFromState(state, targetProblem);
    }

    public ChronologicalState buildStateUpToNow(
            List<CfSubmission> chronologicalSubmissions,
            List<RatingChange> chronologicalRatings,
            Map<String, CfProblem> problemsByKey
    ) {
        ChronologicalState state = new ChronologicalState(chronologicalRatings);
        for (CfSubmission s : chronologicalSubmissions) {
            state.recordSubmission(s, problemsByKey.get(s.problemKey()));
        }
        state.advanceRatingsBefore(Instant.now().getEpochSecond() + 1);
        return state;
    }

    public double[] extractFeaturesFromState(ChronologicalState state, CfProblem targetProblem) {
        return extractFeaturesFromStateWithRating(state, targetProblem, state.getCurrentRating());
    }

    private double[] extractFeaturesFromStateWithRating(
            ChronologicalState state,
            CfProblem targetProblem,
            int userRating
    ) {
        int problemRating = targetProblem.rating() != null ? targetProblem.rating() : userRating;

        // 1. Relative difficulty in [0, 1] (0.5 means problem rating == user rating)
        double fDifficulty = clamp((problemRating - userRating + 800.0) / 1600.0, 0.0, 1.0);

        // 2. Tag familiarity (Laplace-smoothed prior solve rate across problem tags)
        List<String> tags = targetProblem.tags() != null ? targetProblem.tags() : List.of();
        double fTagFamiliarity;
        Set<String> relatedSolved = new HashSet<>();
        if (tags.isEmpty()) {
            fTagFamiliarity = 0.5;
        } else {
            double sumRate = 0.0;
            for (String tag : tags) {
                int att = state.tagAttempted.getOrDefault(tag, Set.of()).size();
                Set<String> solSet = state.tagSolved.getOrDefault(tag, Set.of());
                relatedSolved.addAll(solSet);
                sumRate += (solSet.size() + 1.0) / (att + 2.0);
            }
            fTagFamiliarity = sumRate / tags.size();
        }

        // 3. Historical success rate within +/-200 rating band
        int bandAttempts = 0;
        int bandSolved = 0;
        for (ChronologicalState.AttemptedMeta m : state.priorProblemOutcomes) {
            if (m.rating() != null && Math.abs(m.rating() - problemRating) <= 200) {
                bandAttempts++;
                if (m.solved()) {
                    bandSolved++;
                }
            }
        }
        double fSimilarRatingSuccess = (bandSolved + 1.0) / (bandAttempts + 2.0);

        // 4. Prior experience volume with matching tags (log-scaled up to 50 solved problems)
        double fSimilarExperience = Math.min(1.0, Math.log1p(relatedSolved.size()) / Math.log1p(50.0));

        // 5. Recent form (Laplace-smoothed solve rate across last 15 distinct attempted problems)
        int recentTotal = state.recentProblemSolved.size();
        int recentSolvedCount = 0;
        for (Boolean solved : state.recentProblemSolved.values()) {
            if (Boolean.TRUE.equals(solved)) {
                recentSolvedCount++;
            }
        }
        double fRecentForm = (recentSolvedCount + 1.0) / (recentTotal + 2.0);

        return new double[]{
                fDifficulty,
                fTagFamiliarity,
                fSimilarRatingSuccess,
                fSimilarExperience,
                fRecentForm
        };
    }

    private double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
