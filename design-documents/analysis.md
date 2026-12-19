# Analysis

* Any project analysis creates data
* An analysis is never done more once, as long as these conditions hold:
    * the commit hash didn't change since the last analysis
    * No new ProjectAnalyzer want to participate
    * No ProjectAnalyzer that wants to participate changed its behaviour (indicated by a version number provider by the
      ProjectAnalyzer)
* The state of the analysis is held in the workspace directory just like working copies, albeit in the parallel
  directory structure.

## Decisions

* The results of the analysis of a project are stored in `<workspace>/analysis/<project>/analysis.yml` (versioned file
  format, written atomically). The file is the source of truth, labels are held in memory for queries.
* An analyzer is identified by its fully qualified class name, a changed behaviour by its version
  (`ProjectAnalyzer#getVersion`).
* An analysis is reused (fingerprint), as long as the full commit hash, the set of participating analyzers and their
  versions are the same. Otherwise the project is analyzed again, and the file is replaced.
* Stored analyses are restored on startup (`ApplicationReadyEvent`), and on demand before analyzing a project.
* Detaching or deleting a project removes its analysis from memory and from disk.
* The Lucene full text index is not affected (yet), it keeps its own state.
* Analyses are project caches: they are removed on a `ClearProjectCachesEvent` (button *Clear project caches* in the
  workspace view, `WorkspaceService#clearProjectCaches`). The event is published per project, one after another, while
  the project is locked for writing. Working copies are kept.
