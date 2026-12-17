package io.github.gregorpoloczek.projectmaintainer.core.common.service.progress;

public interface ProjectOperationProgressListener<T>
        extends OperationProgressListener<T, ProjectOperationProgress<T>>, Interruptable {

    void onProgress(ProjectOperationProgress<T> progress);

    /**
     * Listeners are not interrupted by default, which keeps this a functional interface (e.g. for lambdas only
     * receiving progress).
     */
    @Override
    default boolean isInterrupted() {
        return false;
    }

    static <T> ProjectOperationProgressListener<T> empty() {
        return _ -> {
        };
    }

}
