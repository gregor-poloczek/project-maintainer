package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;

/**
 * Keeps track of the project each thread holds a lock of, so that a thread locks at most one project at a time.
 * Otherwise, two threads locking two projects in a different order would wait for each other forever.
 */
final class ThreadLockRegistry {

    private record LockedProject(FQPN fqpn, int count) {
    }

    private final ThreadLocal<LockedProject> lockedProject = new ThreadLocal<>();

    /**
     * @throws MultipleProjectsLockedException if the current thread holds the lock of another project
     */
    void checkMayLock(FQPN fqpn, ProjectFeature feature, ProjectLockMode mode) {
        LockedProject current = lockedProject.get();
        if (current != null && !current.fqpn().equals(fqpn)) {
            throw new MultipleProjectsLockedException(fqpn, feature, mode, current.fqpn());
        }
    }

    void locked(FQPN fqpn) {
        LockedProject current = lockedProject.get();
        lockedProject.set(new LockedProject(fqpn, current == null ? 1 : current.count() + 1));
    }

    void unlocked(FQPN fqpn) {
        LockedProject current = lockedProject.get();
        if (current.count() == 1) {
            lockedProject.remove();
        } else {
            lockedProject.set(new LockedProject(fqpn, current.count() - 1));
        }
    }
}
