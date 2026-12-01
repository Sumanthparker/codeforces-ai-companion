package com.sumanth.cfai.data;

import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class DatabaseInitializer {

    private final JdbcTemplate jdbcTemplate;

    public DatabaseInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(Path.of("./data"));

        jdbcTemplate.execute("PRAGMA journal_mode=WAL;");
        jdbcTemplate.execute("PRAGMA foreign_keys=ON;");

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS users (
                handle TEXT PRIMARY KEY,
                current_rating INTEGER NOT NULL,
                max_rating INTEGER NOT NULL,
                rank TEXT NOT NULL,
                max_rank TEXT NOT NULL,
                avatar_url TEXT,
                last_synced_epoch INTEGER NOT NULL
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS problems (
                problem_key TEXT PRIMARY KEY,
                contest_id INTEGER NOT NULL,
                problem_index TEXT NOT NULL,
                name TEXT NOT NULL,
                rating INTEGER,
                tags_json TEXT NOT NULL,
                solved_count INTEGER NOT NULL DEFAULT 0
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS submissions (
                submission_id INTEGER PRIMARY KEY,
                handle TEXT NOT NULL,
                problem_key TEXT NOT NULL,
                contest_id INTEGER NOT NULL,
                problem_index TEXT NOT NULL,
                verdict TEXT NOT NULL,
                programming_language TEXT,
                creation_time_seconds INTEGER NOT NULL,
                time_consumed_millis INTEGER NOT NULL,
                memory_consumed_bytes INTEGER NOT NULL,
                participant_type TEXT
            );
        """);

        jdbcTemplate.execute("""
            CREATE INDEX IF NOT EXISTS idx_submissions_handle_time
            ON submissions(handle, creation_time_seconds);
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS rating_history (
                handle TEXT NOT NULL,
                contest_id INTEGER NOT NULL,
                contest_name TEXT NOT NULL,
                rank INTEGER NOT NULL,
                old_rating INTEGER NOT NULL,
                new_rating INTEGER NOT NULL,
                rating_update_time_seconds INTEGER NOT NULL,
                PRIMARY KEY (handle, contest_id)
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS app_metadata (
                meta_key TEXT PRIMARY KEY,
                meta_value TEXT NOT NULL
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS training_examples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                handle TEXT NOT NULL,
                problem_key TEXT NOT NULL,
                attempt_start_seconds INTEGER NOT NULL,
                label INTEGER NOT NULL,
                f_difficulty REAL NOT NULL,
                f_tag_familiarity REAL NOT NULL,
                f_similar_rating_success REAL NOT NULL,
                f_similar_experience REAL NOT NULL,
                f_recent_performance REAL NOT NULL,
                created_at_seconds INTEGER NOT NULL
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS model_weights (
                model_id TEXT PRIMARY KEY,
                handle TEXT NOT NULL,
                weights_json TEXT NOT NULL,
                bias REAL NOT NULL,
                learning_rate REAL NOT NULL,
                epochs INTEGER NOT NULL,
                train_accuracy REAL NOT NULL,
                test_accuracy REAL NOT NULL,
                test_precision REAL NOT NULL,
                test_recall REAL NOT NULL,
                baseline_accuracy REAL NOT NULL,
                train_size INTEGER NOT NULL,
                test_size INTEGER NOT NULL,
                trained_at_seconds INTEGER NOT NULL
            );
        """);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS prediction_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                handle TEXT NOT NULL,
                problem_key TEXT NOT NULL,
                raw_score_z REAL NOT NULL,
                predicted_label INTEGER NOT NULL,
                features_json TEXT NOT NULL,
                created_at_seconds INTEGER NOT NULL
            );
        """);
    }
}
