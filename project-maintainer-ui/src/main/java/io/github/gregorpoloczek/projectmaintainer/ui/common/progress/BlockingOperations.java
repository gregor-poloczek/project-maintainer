package io.github.gregorpoloczek.projectmaintainer.ui.common.progress;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.InterruptableProjectOperationProgressListener;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgressListener;
import lombok.experimental.UtilityClass;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.function.Consumer;

/**
 * Bridges blocking operations into the reactive world of the UI, which orchestrates operations on several projects,
 * displays their progress, and allows cancelling them.
 */
@UtilityClass
public class BlockingOperations {

    /**
     * Runs the given blocking operation on {@link Schedulers#boundedElastic()} when subscribing, and emits the progress
     * it reports. The operation reports its outcome ({@code DONE} or {@code FAILED}) itself, this only completes or
     * fails the returned {@link Flux} accordingly.
     * <p>
     * Cancelling the subscription interrupts the operation, see {@link InterruptableProjectOperationProgressListener}.
     */
    public static <T> Flux<ProjectOperationProgress<T>> toFlux(Consumer<ProjectOperationProgressListener<T>> operation) {
        return Flux.<ProjectOperationProgress<T>>create(sink -> {
            // cancelling the subscription interrupts the operation
            var listener = InterruptableProjectOperationProgressListener.<T>of(sink::next);
            sink.onCancel(listener::interrupt);
            try {
                operation.accept(listener);
                sink.complete();
            } catch (Exception e) {
                sink.error(e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }
}
