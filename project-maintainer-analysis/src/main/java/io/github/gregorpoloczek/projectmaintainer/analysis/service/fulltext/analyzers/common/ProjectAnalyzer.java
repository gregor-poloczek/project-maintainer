package io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext.analyzers.common;

import lombok.NonNull;

/**
 * Analyzes a project, and collects facts about it (e.g. labels).
 * <p>
 * An analyzer is identified by its fully qualified class name. The results of an analysis are reused (also after a
 * restart of the application), as long as the commit of the project, the participating analyzers and their versions
 * are the same.
 */
public interface ProjectAnalyzer {

    void analyze(@NonNull AnalysisContext context);

    /**
     * Returns the version of this analyzer. Must be increased whenever its behaviour changes (i.e. it would collect
     * different facts for the same project), so that analyses done before are not reused anymore.
     */
    int getVersion();
}
