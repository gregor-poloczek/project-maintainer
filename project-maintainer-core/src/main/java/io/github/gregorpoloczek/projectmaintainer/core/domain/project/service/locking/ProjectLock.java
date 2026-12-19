package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationInterruptedException;

/**
 * Guards the files of a project (e.g. its working copy). Every feature accessing them must hold the lock: several
 * features may read at the same time, but a feature writing has exclusive access.
 * <p>
 * Available as facet of every project. The lock is reentrant per thread: a thread holding it may acquire it again, in
 * particular a thread holding it for reading may upgrade to writing (once all other readers are done). While a feature
 * waits for writing, new readers have to wait as well, so that writers are not starved.
 * <p>
 * Waiting for the lock ends after a configurable timeout ({@code project-maintainer.project-lock-timeout}), or as soon
 * as the operation waiting for it is interrupted.
 */
public interface ProjectLock {

    /**
     * Acquires the lock for reading.
     *
     * @throws ProjectLockTimeoutException          if the lock could not be acquired in time
     * @throws ProjectOperationInterruptedException if the operation has been interrupted while waiting
     */
    ProjectLockHandle lockForReading(ProjectFeature feature, Interruptable interruptable);

    /**
     * Acquires the lock for writing. Upgrades the lock, if the current thread holds it for reading.
     *
     * @throws ProjectLockTimeoutException          if the lock could not be acquired in time
     * @throws ProjectOperationInterruptedException if the operation has been interrupted while waiting
     */
    ProjectLockHandle lockForWriting(ProjectFeature feature, Interruptable interruptable);

    /**
     * Returns who currently holds the lock, and who waits for it.
     */
    ProjectLockState getState();

    default boolean isLocked() {
        return getState().isLocked();
    }
}
