package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import java.time.Instant;
import java.util.List;

/**
 * A snapshot of a {@link ProjectLock}: who holds it, and who waits for it.
 *
 * @param holders the features holding the lock
 * @param waiters the features waiting for the lock, in the order they started waiting
 */
public record ProjectLockState(List<Holder> holders, List<Waiter> waiters) {

    /**
     * A feature holding the lock. A thread holding the lock several times (reentrant, or after upgrading from reading
     * to writing) is listed once per mode, with the feature that acquired it first.
     */
    public record Holder(ProjectFeature feature, ProjectLockMode mode, Instant since) {
    }

    /**
     * A feature waiting for the lock.
     */
    public record Waiter(ProjectFeature feature, ProjectLockMode mode, Instant since) {
    }

    public ProjectLockState {
        holders = List.copyOf(holders);
        waiters = List.copyOf(waiters);
    }

    public boolean isLocked() {
        return !holders.isEmpty();
    }
}
