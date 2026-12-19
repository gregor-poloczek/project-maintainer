package io.github.gregorpoloczek.projectmaintainer.integrationtests.support;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events.ClearProjectCachesEvent;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLock;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLockState;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records the state of the lock of each project, at the time a {@link ClearProjectCachesEvent} was published for it.
 */
@Component
@RequiredArgsConstructor
public class ClearProjectCachesEventRecorder {

    private final ProjectService projectService;
    private final Map<FQPN, ProjectLockState> lockStates = new ConcurrentHashMap<>();

    @EventListener
    void on(ClearProjectCachesEvent event) {
        lockStates.put(event.getFQPN(), projectService.require(event).requireFacet(ProjectLock.class).getState());
    }

    public Map<FQPN, ProjectLockState> getLockStates() {
        return Map.copyOf(lockStates);
    }

    public void reset() {
        lockStates.clear();
    }
}
