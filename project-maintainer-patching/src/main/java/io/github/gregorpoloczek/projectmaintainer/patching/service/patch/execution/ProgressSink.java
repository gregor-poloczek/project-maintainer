package io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgressListener;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationProgress.ProjectOperationProgressBuilder;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class ProgressSink<T> {

    private final ProjectOperationProgressBuilder<T> builder;
    private final ProjectOperationProgressListener<T> listener;

    public ProgressSink(ProjectOperationProgressListener<T> listener,
                        ProjectOperationProgressBuilder<T> builder) {
        this.listener = listener;
        this.builder = builder;
    }

    Integer totalProgress;
    Integer currentProgress;
    private String message;

    ProgressSink<T> total(int total) {
        this.currentProgress = 0;
        this.totalProgress = total;
        this.message = null;
        return this;
    }

    void done() {
        this.currentProgress++;
    }

    void next(String message) {
        this.message = message;
        this.currentProgress++;
        this.publish();
    }

    private void next() {
        this.message = null;
        this.currentProgress++;
        this.publish();
    }

    public void publish() {
        if (currentProgress > totalProgress) {
            log.warn("Progress has more effective steps than anticipated ones ({}/{}})",
                    currentProgress,
                    totalProgress);
        }
        log.info("{}/{} : {}", currentProgress, totalProgress, message);

        this.listener.onProgress(builder.progressTotal(totalProgress)
                .progressCurrent(currentProgress)
                .message(this.message)
                .build());
    }
}
