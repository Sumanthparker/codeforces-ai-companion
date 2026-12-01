package com.sumanth.cfai.model;

public record RatingChange(
        String handle,
        int contestId,
        String contestName,
        int rank,
        int oldRating,
        int newRating,
        long ratingUpdateTimeSeconds
) {}
