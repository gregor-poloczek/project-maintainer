package io.github.gregorpoloczek.projectmaintainer.integrationtests.support;

import io.github.gregorpoloczek.projectmaintainer.core.common.repository.GenericProjectRelatableRepository;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.ProjectDiscovery;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.ProjectDiscoveryContext;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequest;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequestReviewState;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.scm.service.discovery.provider.bitbucket.BitbucketCloudProjectDiscovery;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.eclipse.jgit.api.Git;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class IntegrationTestFileSystemProjectDiscovery implements ProjectDiscovery<IntegrationTestFileSystemProjectConnection> {
    AtomicInteger nextId = new AtomicInteger(1);

    private GenericProjectRelatableRepository<List<PullRequest>> pullRequests = new GenericProjectRelatableRepository<>();

    public void reset() {
        this.pullRequests.deleteAll();
    }

    @Override
    public boolean supports(String type) {
        return IntegrationTestFileSystemProjectConnection.TYPE.equals(type);
    }

    @Override
    public void discoverProjects(ProjectDiscoveryContext<IntegrationTestFileSystemProjectConnection> context) {

        IntegrationTestFileSystemProjectConnection connection = context.getConnection();
        List<Path> remoteRepositories = connection.getRemoteRepositories();

        for (Path remoteRepository : remoteRepositories) {
            String defaultBranch;
            try (Git git = Git.open(remoteRepository.toFile())) {
                // the current branch will be the default branch (a bit optimistic, might fail in some scenario eventually)
                defaultBranch = git.getRepository().getBranch();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            String repositoryName = remoteRepository.getFileName().toString();
            context.discovered(b -> b
                    .fqpn(FQPN.of(repositoryName))
                    .name(repositoryName)
                    .defaultBranch(defaultBranch)
                    .uri(remoteRepository.toUri())
            );
        }
    }

    @Override
    public List<PullRequest> getOpenPullRequests(ProjectRelatable projectRelatable) {
        return new ArrayList<>(this.pullRequests.find(projectRelatable).orElse(List.of()));
    }

    @Override
    public PullRequest createPullRequest(ProjectRelatable projectRelatable, PullRequestCreation pullRequestCreation) {
        // TODO [Patching] prüfung, ob bereits ein entsprechender PR existiert?
        ArrayList<PullRequest> newValue =
                new ArrayList<>(this.pullRequests.find(projectRelatable).orElse(new ArrayList<>()));

        PullRequest pullRequest = BitbucketCloudProjectDiscovery.PullRequestImpl.builder().id(nextId.getAndIncrement())
                .title(pullRequestCreation.getTitle())
                .browserLink("https://www.google.de")
                .sourceBranchName(pullRequestCreation.getSourceBranchName())
                .targetBranchName(pullRequestCreation.getTargetBranchName())
                .reviewState(PullRequestReviewState.PENDING)
                .build();
        newValue.add(pullRequest);
        this.pullRequests.save(projectRelatable, newValue);

        return pullRequest;
    }

    @Override
    public void closePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        // closing removes the pull request from the open ones
        List<PullRequest> remaining = new ArrayList<>(this.pullRequests.find(projectRelatable).orElse(List.of()));
        remaining.removeIf(pR -> pR.getId().equals(pullRequest.getId()));
        this.pullRequests.save(projectRelatable, remaining);
    }

    @Override
    public boolean isPullRequestMergeable(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        return true;
    }

    @Override
    public void mergePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        // merging removes the pull request from the open ones (the branches are not merged in the remote repository)
        this.closePullRequest(projectRelatable, pullRequest);
    }
}
