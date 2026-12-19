package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.common.properties.ApplicationProperties;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds the {@link ProjectLock} of every project. The lock of a project is independent of the objects representing
 * it (which are replaced, e.g. when a project is discovered again), hence it always guards the complete project.
 * <p>
 * Features access the lock through the {@link ProjectLock} facet of the project.
 */
@Service
@RequiredArgsConstructor
public class ProjectLockService {

    private final ApplicationProperties applicationProperties;
    private final Map<FQPN, ProjectLockImpl> locks = new ConcurrentHashMap<>();
    private final ThreadLockRegistry threadLockRegistry = new ThreadLockRegistry();

    public ProjectLock getLock(ProjectRelatable projectRelatable) {
        return locks.computeIfAbsent(projectRelatable.getFQPN(),
                fqpn -> new ProjectLockImpl(fqpn, applicationProperties::getProjectLockTimeout, threadLockRegistry));
    }
}
