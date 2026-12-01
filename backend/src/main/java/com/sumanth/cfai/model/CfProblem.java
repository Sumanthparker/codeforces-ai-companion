package com.sumanth.cfai.model;

import java.util.List;

public record CfProblem(
        String problemKey,
        int contestId,
        String problemIndex,
        String name,
        Integer rating,
        List<String> tags,
        int solvedCount
) {}
