package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.facets.BelongsToWorkspace;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;

/**
 * Stores the results of the analysis of each project in a file ({@value #ANALYSIS_FILE}), in the workspace directory
 * (in a directory structure parallel to the working copies).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectAnalysisStore {

    static final String ANALYSIS_DIRECTORY = "analysis";
    static final String ANALYSIS_FILE = "analysis.yml";

    private final ProjectService projectService;

    private final YAMLMapper mapper = YAMLMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .build();

    /**
     * Reads the stored analysis of the given project. A missing, unreadable, incomplete or unsupported file is ignored
     * completely, i.e. treated as if the project had not been analyzed yet.
     */
    public Optional<AnalysisFileV1> read(ProjectRelatable projectRelatable) {
        Path file = getAnalysisFile(projectRelatable);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            AnalysisFileV1 content = mapper.readValue(file.toFile(), AnalysisFileV1.class);
            Optional<String> problem = findProblem(content);
            if (problem.isPresent()) {
                log.warn("Ignoring analysis of \"{}\" at {}, {}.", projectRelatable.getFQPN(), file, problem.get());
                return Optional.empty();
            }
            return Optional.of(content);
        } catch (JacksonException e) {
            log.warn("Ignoring analysis of \"{}\" at {}, it cannot be read.", projectRelatable.getFQPN(), file, e);
            return Optional.empty();
        }
    }

    private static Optional<String> findProblem(AnalysisFileV1 content) {
        if (content == null) {
            return Optional.of("it is empty");
        }
        if (!AnalysisFileV1.VERSION.equals(content.getVersion())) {
            return Optional.of("version %s is not supported".formatted(content.getVersion()));
        }
        if (StringUtils.isBlank(content.getCommitHash())) {
            return Optional.of("the commit hash is missing");
        }
        if (content.getAnalyzedAt() == null) {
            return Optional.of("the time of the analysis is missing");
        }
        if (content.getAnalyzers() == null
                || content.getAnalyzers().keySet().stream().anyMatch(StringUtils::isBlank)
                || content.getAnalyzers().values().stream().anyMatch(Objects::isNull)) {
            return Optional.of("the analyzers are missing or incomplete");
        }
        if (content.getLabels() == null
                || content.getLabels().stream().anyMatch(l -> l == null || StringUtils.isBlank(l.getValue()))) {
            return Optional.of("the labels are missing or incomplete");
        }
        return Optional.empty();
    }

    /**
     * Writes the analysis of the given project. The file is replaced atomically, hence it is never read partially
     * written.
     */
    public void write(ProjectRelatable projectRelatable, AnalysisFileV1 content) {
        Path file = getAnalysisFile(projectRelatable);
        try {
            Files.createDirectories(file.getParent());
            Path temporaryFile = Files.createTempFile(file.getParent(), ANALYSIS_FILE, ".tmp");
            try {
                mapper.writeValue(temporaryFile.toFile(), content);
                Files.move(temporaryFile, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporaryFile);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Removes everything stored about the analysis of the given project.
     */
    public void delete(ProjectRelatable projectRelatable) {
        Path directory = getAnalysisDirectory(projectRelatable);
        if (!Files.exists(directory)) {
            return;
        }
        try {
            FileUtils.deleteDirectory(directory.toFile());
            log.info("Deleted analysis of \"{}\" at {}.", projectRelatable.getFQPN(), directory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Path getAnalysisFile(ProjectRelatable projectRelatable) {
        return getAnalysisDirectory(projectRelatable).resolve(ANALYSIS_FILE);
    }

    private Path getAnalysisDirectory(ProjectRelatable projectRelatable) {
        FQPN fqpn = projectRelatable.getFQPN();
        return projectService.require(projectRelatable)
                .requireFacet(BelongsToWorkspace.class)
                .getWorkspace()
                .getDirectory()
                .resolve(ANALYSIS_DIRECTORY)
                .resolve(Path.of(fqpn.toString().replaceAll("::", "/")));
    }
}
