package io.github.gregorpoloczek.projectmaintainer.core.common.service.progress;

public interface Interruptable {
    /**
     * For operations that cannot be interrupted.
     */
    Interruptable NEVER = () -> false;

    boolean isInterrupted();
}
