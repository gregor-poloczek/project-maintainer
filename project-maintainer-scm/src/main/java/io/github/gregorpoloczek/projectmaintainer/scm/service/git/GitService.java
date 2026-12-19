package io.github.gregorpoloczek.projectmaintainer.scm.service.git;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgress.State;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationFailedException;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationInterruptedException;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgressListener;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.ProjectDiscovery;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.ProjectDiscovery.PullRequestCreation;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequest;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.Project;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLock;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.ProjectConnection;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.facets.GitUsernamePasswordCredentialsFacet;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.WorkspaceService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.facets.BelongsToProjectConnection;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopy;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand.ListMode;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.NoHeadException;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.submodule.SubmoduleWalk;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.stereotype.Service;

import static java.util.stream.Collectors.toCollection;

@Service
@Slf4j
@RequiredArgsConstructor
public class GitService {

    private final List<ProjectDiscovery<?>> projectDiscoveries;
    private final WorkspaceService workspaceService;
    private final ProjectService projectService;

    public PullResult pull(@NonNull WorkingCopy workingCopy, ProjectOperationProgressListener<PullResult> progressListener) {
        progressListener.onProgress(ProjectOperationProgress.<PullResult>builder().fqpn(workingCopy.getFQPN())
                .state(State.SCHEDULED)
                .message("Pulling ...")
                .build());

        try {
            PullResult result = pullInternal(workingCopy, progressListener);
            progressListener.onProgress(ProjectOperationProgress.<PullResult>builder().fqpn(workingCopy.getFQPN())
                    .state(State.DONE)
                    .progressCurrent(1)
                    .progressTotal(1)
                    .result(result)
                    .build());
            return result;
        } catch (Exception e) {
            log.error("Pulling failed.", e);
            ProjectOperationProgress<PullResult> progress = ProjectOperationProgress.<PullResult>builder().fqpn(workingCopy.getFQPN())
                    .throwable(e)
                    .state(State.FAILED)
                    .build();
            progressListener.onProgress(progress);
            throw new ProjectOperationFailedException(progress, e);
        }
    }

    private @NonNull PullResult pullInternal(@NonNull WorkingCopy workingCopy, ProjectOperationProgressListener<PullResult> progressListener) throws Exception {
        try (var _ = lockOf(workingCopy).lockForWriting(ProjectFeature.GIT, progressListener)) {
            final File directory = workingCopy.getDirectory();
            // TODO [Working-Copy] configure transport not to not use credentials at the first attempt
            try (Git git = Git.open(directory)) {
                log.info("Pulling \"{}\".", directory);

                var p = this.createGitActionContext(workingCopy, git)
                        .command(Git::pull)
                        .setProgressMonitor(new BlockingGitOperationProgressMonitor<>(progressListener, workingCopy.getFQPN()))
                        .call();

                log.info("Pulled \"{}\" successfully.", directory);
                return new PullResult(Commit.of((RevCommit) p.getMergeResult().getNewHead()));
            }
        }
    }


    public CloneResult clone(@NonNull final WorkingCopy workingCopy, ProjectOperationProgressListener<CloneResult> progressListener) {
        // a working copy existing before must never be removed, not even if cloning is interrupted
        final boolean existedBefore = workingCopy.getDirectory().exists();
        try {
            progressListener.onProgress(ProjectOperationProgress.<CloneResult>builder().fqpn(workingCopy.getFQPN())
                    .state(State.SCHEDULED)
                    .message("Cloning ...")
                    .build());

            CloneResult result = cloneInternal(workingCopy, progressListener);
            progressListener.onProgress(ProjectOperationProgress.<CloneResult>builder().fqpn(workingCopy.getFQPN())
                    .state(OperationProgress.State.DONE)
                    .progressCurrent(1)
                    .progressTotal(1)
                    .result(result)
                    .build());
            return result;
        } catch (Exception e) {
            // the interruption is wrapped by JGit, hence it is searched in the causes
            boolean interrupted = ExceptionUtils.throwableOfType(e, ProjectOperationInterruptedException.class) != null;
            if (interrupted && !existedBefore) {
                this.removePartialWorkingCopy(workingCopy);
            }

            ProjectOperationProgress<CloneResult> progress = ProjectOperationProgress.<CloneResult>builder().fqpn(workingCopy.getFQPN())
                    .throwable(e)
                    .state(State.FAILED)
                    .build();
            progressListener.onProgress(progress);
            throw new ProjectOperationFailedException(progress, e);
        }
    }


    private void removePartialWorkingCopy(WorkingCopy workingCopy) {
        log.info("Cloning \"{}\" has been interrupted, removing partially cloned working copy.", workingCopy.getFQPN());
        try {
            FileUtils.deleteDirectory(workingCopy.getDirectory());
        } catch (IOException e) {
            log.error("Could not remove partially cloned working copy at {}.", workingCopy.getDirectory(), e);
        }
    }

    private @NonNull CloneResult cloneInternal(@NonNull WorkingCopy workingCopy, ProjectOperationProgressListener<CloneResult> progressListener) {
        try (var _ = lockOf(workingCopy).lockForWriting(ProjectFeature.GIT, progressListener)) {
            final File directory = workingCopy.getDirectory();
            final URI uri = workingCopy.getURI();
            if (directory.exists()) {
                log.error("Project \"{}\" has already been cloned", workingCopy.getFQPN());
                throw new IllegalStateException("Project already cloned");
            }

            final CredentialsProvider credentialProvider = getCredentialsProvider(workingCopy);

            try {
                log.info("Cloning \"{}\".", workingCopy.getFQPN());
                Git.cloneRepository().setURI(uri.toString())
                        .setDirectory(directory)
                        .setCredentialsProvider(credentialProvider)
                        .setProgressMonitor(new BlockingGitOperationProgressMonitor<>(progressListener, workingCopy.getFQPN()))
                        .call().close();

                final Optional<Commit> commit =
                        this.getLatestCommitHash(workingCopy);

                final String currentBranch =
                        this.getCurrentBranch(workingCopy);

                log.info("Cloned \"{}\" successfully.", workingCopy.getFQPN());
                return new CloneResult(commit.orElse(null), currentBranch);
            } catch (GitAPIException e) {
                log.error("Cloning failed.", e);
                throw new IllegalStateException(e);
            }
        }
    }

    private Optional<Commit> getLatestCommitHash(@NonNull final WorkingCopy workingCopy) {
        try (Git git = Git.open(workingCopy.getDirectory())) {
            RevCommit latestCommit = git.
                    log().
                    setMaxCount(1).
                    call().
                    iterator().
                    next();

            return Optional.of(Commit.of(latestCommit));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoHeadException e) {
            return Optional.empty();
        } catch (GitAPIException e) {
            throw new IllegalStateException(e);
        }
    }

    private String getCurrentBranch(WorkingCopy workingCopy) {
        try (Git git = Git.open(workingCopy.getDirectory())) {
            return git.getRepository().getBranch();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * Returns the open pull requests of the given project.
     */
    public List<PullRequest> findOpenPullRequests(ProjectRelatable projectRelatable) {
        return getProjectDiscovery(projectRelatable).getOpenPullRequests(projectRelatable);
    }

    /**
     * Creates a pull request for the given project.
     */
    public PullRequest createPullRequest(ProjectRelatable projectRelatable, PullRequestCreation pullRequestCreation) {
        return getProjectDiscovery(projectRelatable).createPullRequest(projectRelatable, pullRequestCreation);
    }

    private ProjectLock lockOf(ProjectRelatable projectRelatable) {
        return this.projectService.require(projectRelatable).requireFacet(ProjectLock.class);
    }

    private ProjectDiscovery<?> getProjectDiscovery(ProjectRelatable projectRelatable) {
        String type = this.projectService.require(projectRelatable).getFacet(BelongsToProjectConnection.class).get().getProjectConnection().getType();
        return projectDiscoveries.stream()
                .filter(pD -> pD.supports(type))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No project discovery found for %s".formatted(type)));
    }

    /**
     * Returns whether the current user may merge the given pull request of the given project right now.
     */
    public boolean isPullRequestMergeable(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        return getProjectDiscovery(projectRelatable).isPullRequestMergeable(projectRelatable, pullRequest);
    }

    /**
     * Merges the given pull request of the given project.
     */
    public void mergePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        getProjectDiscovery(projectRelatable).mergePullRequest(projectRelatable, pullRequest);
    }

    /**
     * Closes (declines) the given pull request of the given project.
     */
    public void closePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        getProjectDiscovery(projectRelatable).closePullRequest(projectRelatable, pullRequest);
    }

    public void resetAndStayInBranch(@NonNull WorkingCopy workingCopy) {
        // remove any changes
        this.execute(workingCopy, c -> {
            c.command(Git::reset)
                    .setMode(ResetCommand.ResetType.HARD)
                    .call();
            c.command(Git::clean)
                    .setCleanDirectories(true)
                    .call();

            Status status = c.command(Git::status)
                    .setIgnoreSubmodules(SubmoduleWalk.IgnoreSubmoduleMode.ALL)
                    .call();
            if (!status.isClean()) {
                throw new IllegalStateException("Working copy \"%s\" of \"%s\" was not properly reset".formatted(workingCopy, workingCopy.getFQPN()));
            }
        });
    }

    @FunctionalInterface
    public interface GitActionWithResult<T> {

        T execute(GitActionContext gitActionContext) throws GitAPIException;
    }

    @FunctionalInterface
    public interface GitActionWithoutResult {

        void execute(GitActionContext gitActionContext) throws GitAPIException, IOException;
    }

    /**
     * Executes the given action on the working copy, while the project is locked for writing. Operations already
     * holding the lock (e.g. patching) keep it.
     */
    public <T> T execute(WorkingCopy workingCopy, GitActionWithResult<T> action) {
        try (var _ = lockOf(workingCopy).lockForWriting(ProjectFeature.GIT, Interruptable.NEVER);
             Git git = Git.open(workingCopy.getDirectory())) {
            return action.execute(createGitActionContext(workingCopy, git));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GitAPIException e) {
            throw new IllegalStateException(e);
        }
    }

    public void execute(WorkingCopy workingCopy, GitActionWithoutResult action) {
        this.execute(workingCopy, git -> {
            try {
                action.execute(git);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
    }

    @SneakyThrows({GitAPIException.class})
    private BranchState getBranchState(GitActionContext gitActionContext) {
        gitActionContext.command(Git::fetch)
                .setRemoveDeletedRefs(true)
                .call();

        List<String> allBranches = gitActionContext.command(Git::branchList)
                .setListMode(ListMode.ALL)
                .call()
                .stream()
                .map(Ref::getName).toList();

        SortedSet<String> localBranches = allBranches.stream()
                .filter(name -> name.matches("^refs/heads/.+$"))
                .map(name -> name.replaceAll("^refs/heads/", ""))
                .collect(toCollection(TreeSet::new));
        SortedSet<String> remoteBranches = allBranches.stream()
                .filter(name -> name.matches("^refs/remotes/origin/.+$"))
                .map(name -> name.replaceAll("^refs/remotes/origin/", ""))
                .collect(toCollection(TreeSet::new));

        Optional<String> defaultBranchFromProjectDiscovery = projectService.require(gitActionContext).getMetaData().getDefaultBranch();
        Optional<String> defaultBranchFallback = localBranches.stream()
                .filter(b -> Set.of("master", "main").contains(b)).findFirst();

        // TODO [Working-Copy] read default branch during project discovery exclusively
        String defaultBranch =
                defaultBranchFromProjectDiscovery
                        .or(() -> defaultBranchFallback)
                        .orElseThrow(() -> new IllegalArgumentException("Cannot determine default branch. Please try to rediscover projects."));

        return new BranchState(remoteBranches, localBranches, defaultBranch);
    }

    private GitActionContext createGitActionContext(WorkingCopy workingCopy, Git git) {
        CredentialsProvider credentialsProvider = getCredentialsProvider(workingCopy);
        Project project = projectService.require(workingCopy);

        GitActionContext tmp = GitActionContext.builder()
                .git(git)
                .project(project)
                .branchState(new BranchState(new TreeSet<>(), new TreeSet<>(), "undefined"))
                .credentialsProvider(credentialsProvider)
                .build();

        return GitActionContext.builder()
                .git(git)
                .project(project)
                .branchState(getBranchState(tmp))
                .credentialsProvider(credentialsProvider)
                .build();
    }

    private CredentialsProvider getCredentialsProvider(WorkingCopy workingCopy) {
        ProjectConnection projectConnection = getProjectConnection(workingCopy);

        if (projectConnection.hasFacet(GitUsernamePasswordCredentialsFacet.class)) {
            GitUsernamePasswordCredentialsFacet upc = projectConnection.requireFacet(GitUsernamePasswordCredentialsFacet.class);
            return new UsernamePasswordCredentialsProvider(upc.getUsername(), upc.getPassword());
        } else {
            throw new IllegalStateException("No credentials available for connection " + projectConnection.getId());
        }
    }

    private ProjectConnection getProjectConnection(WorkingCopy workingCopy) {
        Project require = projectService.require(workingCopy);
        return this.workspaceService.requireConnection(require.getWorkspaceId(), require.getConnectionId());
    }


}
