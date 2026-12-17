package io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;

import java.util.List;

import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.ProjectConnection;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.NotImplementedException;

public interface ProjectDiscovery<T extends ProjectConnection> {

    boolean supports(String type);

    void discoverProjects(ProjectDiscoveryContext<T> context);

    default void closePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        throw new NotImplementedException("Pull request closing not implemented");
    }

    @Builder
    @RequiredArgsConstructor
    @FieldDefaults(makeFinal = true, level = AccessLevel.PRIVATE)
    @Getter
    class PullRequestCreation {

        @NonNull
        String sourceBranchName;
        @NonNull
        String targetBranchName;
        @NonNull
        String title;
    }


    default PullRequest createPullRequest(ProjectRelatable projectRelatable,
                                          PullRequestCreation pullRequestCreation) {
        throw new NotImplementedException("Pull request creation not implemented.");
    }

    default List<PullRequest> getOpenPullRequests(ProjectRelatable projectRelatable) {
        throw new NotImplementedException("Pull request loading not implemented.");
    }

    /**
     * Returns whether the current user may merge the given pull request right now (e.g. permissions, required
     * approvals, merge checks and conflicts allow it).
     */
    default boolean isPullRequestMergeable(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        throw new NotImplementedException("Pull request mergeability check not implemented.");
    }

    default void mergePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        throw new NotImplementedException("Pull request merging not implemented.");
    }

}
