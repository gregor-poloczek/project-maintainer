package io.github.gregorpoloczek.projectmaintainer.core.common.service.progress;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the interrupt handling of {@link InterruptableProjectOperationProgressListener}.
 */
class InterruptableProjectOperationProgressListenerTest {

    // the wrapped listener is irrelevant here, only the interrupt handling is tested
    private final InterruptableProjectOperationProgressListener<Void> listener =
            InterruptableProjectOperationProgressListener.of(ProjectOperationProgressListener.empty());

    /**
     * {@code interrupt()} may be called several times (e.g. the user clicks cancel twice) without any harm.
     */
    @Test
    void interrupt_setsInterrupted_andIsIdempotent() {
        assertThat(listener.isInterrupted()).isFalse();

        listener.interrupt();
        listener.interrupt();

        assertThat(listener.isInterrupted()).isTrue();
    }

    /**
     * Plain listeners (e.g. lambdas) cannot be interrupted.
     */
    @Test
    void defaultListener_isNotInterrupted() {
        assertThat(ProjectOperationProgressListener.empty().isInterrupted()).isFalse();
    }
}
