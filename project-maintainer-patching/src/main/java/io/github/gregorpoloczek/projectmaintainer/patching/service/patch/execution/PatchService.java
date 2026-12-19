package io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgress.State;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationFailedException;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress.ProjectOperationProgressBuilder;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgressListener;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.ProjectDiscovery.PullRequestCreation;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequest;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLock;
import io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution.parameters.PatchParameterArgumentsImpl;
import io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution.parameters.WellKnownPatchParameters;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.common.Patch;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.common.PatchMetaData;
import io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution.PatchExecutionResult.PreviewGeneratedResultDetail;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.parameters.exceptions.PatchParameterArgumentMissingException;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.parameters.PatchParameter;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.parameters.PatchParameterArgument;
import io.github.gregorpoloczek.projectmaintainer.patching.spi.patch.parameters.PatchParameterArguments;
import io.github.gregorpoloczek.projectmaintainer.scm.service.git.BranchState;
import io.github.gregorpoloczek.projectmaintainer.scm.service.git.GitService;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopy;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopyService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.SortedSet;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class PatchService {

    WorkingCopyService workingCopyService;
    final List<Patch> patches = new ArrayList<>();
    ProjectService projectService;
    GitService gitService;

    public List<PatchMetaData> getAvailablePatches() {
        return this.patches.stream()
                .map(Patch::getMetaData)
                .sorted(Comparator.comparing(PatchMetaData::getId))
                .toList();
    }

    /**
     * Applies the given patch to the project: the changes are committed to a new remote branch, and a pull request is
     * created for it.
     * <p>
     * Blocks until the patch has been applied. The outcome ({@code DONE} carrying the result, or {@code FAILED}) is
     * reported once to the given listener.
     *
     * @throws ProjectOperationFailedException if applying the patch failed
     */
    public PatchExecutionResult applyPatch(ProjectRelatable projectRelatable,
                                           String patchId,
                                           Iterable<PatchParameterArgument<?>> inputArguments,
                                           int diffContextSize,
                                           ProjectOperationProgressListener<PatchExecutionResult> progressListener) {
        return this.usePatch(projectRelatable, patchId, inputArguments, diffContextSize, false, progressListener);
    }

    /**
     * Previews the changes the given patch would make to the project, without applying them.
     * <p>
     * Blocks until the preview has been generated. The outcome ({@code DONE} carrying the result, or {@code FAILED})
     * is reported once to the given listener.
     *
     * @throws ProjectOperationFailedException if previewing the patch failed
     */
    public PatchExecutionResult previewPatch(ProjectRelatable projectRelatable,
                                             String patchId,
                                             Iterable<PatchParameterArgument<?>> inputArguments,
                                             int diffContextSize,
                                             ProjectOperationProgressListener<PatchExecutionResult> progressListener) {
        return this.usePatch(projectRelatable, patchId, inputArguments, diffContextSize, true, progressListener);
    }

    private void validateParameters(Patch patch, Collection<PatchParameterArgument<?>> arguments) {
        for (PatchParameter definedParameter : patch.getMetaData().getPatchParameters()) {
            if (arguments.stream().noneMatch(p -> p.getParameter().getId().equals(definedParameter.getId()))) {
                throw new PatchParameterArgumentMissingException(patch.getMetaData().getId(), definedParameter.getId());
            }
        }
    }


    /**
     * Stops an ongoing patch of the project: its pull request is closed (if it is still open), and its remote branch
     * is deleted (if it exists).
     * <p>
     * Blocks until the patch has been stopped. The outcome ({@code DONE} carrying the result, or {@code FAILED}) is
     * reported once to the given listener.
     *
     * @throws ProjectOperationFailedException if stopping the patch failed
     */
    public PatchStopResult stopPatch(ProjectRelatable projectRelatable,
                                     String id,
                                     Iterable<PatchParameterArgument<?>> inputArguments,
                                     ProjectOperationProgressListener<PatchStopResult> progressListener) {
        FQPN fqpn = projectRelatable.getFQPN();
        ProjectOperationProgressBuilder<PatchStopResult> progress =
                ProjectOperationProgress.<PatchStopResult>builder().fqpn(fqpn);
        try {
            Patch patch = requirePatch(id);
            Collection<PatchParameterArgument<?>> actualArguments =
                    StreamSupport.stream(inputArguments.spliterator(), false).toList();
            this.validateParameters(patch, actualArguments);

            PatchParameterArgumentsImpl arguments = buildArguments(actualArguments, patch);

            ProgressSink<PatchStopResult> progressSink = new ProgressSink<>(progressListener, progress);
            progressListener.onProgress(progress.state(State.SCHEDULED).build());

            progressSink.total(2);
            progress.state(State.RUNNING);

            try (var _ = lockOf(projectRelatable).lockForWriting(ProjectFeature.PATCHING, progressListener)) {
                WorkingCopy workingCopy = workingCopyService.require(projectRelatable);
                String defaultBranch = this.gitService.execute(workingCopy, c -> {
                    return c.getBranchState().getDefaultBranch();
                });
                PatchStopContext stopContext = PatchStopContext.builder()
                        .interruptable(progressListener)
                        .patch(patch)
                        .workingCopy(workingCopy)
                        .patchBranch(getPatchBranch(arguments, patch))
                        .baseBranch(defaultBranch)
                        .progressSink(progressSink)
                        .defaultBranch(defaultBranch)
                        .build();

                Optional<PullRequest> pullRequest = this.declinePullRequest(stopContext);
                PatchOperationResultDetail detail = this.deleteRemoteBranch(stopContext, pullRequest);

                PatchStopResult result = PatchStopResult.builder().detail(detail).build();
                progressListener.onProgress(progress.state(State.DONE)
                        .progressCurrent(1)
                        .progressTotal(1)
                        .result(result)
                        .message(null)
                        .build());
                return result;
            }
        } catch (Exception e) {
            // every kind of failure is reported exactly once
            ProjectOperationProgress<PatchStopResult> failed = ProjectOperationProgress.<PatchStopResult>builder()
                    .fqpn(fqpn)
                    .throwable(e)
                    .state(State.FAILED)
                    .build();
            progressListener.onProgress(failed);
            throw new ProjectOperationFailedException(failed, e);
        }
    }

    private ProjectLock lockOf(ProjectRelatable projectRelatable) {
        return this.projectService.require(projectRelatable).requireFacet(ProjectLock.class);
    }

    private String getPatchBranch(PatchParameterArguments arguments, Patch patch) {
        return arguments.getString(WellKnownPatchParameters.BRANCH).getValue()
                .filter(StringUtils::isNotBlank)
                .orElseGet(() -> getDefaultPatchBranch(patch));
    }

    private PatchOperationResultDetail deleteRemoteBranch(PatchStopContext stopContext,
                                                          Optional<PullRequest> pullRequest) {
        stopContext.publish("Deleting patch branch");
        SortedSet<String> remoteBranches = this.gitService.execute(stopContext.getWorkingCopy(), c -> {
            return c.getBranchState().getRemoteBranches();
        });
        if (remoteBranches.contains(stopContext.getPatchBranch())) {
            log.info("Deleting branch \"{}\" from \"{}\".", stopContext.getPatchBranch(), stopContext.getFQPN());
            RemoteBranch branch =
                    RemoteBranch.builder()
                            .name(stopContext.getPatchBranch())
                            .href(getPatchRemoteBranchHref(stopContext))
                            .build();
            gitService.execute(stopContext.getWorkingCopy(), gitActionContext -> {
                // TODO where is the delete operation?
                // delete origin branch
                gitActionContext.command(Git::push)
                        .setRemote("origin")
                        .setRefSpecs(new RefSpec(":refs/heads/" + stopContext.getPatchBranch()))
                        .call();

                // delete local branch by pruning
                gitActionContext.command(Git::fetch)
                        .setRemoveDeletedRefs(true)
                        .call();
            });

            return PatchStopResult.DoneResultDetail.builder()
                    .remoteBranch(branch)
                    .pullRequest(pullRequest.orElse(null))
                    .build();
        } else {
            return PatchStopResult.NoopResultDetail.builder().build();
        }
    }

    private Optional<PullRequest> declinePullRequest(PatchStopContext stopContext) {
        stopContext.publish("Close pull request");
        Optional<PullRequest> pullRequest =
                this.selectRelevantPullRequest(gitService.findOpenPullRequests(stopContext), stopContext);
        if (pullRequest.isEmpty()) {
            log.info("No open pull request \"{}\" found \"{}\".",
                    getDefaultPullRequestTitle(stopContext.getPatch()), stopContext.getFQPN());
        } else {
            log.info("Closing pull request \"{}\" from \"{}\".",
                    getDefaultPullRequestTitle(stopContext.getPatch()), stopContext.getFQPN());
            // TODO [Patching] add pull request to result
            this.gitService.closePullRequest(stopContext, pullRequest.get());
        }
        return pullRequest;
    }

    private PatchExecutionResult usePatch(ProjectRelatable projectRelatable,
                                          String patchId,
                                          Iterable<PatchParameterArgument<?>> inputArguments,
                                          int diffContextSize,
                                          boolean previewOnly,
                                          ProjectOperationProgressListener<PatchExecutionResult> progressListener) {
        FQPN fqpn = projectRelatable.getFQPN();
        ProjectOperationProgressBuilder<PatchExecutionResult> progress =
                ProjectOperationProgress.<PatchExecutionResult>builder().fqpn(fqpn);
        try {
            Patch patch = this.requirePatch(patchId);
            Collection<PatchParameterArgument<?>> rawArguments =
                    StreamSupport.stream(inputArguments.spliterator(), false).toList();
            this.validateParameters(patch, rawArguments);

            WorkingCopy workingCopy = this.workingCopyService.require(projectRelatable);

            ProgressSink<PatchExecutionResult> progressSink = new ProgressSink<>(progressListener, progress);
            progressListener.onProgress(progress.state(State.SCHEDULED).build());
            progressSink.total(previewOnly ? 4 : 6);
            progress.state(State.RUNNING);

            try (var _ = lockOf(projectRelatable).lockForWriting(ProjectFeature.PATCHING, progressListener)) {
                String defaultBranch = this.gitService.execute(workingCopy, c -> {
                    return c.getBranchState().getDefaultBranch();
                });

                PatchContextImpl patchContext = new PatchContextImpl(
                        patch.getMetaData(),
                        projectService.require(fqpn),
                        workingCopyService.require(fqpn), buildArguments(rawArguments, patch));
                patchContext.pullRequestTitle(getDefaultPullRequestTitle(patch));
                patchContext.pullRequestCommitMessage(getDefaultCommitMessage(patch));

                PatchExecutionContext executionContext = PatchExecutionContext.builder()
                        .interruptable(progressListener)
                        .workingCopy(workingCopy)
                        .diffContextSize(diffContextSize)
                        .arguments(patchContext.getArguments())
                        .progressSink(progressSink)
                        .patch(patch)
                        .defaultBranch(defaultBranch)
                        .baseBranch(defaultBranch)
                        .patchBranch(getPatchBranch(patchContext.arguments(), patch))
                        .patchContext(patchContext)
                        .build();

                PatchOperationResultDetail detail;
                try {
                    this.resetWorkingCopyAndCheckoutDefaultBranch(executionContext);

                    // an open pull request or an existing remote branch block the patch, otherwise the changes are evaluated
                    detail = checkPreconditionsAndPreview(executionContext);

                    if (detail instanceof PreviewGeneratedResultDetail preview) {
                        // a preview of the changes was actually generated
                        if (previewOnly) {
                            log.info("Patch {} in {} is a dry run, not applying changes", patch.getMetaData().getId(), fqpn);
                        } else {
                            RemoteBranch remoteBranch = this.createBranchWithChanges(executionContext, preview);
                            detail = this.createPullRequest(executionContext, remoteBranch);
                        }
                    }
                } finally {
                    // always return working copy to default branch, and remove everything
                    workingCopyService.resetAndCheckoutDefaultBranch(executionContext.getWorkingCopy());
                }

                PatchExecutionResult result = PatchExecutionResult.builder().detail(detail).build();
                progressListener.onProgress(progress.state(State.DONE)
                        .progressCurrent(1)
                        .progressTotal(1)
                        .message(detail.getName())
                        .result(result)
                        .build());
                return result;
            }
        } catch (Exception e) {
            // every kind of failure is reported exactly once
            ProjectOperationProgress<PatchExecutionResult> failed = ProjectOperationProgress.<PatchExecutionResult>builder()
                    .fqpn(fqpn)
                    .throwable(e)
                    .state(State.FAILED)
                    .build();
            progressListener.onProgress(failed);
            throw new ProjectOperationFailedException(failed, e);
        }
    }

    private PatchOperationResultDetail checkPreconditionsAndPreview(PatchExecutionContext executionContext) {
        WorkingCopy workingCopy = executionContext.getWorkingCopy();
        String patchBranch = executionContext.getPatchBranch();
        RemoteBranch remoteBranch = RemoteBranch.builder()
                .name(patchBranch)
                .href(getPatchRemoteBranchHref(executionContext))
                .build();

        // an open pull request blocks the patch
        executionContext.publish("Checking for existing PRs");
        PullRequest openPullRequest = this.selectRelevantPullRequest(
                gitService.findOpenPullRequests(executionContext), executionContext).orElse(null);
        if (openPullRequest != null) {
            return PatchExecutionResult.PullRequestStillOpenResultDetail.builder()
                    .pullRequest(openPullRequest)
                    .pullRequestMergeable(this.isPullRequestMergeable(executionContext, openPullRequest))
                    .remoteBranch(remoteBranch)
                    .build();
        }

        // an existing remote branch blocks the patch as well
        executionContext.publish("Checking for remote branches");
        SortedSet<String> remoteBranches = this.gitService.execute(workingCopy, c -> {
            return c.getBranchState().getRemoteBranches();
        });
        if (remoteBranches.contains(patchBranch)) {
            log.info("Detected existing remote branch \"{}\", cannot patch \"{}\".", patchBranch, executionContext.getFQPN());
            return PatchExecutionResult.RemoteBranchExistsResultDetail.builder()
                    .remoteBranch(remoteBranch)
                    .build();
        }
        log.info("No existing remote branch \"{}\" found in \"{}\".", patchBranch, executionContext.getFQPN());

        // otherwise, the patch is executed on the latest state of the base branch, and its changes are evaluated
        executionContext.publish("Evaluating changes");
        gitService.execute(workingCopy, gitActionContext -> {
            gitActionContext.command(Git::checkout).setName(executionContext.getBaseBranch()).call();
            gitActionContext.command(Git::pull).call();
        });
        executionContext.getPatch().execute(executionContext.getPatchContext());

        String unifiedDiff = this.toUnifiedDiff(executionContext);
        if (unifiedDiff.isEmpty()) {
            return PatchExecutionResult.NoopResultDetail.builder().build();
        }
        return PatchExecutionResult.PreviewGeneratedResultDetail.builder()
                .unifiedDiff(new UnifiedDiff(unifiedDiff))
                .build();
    }

    private static PatchParameterArgumentsImpl buildArguments(Collection<PatchParameterArgument<?>> arguments, Patch patch) {
        // possible parameters are parameters of the patch, on well known parameters
        List<PatchParameter> parameters = Stream.concat(
                patch.getMetaData().getPatchParameters().stream(),
                Stream.of(WellKnownPatchParameters.BRANCH)).toList();

        return new PatchParameterArgumentsImpl(parameters, arguments);
    }


    private PatchOperationResultDetail createPullRequest(PatchExecutionContext executionContext,
                                                         RemoteBranch remoteBranch) {
        executionContext.publish("Creating pull request");
        // TODO [Patching] title needs to be limited in size
        PullRequestCreation pullRequestCreation = PullRequestCreation.builder()
                .title(executionContext.getPatchContext().getPullRequestTitle())
                .sourceBranchName(executionContext.getPatchBranch())
                .targetBranchName(executionContext.getDefaultBranch())
                .build();
        PullRequest pullRequest = gitService.createPullRequest(executionContext.getWorkingCopy(), pullRequestCreation);
        return PatchExecutionResult.AppliedResultDetail.builder()
                .remoteBranch(remoteBranch)
                .commitMessage(executionContext.getPatchContext().getPullRequestCommitMessage())
                .pullRequest(pullRequest)
                .pullRequestMergeable(this.isPullRequestMergeable(executionContext, pullRequest))
                .build();
    }

    /**
     * Returns whether the pull request may be merged right now. Failing to determine it does not fail the patch
     * operation, the pull request is then considered not mergeable.
     */
    private boolean isPullRequestMergeable(PatchExecutionContext executionContext, PullRequest pullRequest) {
        try {
            return this.gitService.isPullRequestMergeable(executionContext, pullRequest);
        } catch (RuntimeException e) {
            log.warn("Could not determine whether pull request {} of {} is mergeable.", pullRequest.getId(),
                    executionContext.getFQPN(), e);
            return false;
        }
    }

    /**
     * Merges the given pull request of the given project, e.g. the one created by applying a patch.
     */
    public void mergePullRequest(ProjectRelatable projectRelatable, PullRequest pullRequest) {
        log.info("Merging pull request \"{}\" of \"{}\".", pullRequest.getTitle(), projectRelatable.getFQPN());
        this.gitService.mergePullRequest(projectRelatable, pullRequest);
    }

    private String getDefaultPullRequestTitle(Patch patch) {
        // TODO [Patching] better title
        return patch.getMetaData().getDescription();
    }

    private RemoteBranch createBranchWithChanges(
            PatchExecutionContext executionContext,
            PreviewGeneratedResultDetail detail
    ) {
        executionContext.publish("Applying changes");

        gitService.execute(executionContext.getWorkingCopy(), gitActionContext -> {
            BranchState branchState = gitActionContext.getBranchState();
            gitActionContext.command(Git::checkout)
                    .setName(branchState.getDefaultBranch()).call();

            try {
                // delete previously created local branch (in case it was retained)
                if (branchState.getLocalBranches().contains(executionContext.getPatchBranch())) {
                    log.warn("Detected obsolete local branch {} in {}, deleting it.",
                            executionContext.getPatchBranch(),
                            executionContext.getFQPN());
                    // delete local branch
                    gitActionContext.command(Git::branchDelete)
                            .setForce(true)
                            .setBranchNames(executionContext.getPatchBranch())
                            .call();
                }

                // create local branch
                gitActionContext
                        .command(Git::checkout)
                        .setCreateBranch(true)
                        .setName(executionContext.getPatchBranch()).call();

                // push branch to remote
                gitActionContext.command(Git::push)
                        .setRemote("origin")
                        .add(executionContext.getPatchBranch())
                        .call();

                // TODO [Patching] proper testing with sub modules
                // stage changes
                gitActionContext.command(Git::add).addFilepattern(".").call();

                // commit changes
                gitActionContext.command(Git::commit).setMessage(
                        executionContext.getPatchContext().getPullRequestCommitMessage()).call();

                // push changes
                gitActionContext.command(Git::push).call();

                gitActionContext.command(Git::checkout).setName(branchState.getDefaultBranch()).call();
                gitActionContext.command(Git::branchDelete).setBranchNames(executionContext.getPatchBranch()).setForce(true).call();
            } finally {
                workingCopyService.resetAndCheckoutDefaultBranch(executionContext.getWorkingCopy());
            }
        });
        return RemoteBranch.builder()
                .name(executionContext.getPatchBranch())
                .href(getPatchRemoteBranchHref(executionContext))
                .build();
    }

    private String getDefaultCommitMessage(Patch patch) {
        PatchMetaData metaData = patch.getMetaData();

        return "Applying patch \"%s\": %s".formatted(metaData.getId(), metaData.getDescription());
    }

    private String getPatchRemoteBranchHref(PatchOperationContext executionContext) {
        // TODO [Patching] branch url for every git provider
        return projectService.require(executionContext)
                .getMetaData()
                .getBrowserLink()
                .map(link -> link + "../../branch/" + executionContext.getPatchBranch())
                .orElse(null);
    }


    /**
     * Selects the pull request of the patch, i.e. the one from the patch branch into the base branch.
     */
    private Optional<PullRequest> selectRelevantPullRequest(List<PullRequest> pullRequests, PatchOperationContext context) {
        for (PullRequest pR : pullRequests) {
            log.info("{}: {} -> {}", pR.getTitle(), pR.getSourceBranchName(), pR.getTargetBranchName());
        }
        return pullRequests.stream()
                .filter(pR -> pR.getTargetBranchName().equals(context.getBaseBranch())
                        && pR.getSourceBranchName().equals(context.getPatchBranch()))
                .findAny();
    }

    private void resetWorkingCopyAndCheckoutDefaultBranch(PatchExecutionContext executionContext) {
        executionContext.publish("Resetting working copy");
        workingCopyService.resetAndCheckoutDefaultBranch(executionContext.getWorkingCopy());
    }


    private String getDefaultPatchBranch(Patch patch) {
        String sanitizedPatchId = patch.getMetaData().getId().replaceAll("[^a-zA-Z0-9._/-]", "_");
        return "project-maintainer/%s".formatted(sanitizedPatchId);
    }


    private Patch requirePatch(String patchId) {
        return patches.stream()
                .filter(p -> p.getMetaData().getId().equals(patchId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Patch \"%s\" not found.".formatted(patchId)));
    }


    private String toUnifiedDiff(PatchExecutionContext executionContext) {
        // create diff
        return gitService.execute(executionContext.getWorkingCopy(), c -> {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DiffFormatter diffFormatter = new DiffFormatter(baos);
            diffFormatter.setRepository(c.getGit().getRepository());
            diffFormatter.setDetectRenames(true);
            diffFormatter.setContext(executionContext.getDiffContextSize());

            try {
                WorkingTreeIterator workingTreeIt = new FileTreeIterator(c.getGit().getRepository());
                DirCacheIterator indexIt = new DirCacheIterator(c.getGit().getRepository().readDirCache());

                List<DiffEntry> diffs = diffFormatter.scan(indexIt, workingTreeIt);

                for (DiffEntry entry : diffs) {
                    if (entry.getOldMode() == FileMode.GITLINK ||
                            entry.getNewMode() == FileMode.GITLINK) {
                        // skip operation on submodule
                        continue;
                    }

                    diffFormatter.format(entry);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return baos.toString(StandardCharsets.UTF_8);
        });
    }

    @PostConstruct
    void init() {
        try {
            ServiceLoader.load(Patch.class).stream()
                    .map(ServiceLoader.Provider::get)
                    .forEach(this.patches::add);
        } catch (ServiceConfigurationError e) {
            log.error("Unable to load patches via ServiceLoader API", e);
            // TODO [Patching] unclear in what state the application here is now
        }
    }

    public @NotNull PatchMetaData getPatchMetaData(String patchId) {
        return this.requirePatch(patchId).getMetaData();
    }
}
