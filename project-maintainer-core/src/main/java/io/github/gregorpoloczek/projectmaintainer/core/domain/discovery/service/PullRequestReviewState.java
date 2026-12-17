package io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service;

/**
 * Overall review state of a pull request, derived from the reviews of all its participants.
 */
public enum PullRequestReviewState {
    /**
     * Nobody has approved the pull request or requested changes yet.
     */
    PENDING,
    /**
     * At least one participant has approved the pull request, and nobody has requested changes.
     */
    APPROVED,
    /**
     * At least one participant has requested changes (regardless of any approvals).
     */
    CHANGES_REQUESTED
}
