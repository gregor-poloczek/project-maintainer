package io.github.gregorpoloczek.projectmaintainer.core.common.service.progress;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Wraps a listener of a blocking operation, so that the operation can be interrupted from another thread (e.g. when the
 * user cancels it in the UI).
 * <p>
 * After {@link #interrupt()}, the operation is stopped at the next intermediate progress it reports (with a
 * {@link ProjectOperationInterruptedException}), and operations checking {@link #isInterrupted()} themselves (e.g. JGit
 * via its progress monitor) are cancelled. The outcome of the operation ({@code DONE} or {@code FAILED}) is still
 * reported.
 * <p>
 * The interrupt only concerns the operation, not the thread running it: cleaning up after an interrupt works as usual.
 */
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class InterruptableProjectOperationProgressListener<T> implements ProjectOperationProgressListener<T> {
    ProjectOperationProgressListener<T> wrapped;
    AtomicBoolean interrupted = new AtomicBoolean(false);

    private InterruptableProjectOperationProgressListener(ProjectOperationProgressListener<T> wrapped) {
        this.wrapped = wrapped;
    }

    public static <T2> InterruptableProjectOperationProgressListener<T2> of(ProjectOperationProgressListener<T2> wrapped) {
        return new InterruptableProjectOperationProgressListener<>(wrapped);
    }

    @Override
    public void onProgress(ProjectOperationProgress<T> progress) {
        wrapped.onProgress(progress);

        // only intermediate progress stops an interrupted operation, its outcome (DONE or FAILED) is always reported
        if (!progress.getState().isTerminated() && this.isInterrupted()) {
            log.info("Interrupting operation for {}.", progress.getFQPN());
            throw new ProjectOperationInterruptedException(progress.getFQPN());
        }
    }

    @Override
    public boolean isInterrupted() {
        return interrupted.get();
    }

    /**
     * Interrupts the operation.
     */
    public void interrupt() {
        interrupted.set(true);
    }
}
