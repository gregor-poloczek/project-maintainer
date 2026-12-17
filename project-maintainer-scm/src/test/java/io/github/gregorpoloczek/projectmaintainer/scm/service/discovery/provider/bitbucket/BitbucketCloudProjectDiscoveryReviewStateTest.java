package io.github.gregorpoloczek.projectmaintainer.scm.service.discovery.provider.bitbucket;

import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequestReviewState;
import io.github.gregorpoloczek.projectmaintainer.scm.service.discovery.provider.bitbucket.client.model.V2Participant;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.gregorpoloczek.projectmaintainer.scm.service.discovery.provider.bitbucket.BitbucketCloudProjectDiscovery.toReviewState;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how the review state of a pull request is derived from the reviews of its participants.
 */
class BitbucketCloudProjectDiscoveryReviewStateTest {

    @Test
    void isPending_withoutParticipants() {
        // participants are missing when they have not been requested
        assertThat(toReviewState(null)).isEqualTo(PullRequestReviewState.PENDING);
        assertThat(toReviewState(List.of())).isEqualTo(PullRequestReviewState.PENDING);
    }

    @Test
    void isPending_whenNobodyHasReviewedYet() {
        assertThat(toReviewState(List.of(participant(false, null), participant(false, null))))
                .isEqualTo(PullRequestReviewState.PENDING);
    }

    @Test
    void isApproved_whenApprovedByAParticipant() {
        assertThat(toReviewState(List.of(participant(false, null), participant(true, "approved"))))
                .isEqualTo(PullRequestReviewState.APPROVED);
    }

    @Test
    void isApproved_whenOnlyTheApprovedFlagIsSet() {
        assertThat(toReviewState(List.of(participant(true, null))))
                .isEqualTo(PullRequestReviewState.APPROVED);
    }

    @Test
    void isChangesRequested_evenIfApprovedByOthers() {
        assertThat(toReviewState(List.of(participant(true, "approved"), participant(false, "changes_requested"))))
                .isEqualTo(PullRequestReviewState.CHANGES_REQUESTED);
    }

    private static V2Participant participant(boolean approved, String state) {
        return new V2Participant().role("REVIEWER").approved(approved).state(state);
    }
}
