package io.github.gregorpoloczek.projectmaintainer.core.common.service.progress;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;

/**
 * Thrown when a blocking operation has been interrupted (e.g. cancelled by the user), and hence stops at the next
 * progress it reports.
 *
 * @see InterruptableProjectOperationProgressListener
 */
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ProjectOperationInterruptedException extends RuntimeException implements ProjectRelatable {
    FQPN fqpn;

    public ProjectOperationInterruptedException(FQPN fqpn) {
        super("Operation on project \"%s\" has been interrupted".formatted(fqpn));
        this.fqpn = fqpn;
    }

    @Override
    public FQPN getFQPN() {
        return this.fqpn;
    }
}
