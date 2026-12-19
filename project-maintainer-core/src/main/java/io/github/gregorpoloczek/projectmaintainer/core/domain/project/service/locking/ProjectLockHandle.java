package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

/**
 * An acquired {@link ProjectLock}. Closing it releases the lock (once, closing it again has no effect).
 * <p>
 * Must be closed by the thread that acquired it, preferably with try-with-resources.
 */
public interface ProjectLockHandle extends AutoCloseable {

    ProjectLockMode getMode();

    @Override
    void close();
}
