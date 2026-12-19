package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;

/**
 * Thrown when a thread holding a {@link ProjectLock} for {@link ProjectLockMode#READ} (only) tries to lock it for
 * writing, or for upgradable reading. Two threads doing so would wait for each other forever, hence a feature that may
 * write must lock for {@link ProjectLockMode#UPGRADABLE_READ} right away.
 */
public class ProjectLockUpgradeNotAllowedException extends ProjectLockException {

    public ProjectLockUpgradeNotAllowedException(FQPN fqpn, ProjectFeature feature, ProjectLockMode mode) {
        super("%s cannot lock project \"%s\" for %s, while it holds the lock for %s only, lock it for %s instead"
                .formatted(feature, fqpn, mode, ProjectLockMode.READ, ProjectLockMode.UPGRADABLE_READ),
                fqpn, feature, mode);
    }
}
