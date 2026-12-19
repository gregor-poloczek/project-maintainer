package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import lombok.Getter;

import java.time.Duration;
import java.util.stream.Collectors;

/**
 * Thrown when a {@link ProjectLock} could not be acquired in time.
 */
@Getter
public class ProjectLockTimeoutException extends ProjectLockException {
    private final ProjectLockState state;

    public ProjectLockTimeoutException(FQPN fqpn, ProjectFeature feature, ProjectLockMode mode, Duration timeout,
                                       ProjectLockState state) {
        super("%s could not lock project \"%s\" for %s within %s, it is locked by %s".formatted(
                feature, fqpn, mode, timeout, state.holders().stream()
                        .map(h -> "%s (%s)".formatted(h.feature(), h.mode()))
                        .collect(Collectors.joining(", "))), fqpn, feature, mode);
        this.state = state;
    }
}
