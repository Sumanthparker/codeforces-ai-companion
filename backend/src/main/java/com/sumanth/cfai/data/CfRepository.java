package com.sumanth.cfai.data;

import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.TrainingExample;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CfRepository {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public record SavedModel(
            String modelId,
            String handle,
            double[] weights,
            double bias,
            double learningRate,
            int epochs,
            double trainAccuracy,
            double testAccuracy,
            double testPrecision,
            double testRecall,
            double baselineAccuracy,
            int trainSize,
            int testSize,
            long trainedAtSeconds
    ) {}

    public CfRepository(JdbcTemplate jdbcTemplate, JsonMapper jsonMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
    }

    public void saveUser(UserProfile user) {
        jdbcTemplate.update("""
            INSERT INTO users (handle, current_rating, max_rating, rank, max_rank, avatar_url, last_synced_epoch)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(handle) DO UPDATE SET
                current_rating = excluded.current_rating,
                max_rating = excluded.max_rating,
                rank = excluded.rank,
                max_rank = excluded.max_rank,
                avatar_url = excluded.avatar_url,
                last_synced_epoch = excluded.last_synced_epoch
        """, user.handle(), user.currentRating(), user.maxRating(), user.rank(),
                user.maxRank(), user.avatarUrl(), user.lastSyncedEpoch());
    }

    public Optional<UserProfile> findUser(String handle) {
        List<UserProfile> rows = jdbcTemplate.query("""
            SELECT handle, current_rating, max_rating, rank, max_rank, avatar_url, last_synced_epoch
            FROM users WHERE LOWER(handle) = LOWER(?)
        """, (rs, rowNum) -> new UserProfile(
                rs.getString("handle"),
                rs.getInt("current_rating"),
                rs.getInt("max_rating"),
                rs.getString("rank"),
                rs.getString("max_rank"),
                rs.getString("avatar_url"),
                rs.getLong("last_synced_epoch")
        ), handle);
        return rows.stream().findFirst();
    }

    @Transactional
    public void upsertProblems(List<CfProblem> problems, boolean overwriteSolvedCount) {
        String sql = overwriteSolvedCount
                ? """
                  INSERT INTO problems (problem_key, contest_id, problem_index, name, rating, tags_json, solved_count)
                  VALUES (?, ?, ?, ?, ?, ?, ?)
                  ON CONFLICT(problem_key) DO UPDATE SET
                      name = excluded.name,
                      rating = COALESCE(excluded.rating, problems.rating),
                      tags_json = excluded.tags_json,
                      solved_count = excluded.solved_count
                  """
                : """
                  INSERT INTO problems (problem_key, contest_id, problem_index, name, rating, tags_json, solved_count)
                  VALUES (?, ?, ?, ?, ?, ?, ?)
                  ON CONFLICT(problem_key) DO UPDATE SET
                      name = excluded.name,
                      rating = COALESCE(excluded.rating, problems.rating),
                      tags_json = CASE WHEN problems.tags_json = '[]' THEN excluded.tags_json ELSE problems.tags_json END
                  """;

        jdbcTemplate.batchUpdate(sql, problems, 500, (ps, p) -> {
            ps.setString(1, p.problemKey());
            ps.setInt(2, p.contestId());
            ps.setString(3, p.problemIndex());
            ps.setString(4, p.name());
            if (p.rating() != null) {
                ps.setInt(5, p.rating());
            } else {
                ps.setNull(5, java.sql.Types.INTEGER);
            }
            ps.setString(6, jsonMapper.writeValueAsString(p.tags()));
            ps.setInt(7, p.solvedCount());
        });
    }

    @Transactional
    public void upsertSubmissions(List<CfSubmission> submissions) {
        String sql = """
            INSERT OR IGNORE INTO submissions (
                submission_id, handle, problem_key, contest_id, problem_index,
                verdict, programming_language, creation_time_seconds,
                time_consumed_millis, memory_consumed_bytes, participant_type
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;
        jdbcTemplate.batchUpdate(sql, submissions, 500, (ps, s) -> {
            ps.setLong(1, s.submissionId());
            ps.setString(2, s.handle());
            ps.setString(3, s.problemKey());
            ps.setInt(4, s.contestId());
            ps.setString(5, s.problemIndex());
            ps.setString(6, s.verdict());
            ps.setString(7, s.programmingLanguage());
            ps.setLong(8, s.creationTimeSeconds());
            ps.setInt(9, s.timeConsumedMillis());
            ps.setLong(10, s.memoryConsumedBytes());
            ps.setString(11, s.participantType());
        });
    }

    @Transactional
    public void upsertRatingHistory(List<RatingChange> changes) {
        String sql = """
            INSERT INTO rating_history (
                handle, contest_id, contest_name, rank, old_rating, new_rating, rating_update_time_seconds
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(handle, contest_id) DO UPDATE SET
                contest_name = excluded.contest_name,
                rank = excluded.rank,
                old_rating = excluded.old_rating,
                new_rating = excluded.new_rating,
                rating_update_time_seconds = excluded.rating_update_time_seconds
        """;
        jdbcTemplate.batchUpdate(sql, changes, 200, (ps, r) -> {
            ps.setString(1, r.handle());
            ps.setInt(2, r.contestId());
            ps.setString(3, r.contestName());
            ps.setInt(4, r.rank());
            ps.setInt(5, r.oldRating());
            ps.setInt(6, r.newRating());
            ps.setLong(7, r.ratingUpdateTimeSeconds());
        });
    }

    public Long findLatestSubmissionId(String handle) {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(submission_id) FROM submissions WHERE LOWER(handle) = LOWER(?)",
                Long.class,
                handle
        );
    }

    public List<CfSubmission> findSubmissionsChronological(String handle) {
        return jdbcTemplate.query("""
            SELECT submission_id, handle, problem_key, contest_id, problem_index,
                   verdict, programming_language, creation_time_seconds,
                   time_consumed_millis, memory_consumed_bytes, participant_type
            FROM submissions
            WHERE LOWER(handle) = LOWER(?)
            ORDER BY creation_time_seconds ASC, submission_id ASC
        """, (rs, rowNum) -> new CfSubmission(
                rs.getLong("submission_id"),
                rs.getString("handle"),
                rs.getString("problem_key"),
                rs.getInt("contest_id"),
                rs.getString("problem_index"),
                rs.getString("verdict"),
                rs.getString("programming_language"),
                rs.getLong("creation_time_seconds"),
                rs.getInt("time_consumed_millis"),
                rs.getLong("memory_consumed_bytes"),
                rs.getString("participant_type")
        ), handle);
    }

    public List<RatingChange> findRatingHistoryChronological(String handle) {
        return jdbcTemplate.query("""
            SELECT handle, contest_id, contest_name, rank, old_rating, new_rating, rating_update_time_seconds
            FROM rating_history
            WHERE LOWER(handle) = LOWER(?)
            ORDER BY rating_update_time_seconds ASC
        """, (rs, rowNum) -> new RatingChange(
                rs.getString("handle"),
                rs.getInt("contest_id"),
                rs.getString("contest_name"),
                rs.getInt("rank"),
                rs.getInt("old_rating"),
                rs.getInt("new_rating"),
                rs.getLong("rating_update_time_seconds")
        ), handle);
    }

    public Optional<CfProblem> findProblem(String problemKey) {
        List<CfProblem> rows = jdbcTemplate.query("""
            SELECT problem_key, contest_id, problem_index, name, rating, tags_json, solved_count
            FROM problems WHERE UPPER(problem_key) = UPPER(?)
        """, (rs, rowNum) -> mapProblem(rs), problemKey);
        return rows.stream().findFirst();
    }

    public Map<String, CfProblem> findAllProblemsAsMap() {
        List<CfProblem> list = jdbcTemplate.query("""
            SELECT problem_key, contest_id, problem_index, name, rating, tags_json, solved_count
            FROM problems
        """, (rs, rowNum) -> mapProblem(rs));

        Map<String, CfProblem> map = new HashMap<>(list.size() * 2);
        for (CfProblem p : list) {
            map.put(p.problemKey(), p);
        }
        return map;
    }

    public List<CfProblem> findRatedProblemsBetween(int minRating, int maxRating, int limit) {
        return jdbcTemplate.query("""
            SELECT problem_key, contest_id, problem_index, name, rating, tags_json, solved_count
            FROM problems
            WHERE rating IS NOT NULL AND rating BETWEEN ? AND ?
            ORDER BY solved_count DESC
            LIMIT ?
        """, (rs, rowNum) -> mapProblem(rs), minRating, maxRating, limit);
    }

    public Optional<String> getMetadata(String key) {
        List<String> rows = jdbcTemplate.query(
                "SELECT meta_value FROM app_metadata WHERE meta_key = ?",
                (rs, rowNum) -> rs.getString("meta_value"),
                key
        );
        return rows.stream().findFirst();
    }

    public void setMetadata(String key, String value) {
        jdbcTemplate.update("""
            INSERT INTO app_metadata (meta_key, meta_value) VALUES (?, ?)
            ON CONFLICT(meta_key) DO UPDATE SET meta_value = excluded.meta_value
        """, key, value);
    }

    @Transactional
    public void replaceTrainingExamples(String handle, List<TrainingExample> examples) {
        jdbcTemplate.update("DELETE FROM training_examples WHERE LOWER(handle) = LOWER(?)", handle);
        long now = Instant.now().getEpochSecond();
        jdbcTemplate.batchUpdate("""
            INSERT INTO training_examples (
                handle, problem_key, attempt_start_seconds, label,
                f_difficulty, f_tag_familiarity, f_similar_rating_success,
                f_similar_experience, f_recent_performance, created_at_seconds
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, examples, 300, (ps, ex) -> {
            ps.setString(1, handle);
            ps.setString(2, ex.problemKey());
            ps.setLong(3, ex.attemptStartSeconds());
            ps.setInt(4, ex.label());
            ps.setDouble(5, ex.features()[0]);
            ps.setDouble(6, ex.features()[1]);
            ps.setDouble(7, ex.features()[2]);
            ps.setDouble(8, ex.features()[3]);
            ps.setDouble(9, ex.features()[4]);
            ps.setLong(10, now);
        });
    }

    public void saveModel(SavedModel model) {
        jdbcTemplate.update("""
            INSERT INTO model_weights (
                model_id, handle, weights_json, bias, learning_rate, epochs,
                train_accuracy, test_accuracy, test_precision, test_recall,
                baseline_accuracy, train_size, test_size, trained_at_seconds
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(model_id) DO UPDATE SET
                weights_json = excluded.weights_json,
                bias = excluded.bias,
                learning_rate = excluded.learning_rate,
                epochs = excluded.epochs,
                train_accuracy = excluded.train_accuracy,
                test_accuracy = excluded.test_accuracy,
                test_precision = excluded.test_precision,
                test_recall = excluded.test_recall,
                baseline_accuracy = excluded.baseline_accuracy,
                train_size = excluded.train_size,
                test_size = excluded.test_size,
                trained_at_seconds = excluded.trained_at_seconds
        """, model.modelId(), model.handle(), jsonMapper.writeValueAsString(model.weights()),
                model.bias(), model.learningRate(), model.epochs(),
                model.trainAccuracy(), model.testAccuracy(), model.testPrecision(), model.testRecall(),
                model.baselineAccuracy(), model.trainSize(), model.testSize(), model.trainedAtSeconds());
    }

    public Optional<SavedModel> findModel(String handle) {
        String modelId = handle.toLowerCase() + "::perceptron-v1";
        List<SavedModel> rows = jdbcTemplate.query("""
            SELECT * FROM model_weights WHERE model_id = ?
        """, (rs, rowNum) -> {
            JsonNode wNode = jsonMapper.readTree(rs.getString("weights_json"));
            double[] w = new double[wNode.size()];
            for (int i = 0; i < wNode.size(); i++) {
                w[i] = wNode.get(i).asDouble();
            }
            return new SavedModel(
                    rs.getString("model_id"),
                    rs.getString("handle"),
                    w,
                    rs.getDouble("bias"),
                    rs.getDouble("learning_rate"),
                    rs.getInt("epochs"),
                    rs.getDouble("train_accuracy"),
                    rs.getDouble("test_accuracy"),
                    rs.getDouble("test_precision"),
                    rs.getDouble("test_recall"),
                    rs.getDouble("baseline_accuracy"),
                    rs.getInt("train_size"),
                    rs.getInt("test_size"),
                    rs.getLong("trained_at_seconds")
            );
        }, modelId);
        return rows.stream().findFirst();
    }

    public void logPrediction(String handle, String problemKey, double rawZ, int predictedLabel, double[] features) {
        jdbcTemplate.update("""
            INSERT INTO prediction_logs (handle, problem_key, raw_score_z, predicted_label, features_json, created_at_seconds)
            VALUES (?, ?, ?, ?, ?, ?)
        """, handle, problemKey, rawZ, predictedLabel,
                jsonMapper.writeValueAsString(features), Instant.now().getEpochSecond());
    }

    private CfProblem mapProblem(java.sql.ResultSet rs) throws java.sql.SQLException {
        Integer rating = rs.getObject("rating") != null ? rs.getInt("rating") : null;
        String tagsJson = rs.getString("tags_json");
        List<String> tags = parseTags(tagsJson);
        return new CfProblem(
                rs.getString("problem_key"),
                rs.getInt("contest_id"),
                rs.getString("problem_index"),
                rs.getString("name"),
                rating,
                tags,
                rs.getInt("solved_count")
        );
    }

    private List<String> parseTags(String tagsJson) {
        List<String> tags = new ArrayList<>();
        if (tagsJson == null || tagsJson.isBlank()) {
            return tags;
        }
        JsonNode node = jsonMapper.readTree(tagsJson);
        if (node.isArray()) {
            for (JsonNode n : node) {
                tags.add(n.asString(""));
            }
        }
        return tags;
    }
}
