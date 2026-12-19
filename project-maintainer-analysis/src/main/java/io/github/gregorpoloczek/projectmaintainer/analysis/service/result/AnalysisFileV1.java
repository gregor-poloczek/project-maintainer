package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.SortedMap;

/**
 * Format of the file the results of the analysis of a project are stored in.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnalysisFileV1 {
    public static final String VERSION = "1";

    String version;
    String commitHash;
    Instant analyzedAt;
    /**
     * Versions of the participating analyzers, by their id.
     */
    SortedMap<String, Integer> analyzers;
    /**
     * Never missing in a valid file, an analysis without labels has an empty list.
     */
    List<LabelV1> labels;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LabelV1 {
        String value;
        /**
         * Path of the file the label was derived from, relative to the working copy (optional).
         */
        String location;
    }
}
