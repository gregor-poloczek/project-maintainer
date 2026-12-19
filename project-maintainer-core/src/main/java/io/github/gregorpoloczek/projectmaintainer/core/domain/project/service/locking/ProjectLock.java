package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationInterruptedException;

/**
 * Guards the files of a project (e.g. its working copy). Every feature accessing them must hold the lock: several
 * features may read at the same time, but a feature writing has exclusive access.
 * <p>
 * Available as facet of every project. The lock is reentrant per thread: a thread holding it may acquire it again. A
 * feature that reads, but may decide to write later, must announce it by locking for upgradable reading: it may
 * upgrade to writing then (once all other readers are done). Only one feature at a time may do so, hence upgrades
 * never wait for each other. While a feature waits for writing, new readers have to wait as well, so that writers are
 * not starved.
 * <p>
 * A thread may lock only one project at a time (locking several projects in different orders could make threads wait
 * for each other forever).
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
     * @throws MultipleProjectsLockedException       if the current thread holds the lock of another project
     */
    ProjectLockHandle lockForReading(ProjectFeature feature, Interruptable interruptable);

    /**
     * Acquires the lock for reading, with the option to upgrade to writing later.
     *
     * @throws ProjectLockTimeoutException          if the lock could not be acquired in time
     * @throws ProjectOperationInterruptedException if the operation has been interrupted while waiting
     * @throws ProjectLockUpgradeNotAllowedException if the current thread holds the lock for (plain) reading
     * @throws MultipleProjectsLockedException       if the current thread holds the lock of another project
     */
    ProjectLockHandle lockForUpgradableReading(ProjectFeature feature, Interruptable interruptable);

    /**
     * Acquires the lock for writing. Upgrades the lock, if the current thread holds it for upgradable reading.
     *
     * @throws ProjectLockTimeoutException          if the lock could not be acquired in time
     * @throws ProjectOperationInterruptedException if the operation has been interrupted while waiting
     * @throws ProjectLockUpgradeNotAllowedException if the current thread holds the lock for (plain) reading
     * @throws MultipleProjectsLockedException       if the current thread holds the lock of another project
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
