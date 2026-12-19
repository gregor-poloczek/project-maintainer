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