package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import lombok.Getter;

/**
 * Thrown when a thread holding the {@link ProjectLock} of a project tries to lock another project. A thread may lock
 * only one project at a time, since two threads locking two projects in a different order would wait for each other
 * forever.
 */
@Getter
public class MultipleProjectsLockedException extends ProjectLockException {
    /**
     * The project the thread holds the lock of already.
     */
    private final FQPN lockedFQPN;

    public MultipleProjectsLockedException(FQPN fqpn, ProjectFeature feature, ProjectLockMode mode, FQPN lockedFQPN) {
        super(("%s cannot lock project \"%s\" for %s, the current thread holds the lock of project \"%s\" already, "
                + "and may lock only one project at a time").formatted(feature, fqpn, mode, lockedFQPN),
                fqpn, feature, mode);
        this.lockedFQPN = lockedFQPN;
    }
}
