package com.sumanth.cfai.api;

import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class CodeforcesApiClient {

    private static final String BASE_URL = "https://codeforces.com/api/";
    private static final long MIN_INTERVAL_MS = 2100L;

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final Object rateLimitLock = new Object();
    private long lastRequestEpochMs = 0L;

    public CodeforcesApiClient(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();
    }

    public UserProfile fetchUserInfo(String handle) {
        String encoded = encode(handle);
        JsonNode result = callApi("user.info?handles=" + encoded);
        if (!result.isArray() || result.isEmpty()) {
            throw new CodeforcesApiException("User not found: " + handle);
        }
        JsonNode user = result.get(0);
        return new UserProfile(
                user.path("handle").asString(handle),
                user.path("rating").asInt(0),
                user.path("maxRating").asInt(0),
                user.path("rank").asString("unrated"),
                user.path("maxRank").asString("unrated"),
                user.path("titlePhoto").asString(""),
                Instant.now().getEpochSecond()
        );
    }

    public List<RatingChange> fetchUserRating(String handle) {
        JsonNode result = callApi("user.rating?handle=" + encode(handle));
        List<RatingChange> changes = new ArrayList<>();
        if (result.isArray()) {
            for (JsonNode item : result) {
                changes.add(new RatingChange(
                        handle,
                        item.path("contestId").asInt(),
                        item.path("contestName").asString(""),
                        item.path("rank").asInt(0),
                        item.path("oldRating").asInt(0),
                        item.path("newRating").asInt(0),
                        item.path("ratingUpdateTimeSeconds").asLong(0L)
                ));
            }
        }
        return changes;
    }

    public record SubmissionFetchResult(List<CfSubmission> submissions, List<CfProblem> embeddedProblems) {}

    public SubmissionFetchResult fetchUserStatus(String handle, int from, int count) {
        String endpoint = String.format("user.status?handle=%s&from=%d&count=%d", encode(handle), from, count);
        JsonNode result = callApi(endpoint);

        List<CfSubmission> submissions = new ArrayList<>();
        Map<String, CfProblem> problemMap = new HashMap<>();

        if (result.isArray()) {
            for (JsonNode sub : result) {
                JsonNode prob = sub.path("problem");
                int contestId = prob.path("contestId").asInt(sub.path("contestId").asInt(0));
                String index = prob.path("index").asString("");
                if (contestId <= 0 || index.isEmpty()) {
                    continue;
                }
                String problemKey = contestId + index;

                submissions.add(new CfSubmission(
                        sub.path("id").asLong(),
                        handle,
                        problemKey,
                        contestId,
                        index,
                        sub.path("verdict").asString("UNKNOWN"),
                        sub.path("programmingLanguage").asString("Unknown"),
                        sub.path("creationTimeSeconds").asLong(0L),
                        sub.path("timeConsumedMillis").asInt(0),
                        sub.path("memoryConsumedBytes").asLong(0L),
                        sub.path("author").path("participantType").asString("PRACTICE")
                ));

                if (!problemMap.containsKey(problemKey)) {
                    Integer rating = prob.hasNonNull("rating") ? prob.get("rating").asInt() : null;
                    List<String> tags = new ArrayList<>();
                    JsonNode tagsNode = prob.path("tags");
                    if (tagsNode.isArray()) {
                        for (JsonNode t : tagsNode) {
                            tags.add(t.asString(""));
                        }
                    }
                    problemMap.put(problemKey, new CfProblem(
                            problemKey,
                            contestId,
                            index,
                            prob.path("name").asString(problemKey),
                            rating,
                            tags,
                            0
                    ));
                }
            }
        }
        return new SubmissionFetchResult(submissions, new ArrayList<>(problemMap.values()));
    }

    public List<CfProblem> fetchProblemsetProblems() {
        JsonNode result = callApi("problemset.problems");
        JsonNode problemsNode = result.path("problems");
        JsonNode statsNode = result.path("problemStatistics");

        Map<String, Integer> solvedCounts = new HashMap<>();
        if (statsNode.isArray()) {
            for (JsonNode stat : statsNode) {
                int cid = stat.path("contestId").asInt(0);
                String idx = stat.path("index").asString("");
                if (cid > 0 && !idx.isEmpty()) {
                    solvedCounts.put(cid + idx, stat.path("solvedCount").asInt(0));
                }
            }
        }

        List<CfProblem> problems = new ArrayList<>();
        if (problemsNode.isArray()) {
            for (JsonNode p : problemsNode) {
                int cid = p.path("contestId").asInt(0);
                String idx = p.path("index").asString("");
                if (cid <= 0 || idx.isEmpty()) {
                    continue;
                }
                String key = cid + idx;
                Integer rating = p.hasNonNull("rating") ? p.get("rating").asInt() : null;
                List<String> tags = new ArrayList<>();
                JsonNode tagsNode = p.path("tags");
                if (tagsNode.isArray()) {
                    for (JsonNode t : tagsNode) {
                        tags.add(t.asString(""));
                    }
                }
                problems.add(new CfProblem(
                        key,
                        cid,
                        idx,
                        p.path("name").asString(key),
                        rating,
                        tags,
                        solvedCounts.getOrDefault(key, 0)
                ));
            }
        }
        return problems;
    }

    private JsonNode callApi(String endpointAndQuery) {
        enforceRateLimit();
        URI uri = URI.create(BASE_URL + endpointAndQuery);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new CodeforcesApiException("HTTP " + response.statusCode() + " from Codeforces API: " + endpointAndQuery);
            }
            JsonNode root = jsonMapper.readTree(response.body());
            String status = root.path("status").asString("");
            if (!"OK".equals(status)) {
                String comment = root.path("comment").asString("Unknown Codeforces API error");
                throw new CodeforcesApiException("Codeforces API returned FAILED: " + comment);
            }
            return root.path("result");
        } catch (IOException e) {
            throw new CodeforcesApiException("Network error calling Codeforces API: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CodeforcesApiException("Interrupted calling Codeforces API", e);
        }
    }

    private void enforceRateLimit() {
        synchronized (rateLimitLock) {
            long now = System.currentTimeMillis();
            long elapsed = now - lastRequestEpochMs;
            if (elapsed < MIN_INTERVAL_MS) {
                try {
                    Thread.sleep(MIN_INTERVAL_MS - elapsed);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            lastRequestEpochMs = System.currentTimeMillis();
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
