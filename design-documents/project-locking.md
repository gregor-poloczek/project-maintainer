# Project locking

* Every project can be subjected to direct file system access (i.e. files of the working copy are being read or
  manipulated).
* Multiple features can read a file simultaneously, but only one feature may write to a file at any given time.
* Every feature that accesses the file system must first ensure, that is has the right to access it.
    * Git operations (write-lock)
    * Patching (write-lock)
    * Analysis (read-lock)
    * Reporting (read-lock)
* Trying to access a project, will cause the thread to wait for a certain amount of time. After that time, the operation
  will fail with a dedicated exception.
* Projects allow getting access (read or write) via a dedicated "Facet".
* The Facet can also give information:
    * on whether the project is currently locked
    * what feature is locking it
    * what other feature try to acquire a lock
## Decisions

* The complete project is locked, independent of its working copy or any other files.
* The locks are held by the `ProjectLockService`, not by the objects representing a project (those are replaced, e.g.
  when projects are discovered again). Every project offers its lock as `ProjectLock` facet.
* The lock is reentrant per thread. While a feature waits for writing, new readers wait as well (writers are not
  starved).
* A feature that reads, but may decide to write later, must announce it by locking for upgradable reading
  (`UPGRADABLE_READ`). Only one feature at a time may hold the lock in this mode (besides any number of plain readers),
  so upgrades never wait for each other. It upgrades to writing once all other readers are done. Plain readers must
  not upgrade (fails immediately with a `ProjectLockUpgradeNotAllowedException`).
* `UPGRADABLE_READ` is also used by features that must not run in parallel with themselves, but with plain readers: an
  analysis locks for upgradable reading, since it writes its results (e.g. `analysis.yml`). A second analysis of the
  same project waits, then reuses the results of the first one. Features calling the analysis (e.g. reporting) lock
  for upgradable reading as well.
* Events about changes of a project (e.g. `ProjectDetachedEvent`) are published while the project is locked for
  writing, so that everything derived from it is cleaned up before anyone else can access the project.
* A thread may lock only one project at a time (fails immediately with a `MultipleProjectsLockedException`). Otherwise, two
  threads locking two projects in a different order would wait for each other.
* Waiting ends after `project-maintainer.project-lock-timeout` (default: 10s) with a `ProjectLockTimeoutException`, or
  as soon as the waiting operation is interrupted (`ProjectOperationInterruptedException`).
* The lock tracks which features hold it and wait for it (`ProjectLock.getState()`). Visualizing it in the UI comes
  later.
