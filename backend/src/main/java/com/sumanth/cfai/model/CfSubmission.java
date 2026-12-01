package com.sumanth.cfai.model;

public record CfSubmission(
        long submissionId,
        String handle,
        String problemKey,
        int contestId,
        String problemIndex,
        String verdict,
        String programmingLanguage,
        long creationTimeSeconds,
        int timeConsumedMillis,
        long memoryConsumedBytes,
        String participantType
) {}
