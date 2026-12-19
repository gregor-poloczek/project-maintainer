package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.ProjectOperationInterruptedException;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Read-write lock of a single project, see {@link ProjectLock}.
 * <p>
 * Unlike {@link java.util.concurrent.locks.ReentrantReadWriteLock}, it allows upgrading from reading to writing, and
 * keeps track of the features holding and waiting for it.
 */
@Slf4j
final class ProjectLockImpl implements ProjectLock {

    /**
     * Waiting threads check this often, whether their operation has been interrupted.
     */
    private static final long INTERRUPT_CHECK_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    private final FQPN fqpn;
    private final Supplier<Duration> timeout;

    private final ReentrantLock monitor = new ReentrantLock();
    private final Condition stateChanged = monitor.newCondition();

    // guarded by monitor
    private Hold writeHold;
    private final Map<Thread, Hold> readHolds = new LinkedHashMap<>();
    private final List<WaitingThread> waitingThreads = new ArrayList<>();

    ProjectLockImpl(FQPN fqpn, Supplier<Duration> timeout) {
        this.fqpn = fqpn;
        this.timeout = timeout;
    }

    @RequiredArgsConstructor
    private static final class Hold {
        final Thread thread;
        final ProjectFeature feature;
        final Instant since;
        int count;
    }

    private record WaitingThread(Thread thread, ProjectFeature feature, ProjectLockMode mode, Instant since) {
    }

    @Override
    public ProjectLockHandle lockForReading(ProjectFeature feature, Interruptable interruptable) {
        return acquire(ProjectLockMode.READ, feature, interruptable);
    }

    @Override
    public ProjectLockHandle lockForWriting(ProjectFeature feature, Interruptable interruptable) {
        return acquire(ProjectLockMode.WRITE, feature, interruptable);
    }

    @Override
    public ProjectLockState getState() {
        monitor.lock();
        try {
            return createState();
        } finally {
            monitor.unlock();
        }
    }

    private ProjectLockHandle acquire(ProjectLockMode mode, ProjectFeature feature, Interruptable interruptable) {
        Thread current = Thread.currentThread();
        monitor.lock();
        try {
            if (!canAcquire(mode, current)) {
                awaitAcquirable(mode, feature, interruptable, current);
            }
            grant(mode, feature, current);
            log.debug("{} locked \"{}\" for {}.", feature, fqpn, mode);
            return new Handle(mode, feature, current);
        } finally {
            monitor.unlock();
        }
    }

    private void awaitAcquirable(ProjectLockMode mode, ProjectFeature feature, Interruptable interruptable,
                                 Thread current) {
        Duration currentTimeout = timeout.get();
        long deadline = System.nanoTime() + currentTimeout.toNanos();
        WaitingThread waitingThread = new WaitingThread(current, feature, mode, Instant.now());
        waitingThreads.add(waitingThread);
        log.debug("{} waits for locking \"{}\" for {}.", feature, fqpn, mode);
        try {
            while (!canAcquire(mode, current)) {
                if (interruptable.isInterrupted()) {
                    throw new ProjectOperationInterruptedException(fqpn);
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new ProjectLockTimeoutException(fqpn, feature, mode, currentTimeout, createState());
                }
                stateChanged.awaitNanos(Math.min(remaining, INTERRUPT_CHECK_INTERVAL_NANOS));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProjectOperationInterruptedException(fqpn);
        } finally {
            waitingThreads.remove(waitingThread);
            // a thread waiting for writing holds back new readers, they may continue now
            stateChanged.signalAll();
        }
    }

    private boolean canAcquire(ProjectLockMode mode, Thread current) {
        if (writeHold != null) {
            // writing is exclusive, only the writing thread itself may lock again (for reading or writing)
            return writeHold.thread == current;
        }
        return switch (mode) {
            // reentrant reads are always granted (otherwise a reader could block itself), new readers give way to
            // threads waiting for writing
            case READ -> readHolds.containsKey(current) || waitingThreads.stream()
                    .noneMatch(w -> w.mode() == ProjectLockMode.WRITE && w.thread() != current);
            // also upgrades, if the current thread is the only reader
            case WRITE -> readHolds.keySet().stream().allMatch(t -> t == current);
        };
    }

    private void grant(ProjectLockMode mode, ProjectFeature feature, Thread current) {
        Hold hold = switch (mode) {
            case READ -> readHolds.computeIfAbsent(current, t -> new Hold(t, feature, Instant.now()));
            case WRITE -> {
                if (writeHold == null) {
                    writeHold = new Hold(current, feature, Instant.now());
                }
                yield writeHold;
            }
        };
        hold.count++;
    }

    private void release(ProjectLockMode mode, ProjectFeature feature, Thread owner) {
        monitor.lock();
        try {
            Hold hold = mode == ProjectLockMode.READ ? readHolds.get(owner) : writeHold;
            if (--hold.count == 0) {
                if (mode == ProjectLockMode.READ) {
                    readHolds.remove(owner);
                } else {
                    writeHold = null;
                }
            }
            log.debug("{} unlocked \"{}\" for {}.", feature, fqpn, mode);
            stateChanged.signalAll();
        } finally {
            monitor.unlock();
        }
    }

    private ProjectLockState createState() {
        List<ProjectLockState.Holder> holders = new ArrayList<>();
        if (writeHold != null) {
            holders.add(new ProjectLockState.Holder(writeHold.feature, ProjectLockMode.WRITE, writeHold.since));
        }
        readHolds.values().forEach(h -> holders.add(new ProjectLockState.Holder(h.feature, ProjectLockMode.READ, h.since)));
        List<ProjectLockState.Waiter> waiters = waitingThreads.stream()
                .map(w -> new ProjectLockState.Waiter(w.feature(), w.mode(), w.since()))
                .toList();
        return new ProjectLockState(holders, waiters);
    }

    private final class Handle implements ProjectLockHandle {
        @Getter
        private final ProjectLockMode mode;
        private final ProjectFeature feature;
        private final Thread owner;
        private final AtomicBoolean released = new AtomicBoolean(false);

        private Handle(ProjectLockMode mode, ProjectFeature feature, Thread owner) {
            this.mode = mode;
            this.feature = feature;
            this.owner = owner;
        }

        @Override
        public void close() {
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException("The lock of \"%s\" must be released by the thread that acquired it"
                        .formatted(fqpn));
            }
            if (released.compareAndSet(false, true)) {
                release(mode, feature, owner);
            }
        }
    }
}
