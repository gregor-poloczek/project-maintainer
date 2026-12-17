package io.github.gregorpoloczek.projectmaintainer.integrationtests.support;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgressListener;
import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@UtilityClass
public class OperationProgressAssertions {

    /**
     * A blocking operation reporting its progress to the given listener, e.g.
     * {@code requireDone(listener -> patchService.applyPatch(..., listener), PatchExecutionResult.class)}.
     */
    @FunctionalInterface
    public interface BlockingOperation<T> {
        void run(ProjectOperationProgressListener<T> progressListener);
    }

    /**
     * Runs the given blocking operation and returns its final progress, which has to be in state
     * {@link OperationProgress.State#DONE}. Failures of the operation are propagated.
     *
     * @param resultType the type of the result of the operation ({@link Void} if it has none), only used to infer the
     *                   type of progress
     */
    public static <T> ProjectOperationProgress<T> requireDone(BlockingOperation<T> operation, Class<T> resultType) {
        List<ProjectOperationProgress<T>> progress = new ArrayList<>();
        ProjectOperationProgressListener<T> listener = progress::add;
        operation.run(listener);
        assertThat(progress).isNotEmpty();
        assertThat(progress.getLast().getState()).isEqualTo(OperationProgress.State.DONE);

        progress.getLast().getResult().ifPresent(r -> assertThat(r).isInstanceOf(resultType));

        return progress.getLast();
    }
}
