package com.sumanth.cfai.data;

import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Service
public class AnalyticsService {

    private final CfRepository repository;

    public record TopicStat(String tag, int attempted, int solved, double solveRate) {}
    public record DifficultyBucket(int ratingBucket, int attempted, int solved, double solveRate) {}

    public record AnalyticsDashboard(
            UserProfile profile,
            int totalSubmissions,
            int acceptedSubmissions,
            double submissionSuccessRate,
            int distinctProblemsAttempted,
            int distinctProblemsSolved,
            double avgAttemptsBeforeAcceptance,
            double recentProblemSolveRate,
            List<TopicStat> strongestTopics,
            List<TopicStat> weakestTopics,
            List<TopicStat> allTopics,
            List<DifficultyBucket> difficultyBreakdown,
            List<RatingChange> ratingProgression
    ) {}

    public AnalyticsService(CfRepository repository) {
        this.repository = repository;
    }

    public AnalyticsDashboard buildDashboard(String handle) {
        UserProfile profile = repository.findUser(handle)
                .orElseThrow(() -> new IllegalStateException("User not synced yet: " + handle));

        List<CfSubmission> subs = repository.findSubmissionsChronological(profile.handle());
        List<RatingChange> ratings = repository.findRatingHistoryChronological(profile.handle());
        Map<String, CfProblem> problems = repository.findAllProblemsAsMap();

        int totalSubs = subs.size();
        int acceptedSubs = 0;

        Map<String, Integer> attemptsBeforeAc = new LinkedHashMap<>();
        Set<String> solvedProblems = new HashSet<>();
        Set<String> attemptedProblems = new HashSet<>();
        List<String> recentOrder = new ArrayList<>();

        Map<String, Set<String>> tagAttempted = new HashMap<>();
        Map<String, Set<String>> tagSolved = new HashMap<>();

        Map<Integer, Set<String>> bucketAttempted = new TreeMap<>();
        Map<Integer, Set<String>> bucketSolved = new TreeMap<>();

        for (CfSubmission s : subs) {
            String key = s.problemKey();
            boolean isAc = "OK".equals(s.verdict());
            if (isAc) {
                acceptedSubs++;
            }

            if (attemptedProblems.add(key)) {
                recentOrder.add(key);
            }

            if (!solvedProblems.contains(key)) {
                attemptsBeforeAc.merge(key, 1, Integer::sum);
                if (isAc) {
                    solvedProblems.add(key);
                }
            }

            CfProblem p = problems.get(key);
            if (p != null) {
                if (p.tags() != null) {
                    for (String tag : p.tags()) {
                        tagAttempted.computeIfAbsent(tag, k -> new HashSet<>()).add(key);
                        if (isAc) {
                            tagSolved.computeIfAbsent(tag, k -> new HashSet<>()).add(key);
                        }
                    }
                }
                if (p.rating() != null) {
                    int bucket = (p.rating() / 200) * 200;
                    bucketAttempted.computeIfAbsent(bucket, k -> new HashSet<>()).add(key);
                    if (isAc) {
                        bucketSolved.computeIfAbsent(bucket, k -> new HashSet<>()).add(key);
                    }
                }
            }
        }

        double avgAttempts = 0.0;
        if (!solvedProblems.isEmpty()) {
            int sumAttempts = 0;
            for (String key : solvedProblems) {
                sumAttempts += attemptsBeforeAc.getOrDefault(key, 1);
            }
            avgAttempts = (double) sumAttempts / solvedProblems.size();
        }

        int recentCount = Math.min(20, recentOrder.size());
        int recentSolved = 0;
        for (int i = recentOrder.size() - recentCount; i < recentOrder.size(); i++) {
            if (solvedProblems.contains(recentOrder.get(i))) {
                recentSolved++;
            }
        }
        double recentSolveRate = recentCount == 0 ? 0.0 : (double) recentSolved / recentCount;

        List<TopicStat> allTopics = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : tagAttempted.entrySet()) {
            String tag = entry.getKey();
            int att = entry.getValue().size();
            int sol = tagSolved.getOrDefault(tag, Set.of()).size();
            allTopics.add(new TopicStat(tag, att, sol, att == 0 ? 0.0 : (double) sol / att));
        }

        List<TopicStat> qualifiedTopics = allTopics.stream()
                .filter(t -> t.attempted() >= 3)
                .toList();
        List<TopicStat> pool = qualifiedTopics.isEmpty() ? allTopics : qualifiedTopics;

        List<TopicStat> strongest = pool.stream()
                .sorted(Comparator.comparingDouble(TopicStat::solveRate).reversed()
                        .thenComparingInt(TopicStat::solved).reversed())
                .limit(5)
                .toList();

        List<TopicStat> weakest = pool.stream()
                .sorted(Comparator.comparingDouble(TopicStat::solveRate)
                        .thenComparing(Comparator.comparingInt(TopicStat::attempted).reversed()))
                .limit(5)
                .toList();

        allTopics.sort(Comparator.comparingInt(TopicStat::attempted).reversed());

        List<DifficultyBucket> diffBuckets = new ArrayList<>();
        for (Map.Entry<Integer, Set<String>> e : bucketAttempted.entrySet()) {
            int att = e.getValue().size();
            int sol = bucketSolved.getOrDefault(e.getKey(), Set.of()).size();
            diffBuckets.add(new DifficultyBucket(e.getKey(), att, sol, att == 0 ? 0.0 : (double) sol / att));
        }

        double subSuccessRate = totalSubs == 0 ? 0.0 : (double) acceptedSubs / totalSubs;

        return new AnalyticsDashboard(
                profile,
                totalSubs,
                acceptedSubs,
                subSuccessRate,
                attemptedProblems.size(),
                solvedProblems.size(),
                avgAttempts,
                recentSolveRate,
                strongest,
                weakest,
                allTopics,
                diffBuckets,
                ratings
        );
    }
}
