package com.sumanth.cfai.data;

import com.sumanth.cfai.api.CodeforcesApiClient;
import com.sumanth.cfai.model.CfProblem;
import com.sumanth.cfai.model.CfSubmission;
import com.sumanth.cfai.model.RatingChange;
import com.sumanth.cfai.model.UserProfile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class CodeforcesSyncService {

    private static final String META_PROBLEMSET_SYNC = "problemset_last_sync_epoch";
    private static final int PAGE_SIZE = 1000;

    private final CodeforcesApiClient apiClient;
    private final CfRepository repository;
    private final long problemsetCacheSeconds;

    public record SyncSummary(
            String handle,
            UserProfile userProfile,
            int newSubmissionsSaved,
            int totalSubmissionsInDb,
            int ratingContestsSynced,
            int problemsetProblemsSynced,
            boolean usedCachedProblemset
    ) {}

    public CodeforcesSyncService(
            CodeforcesApiClient apiClient,
            CfRepository repository,
            @Value("${cfai.problemset-cache-hours:12}") long cacheHours
    ) {
        this.apiClient = apiClient;
        this.repository = repository;
        this.problemsetCacheSeconds = cacheHours * 3600L;
    }

    public SyncSummary syncUser(String handle, boolean forceRefreshProblemset) {
        UserProfile profile = apiClient.fetchUserInfo(handle);
        repository.saveUser(profile);

        List<RatingChange> ratings = apiClient.fetchUserRating(profile.handle());
        repository.upsertRatingHistory(ratings);

        Long latestStoredId = repository.findLatestSubmissionId(profile.handle());
        List<CfSubmission> newSubs = new ArrayList<>();
        List<CfProblem> embeddedProblems = new ArrayList<>();

        int from = 1;
        while (true) {
            CodeforcesApiClient.SubmissionFetchResult page =
                    apiClient.fetchUserStatus(profile.handle(), from, PAGE_SIZE);
            embeddedProblems.addAll(page.embeddedProblems());

            if (page.submissions().isEmpty()) {
                break;
            }

            boolean hitExisting = false;
            for (CfSubmission s : page.submissions()) {
                if (latestStoredId != null && s.submissionId() <= latestStoredId) {
                    hitExisting = true;
                    break;
                }
                newSubs.add(s);
            }

            if (hitExisting || page.submissions().size() < PAGE_SIZE) {
                break;
            }
            from += PAGE_SIZE;
        }

        if (!embeddedProblems.isEmpty()) {
            repository.upsertProblems(embeddedProblems, false);
        }
        if (!newSubs.isEmpty()) {
            repository.upsertSubmissions(newSubs);
        }

        int problemsetSyncedCount = 0;
        boolean usedCachedProblemset = true;
        long now = Instant.now().getEpochSecond();
        long lastProblemsetSync = repository.getMetadata(META_PROBLEMSET_SYNC)
                .map(Long::parseLong)
                .orElse(0L);

        if (forceRefreshProblemset || (now - lastProblemsetSync) > problemsetCacheSeconds) {
            List<CfProblem> allProblems = apiClient.fetchProblemsetProblems();
            repository.upsertProblems(allProblems, true);
            repository.setMetadata(META_PROBLEMSET_SYNC, String.valueOf(now));
            problemsetSyncedCount = allProblems.size();
            usedCachedProblemset = false;
        }

        int totalInDb = repository.findSubmissionsChronological(profile.handle()).size();
        return new SyncSummary(
                profile.handle(),
                profile,
                newSubs.size(),
                totalInDb,
                ratings.size(),
                problemsetSyncedCount,
                usedCachedProblemset
        );
    }
}
