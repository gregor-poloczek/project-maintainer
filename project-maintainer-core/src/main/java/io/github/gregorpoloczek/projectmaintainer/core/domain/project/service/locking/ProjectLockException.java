package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import lombok.Getter;

/**
 * Thrown when a {@link ProjectLock} could not be acquired.
 */
@Getter
public abstract class ProjectLockException extends RuntimeException implements ProjectRelatable {
    private final FQPN fqpn;
    private final ProjectFeature feature;
    private final ProjectLockMode mode;

    protected ProjectLockException(String message, FQPN fqpn, ProjectFeature feature, ProjectLockMode mode) {
        super(message);
        this.fqpn = fqpn;
        this.feature = feature;
        this.mode = mode;
    }

    @Override
    public FQPN getFQPN() {
        return fqpn;
    }
}
