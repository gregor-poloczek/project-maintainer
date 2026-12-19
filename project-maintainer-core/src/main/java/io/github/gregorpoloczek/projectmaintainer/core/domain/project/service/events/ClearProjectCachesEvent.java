package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events;

import io.github.gregorpoloczek.projectmaintainer.core.common.events.DomainObjectEvent;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import lombok.NonNull;

/**
 * Requests every service to clear all caches it holds about the given project (in memory and on disk), i.e.
 * everything that can be derived from the project again (e.g. analyses). The working copy is not affected.
 * <p>
 * Published while the project is locked for writing, hence listeners clear their caches synchronously, and must not
 * lock any other project.
 */
public class ClearProjectCachesEvent extends DomainObjectEvent<FQPN> implements ProjectRelatable {

    public ClearProjectCachesEvent(@NonNull ProjectRelatable projectRelatable) {
        super(projectRelatable.getFQPN());
    }

    @Override
    public FQPN getFQPN() {
        return this.getId();
    }
}
