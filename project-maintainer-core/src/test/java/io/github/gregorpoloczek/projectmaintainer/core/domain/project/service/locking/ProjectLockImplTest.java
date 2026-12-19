package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationInterruptedException;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature.ANALYSIS;
import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature.GIT;
import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature.PATCHING;
import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature.REPORTING;
import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLockMode.READ;
import static io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLockMode.WRITE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ProjectLockImplTest {

    private static final FQPN FQPN_ = new FQPN(List.of("test", "owner", "repository"));
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(300);
    private static final Duration LONG_TIMEOUT = Duration.ofSeconds(30);

    private final ExecutorService executor = Executors.newCachedThreadPool();

    @AfterEach
    void shutdownExecutor() {
        executor.shutdownNow();
    }

    @Test
    void severalFeaturesReadAtTheSameTime() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> SHORT_TIMEOUT);

        try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
            inOtherThread(() -> {
                try (var _ = lock.lockForReading(REPORTING, Interruptable.NEVER)) {
                    assertThat(lock.getState().holders())
                            .extracting(ProjectLockState.Holder::feature, ProjectLockState.Holder::mode)
                            .containsExactly(
                                    tuple(ANALYSIS, READ),
                                    tuple(REPORTING, READ));
                }
            }).get(5, TimeUnit.SECONDS);
        }
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void writingIsExclusive_otherFeatureTimesOut() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> SHORT_TIMEOUT);

        try (var _ = lock.lockForWriting(PATCHING, Interruptable.NEVER)) {
            Future<?> reader = inOtherThread(() -> lock.lockForReading(ANALYSIS, Interruptable.NEVER));

            assertThatThrownBy(() -> reader.get(5, TimeUnit.SECONDS))
                    .cause()
                    .isInstanceOfSatisfying(ProjectLockTimeoutException.class, e -> {
                        assertThat(e.getFQPN()).isEqualTo(FQPN_);
                        assertThat(e.getFeature()).isEqualTo(ANALYSIS);
                        assertThat(e.getMode()).isEqualTo(READ);
                        assertThat(e.getState().holders()).extracting(ProjectLockState.Holder::feature)
                                .containsExactly(PATCHING);
                        assertThat(e).hasMessageContaining("locked by Patching (WRITE)");
                    });
        }
        // the timed out waiter is gone
        assertThat(lock.getState().waiters()).isEmpty();
    }

    @Test
    void writerWaitsUntilReadersAreDone() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> LONG_TIMEOUT);

        Future<?> writer;
        try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
            writer = inOtherThread(() -> {
                try (var _ = lock.lockForWriting(GIT, Interruptable.NEVER)) {
                    assertThat(lock.getState().holders()).extracting(ProjectLockState.Holder::feature)
                            .containsExactly(GIT);
                }
            });
            awaitCondition(() -> !lock.getState().waiters().isEmpty());

            assertThat(lock.getState().waiters())
                    .extracting(ProjectLockState.Waiter::feature, ProjectLockState.Waiter::mode)
                    .containsExactly(tuple(GIT, WRITE));
            assertThat(writer).isNotDone();
        }
        writer.get(5, TimeUnit.SECONDS);
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void readerCanUpgradeToWriting() {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> SHORT_TIMEOUT);

        try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
            try (var write = lock.lockForWriting(PATCHING, Interruptable.NEVER)) {
                assertThat(write.getMode()).isEqualTo(WRITE);
                assertThat(lock.getState().holders())
                        .extracting(ProjectLockState.Holder::feature, ProjectLockState.Holder::mode)
                        .containsExactly(
                                tuple(PATCHING, WRITE),
                                tuple(ANALYSIS, READ));
            }
            // back to reading only
            assertThat(lock.getState().holders()).extracting(ProjectLockState.Holder::mode).containsExactly(READ);
        }
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void upgradeWaitsUntilOtherReadersAreDone() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> LONG_TIMEOUT);
        CountDownLatch otherReaderLocked = new CountDownLatch(1);
        CountDownLatch releaseOtherReader = new CountDownLatch(1);
        CountDownLatch upgraded = new CountDownLatch(1);

        Future<?> otherReader = inOtherThread(() -> {
            try (var _ = lock.lockForReading(REPORTING, Interruptable.NEVER)) {
                otherReaderLocked.countDown();
                releaseOtherReader.await();
            }
        });
        otherReaderLocked.await();

        Future<?> upgrading = inOtherThread(() -> {
            try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER);
                 var _ = lock.lockForWriting(PATCHING, Interruptable.NEVER)) {
                upgraded.countDown();
            }
        });
        awaitCondition(() -> !lock.getState().waiters().isEmpty());
        assertThat(upgraded.getCount()).isOne();

        releaseOtherReader.countDown();
        otherReader.get(5, TimeUnit.SECONDS);
        upgrading.get(5, TimeUnit.SECONDS);
        assertThat(upgraded.getCount()).isZero();
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void twoReadersUpgradingAtTheSameTimeTimeOut() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> SHORT_TIMEOUT);
        CountDownLatch bothReading = new CountDownLatch(2);

        Runnable upgrade = () -> {
            try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
                bothReading.countDown();
                await(bothReading);
                lock.lockForWriting(PATCHING, Interruptable.NEVER).close();
            }
        };
        Future<?> first = inOtherThread(upgrade::run);
        Future<?> second = inOtherThread(upgrade::run);

        // at least one of them gives up, which allows the other one to upgrade
        int timedOut = 0;
        for (Future<?> future : List.of(first, second)) {
            try {
                future.get(5, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ProjectLockTimeoutException.class);
                timedOut++;
            }
        }
        assertThat(timedOut).isPositive();
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void waitingStopsAsSoonAsTheOperationIsInterrupted() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> LONG_TIMEOUT);
        AtomicBoolean interrupted = new AtomicBoolean(false);

        try (var _ = lock.lockForWriting(GIT, Interruptable.NEVER)) {
            Future<?> waiting = inOtherThread(() -> lock.lockForWriting(PATCHING, interrupted::get));
            awaitCondition(() -> !lock.getState().waiters().isEmpty());

            long start = System.nanoTime();
            interrupted.set(true);

            assertThatThrownBy(() -> waiting.get(5, TimeUnit.SECONDS))
                    .cause()
                    .isInstanceOf(ProjectOperationInterruptedException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
            assertThat(lock.getState().waiters()).isEmpty();
        }
    }

    @Test
    void waitingWriterHoldsBackNewReaders_butNotReentrantOnes() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> LONG_TIMEOUT);
        AtomicBoolean writerInterrupted = new AtomicBoolean(false);

        try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
            Future<?> writer = inOtherThread(() -> lock.lockForWriting(GIT, writerInterrupted::get));
            awaitCondition(() -> lock.getState().waiters().size() == 1);

            // a new reader has to wait for the writer
            Future<?> newReader = inOtherThread(() -> lock.lockForReading(REPORTING, Interruptable.NEVER).close());
            awaitCondition(() -> lock.getState().waiters().size() == 2);

            // a thread reading already may read again
            try (var _ = lock.lockForReading(ANALYSIS, Interruptable.NEVER)) {
                assertThat(lock.getState().holders()).hasSize(1);
            }
            assertThat(newReader).isNotDone();

            // once the writer gives up, the new reader may read
            writerInterrupted.set(true);
            assertThatThrownBy(() -> writer.get(5, TimeUnit.SECONDS))
                    .cause()
                    .isInstanceOf(ProjectOperationInterruptedException.class);
            newReader.get(5, TimeUnit.SECONDS);
        }
        assertThat(lock.isLocked()).isFalse();
    }

    @Test
    void lockIsReleasedByTheAcquiringThreadOnly_andOnlyOnce() throws Exception {
        ProjectLockImpl lock = new ProjectLockImpl(FQPN_, () -> SHORT_TIMEOUT);
        ProjectLockHandle handle = lock.lockForWriting(GIT, Interruptable.NEVER);

        assertThatThrownBy(() -> inOtherThread(handle::close).get(5, TimeUnit.SECONDS))
                .cause()
                .isInstanceOf(IllegalStateException.class);
        assertThat(lock.isLocked()).isTrue();

        handle.close();
        handle.close();
        assertThat(lock.isLocked()).isFalse();
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private Future<?> inOtherThread(ThrowingRunnable runnable) {
        return executor.submit(() -> {
            runnable.run();
            return null;
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void awaitCondition(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Condition not met in time");
            }
            Thread.sleep(10);
        }
    }
}
