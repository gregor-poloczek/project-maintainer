package io.github.gregorpoloczek.projectmaintainer.integrationtests.support;

import io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext.analyzers.common.AnalysisContext;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext.analyzers.common.ProjectAnalyzer;
import lombok.NonNull;
import org.springframework.stereotype.Component;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Analyzer that counts how often it analyzed a project, and that can be blocked, to keep an analysis running.
 */
@Component
public class ObservableTestAnalyzer implements ProjectAnalyzer {

    private final AtomicInteger analyses = new AtomicInteger();
    private volatile CountDownLatch entered = new CountDownLatch(0);
    private volatile CountDownLatch released = new CountDownLatch(0);

    @Override
    public int getVersion() {
        return 1;
    }

    @Override
    public void analyze(@NonNull AnalysisContext context) {
        analyses.incrementAndGet();
        entered.countDown();
        try {
            if (!released.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Analyzer has not been released in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /**
     * Blocks all following analyses until {@link #release()} is called.
     */
    public void block() {
        entered = new CountDownLatch(1);
        released = new CountDownLatch(1);
    }

    public void awaitEntered() throws InterruptedException {
        if (!entered.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No analysis has been started in time");
        }
    }

    public void release() {
        released.countDown();
    }

    public int getAnalyses() {
        return analyses.get();
    }

    public void reset() {
        release();
        analyses.set(0);
        entered = new CountDownLatch(0);
        released = new CountDownLatch(0);
    }
}
