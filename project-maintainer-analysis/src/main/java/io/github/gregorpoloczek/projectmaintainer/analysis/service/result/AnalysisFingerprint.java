package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Identifies the input of an analysis: as long as it does not change, the results of the analysis are reused.
 *
 * @param commitHash the hash of the commit that was analyzed
 * @param analyzers  the versions of the participating analyzers, by their id (the fully qualified class name)
 */
public record AnalysisFingerprint(String commitHash, SortedMap<String, Integer> analyzers) {

    public AnalysisFingerprint {
        analyzers = new TreeMap<>(analyzers);
    }
}
