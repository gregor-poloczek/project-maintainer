package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

/**
 * The kind of access to the files of a project.
 */
public enum ProjectLockMode {
    /**
     * Files are only read. Several features may read at the same time.
     */
    READ,
    /**
     * Files are read, but the feature may decide to write later (upgrading the lock to {@link #WRITE}). Only one
     * feature at a time may hold the lock in this mode, besides any number of features reading.
     */
    UPGRADABLE_READ,
    /**
     * Files are manipulated. Only one feature may write at a time, while nobody else reads.
     */
    WRITE
}
