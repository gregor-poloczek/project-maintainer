package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.Label;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.LabelService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events.ClearProjectCachesEvent;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events.ProjectDeletedEvent;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.ProjectDetachedEvent;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;

/**
 * Keeps the results of project analyses, in memory and in the workspace directory, so that they are reused as long as
 * their {@link AnalysisFingerprint} does not change, also after a restart of the application.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectAnalysisResultService {

    private final ProjectAnalysisStore store;
    private final AnalysisFingerprintRepository fingerprintRepository;
    private final LabelService labelService;

    /**
     * Returns whether the results of an analysis with the given fingerprint are available. Results stored in the
     * workspace directory are restored if necessary.
     */
    public boolean isAvailable(ProjectRelatable projectRelatable, WorkingCopy workingCopy,
                               AnalysisFingerprint fingerprint) {
        boolean inMemory = fingerprintRepository.find(projectRelatable)
                .filter(fingerprint::equals)
                .isPresent();
        return inMemory || restore(projectRelatable, workingCopy, fingerprint);
    }

    /**
     * Restores the stored results of the analysis of the given project, if they match the given fingerprint. Stored
     * results are either restored completely or not at all: if anything about them is invalid or outdated, they are
     * ignored, so that the project gets analyzed again.
     *
     * @return whether the results have been restored
     */
    public boolean restore(ProjectRelatable projectRelatable, WorkingCopy workingCopy,
                           AnalysisFingerprint fingerprint) {
        Optional<AnalysisFileV1> stored = store.read(projectRelatable);
        if (stored.isEmpty()) {
            return false;
        }
        AnalysisFileV1 file = stored.get();
        if (!fingerprint.equals(toFingerprint(file))) {
            log.info("Stored analysis of \"{}\" is outdated, it is not restored.", projectRelatable.getFQPN());
            return false;
        }

        List<Label> labels;
        try {
            // convert everything before anything is saved, so that nothing is restored partially
            labels = file.getLabels().stream().map(l -> toLabel(l, workingCopy)).toList();
        } catch (RuntimeException e) {
            log.warn("Stored analysis of \"{}\" is invalid, it is not restored.", projectRelatable.getFQPN(), e);
            return false;
        }
        labelService.save(projectRelatable, labels);
        fingerprintRepository.save(projectRelatable, fingerprint);
        log.info("Restored analysis of \"{}\" from {}.", projectRelatable.getFQPN(), file.getAnalyzedAt());
        return true;
    }

    /**
     * Saves the results of an analysis of the given project.
     */
    public void save(ProjectRelatable projectRelatable, AnalysisFingerprint fingerprint, Collection<Label> labels) {
        labelService.save(projectRelatable, labels);
        fingerprintRepository.save(projectRelatable, fingerprint);

        // the label service removes redundant labels, hence the saved labels are stored
        SortedSet<Label> savedLabels = labelService.find(projectRelatable);
        store.write(projectRelatable, AnalysisFileV1.builder()
                .version(AnalysisFileV1.VERSION)
                .commitHash(fingerprint.commitHash())
                .analyzedAt(Instant.now())
                .analyzers(fingerprint.analyzers())
                .labels(savedLabels.stream().map(ProjectAnalysisResultService::toLabelV1).toList())
                .build());
    }

    /**
     * Removes all results of analyses of the given project, in memory and in the workspace directory.
     */
    public void delete(ProjectRelatable projectRelatable) {
        labelService.delete(projectRelatable);
        fingerprintRepository.delete(projectRelatable);
        store.delete(projectRelatable);
    }

    @EventListener
    void on(ProjectDetachedEvent event) {
        delete(event);
    }

    @EventListener
    void on(ProjectDeletedEvent event) {
        delete(event);
    }

    @EventListener
    void on(ClearProjectCachesEvent event) {
        delete(event);
    }

    private static AnalysisFingerprint toFingerprint(AnalysisFileV1 file) {
        return new AnalysisFingerprint(file.getCommitHash(), file.getAnalyzers());
    }

    private static AnalysisFileV1.LabelV1 toLabelV1(Label label) {
        return AnalysisFileV1.LabelV1.builder()
                .value(label.getValue())
                .location(label.getLocation()
                        .map(l -> l.getRelativePath().toString())
                        .orElse(null))
                .build();
    }

    private static Label toLabel(AnalysisFileV1.LabelV1 labelV1, WorkingCopy workingCopy) {
        Label label = Label.fromString(Objects.requireNonNull(labelV1.getValue()));
        return labelV1.getLocation() == null ? label : label.withLocation(workingCopy.createLocation(labelV1.getLocation()));
    }
}
