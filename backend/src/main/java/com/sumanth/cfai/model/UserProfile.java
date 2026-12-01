package com.sumanth.cfai.model;

public record UserProfile(
        String handle,
        int currentRating,
        int maxRating,
        String rank,
        String maxRank,
        String avatarUrl,
        long lastSyncedEpoch
) {}
