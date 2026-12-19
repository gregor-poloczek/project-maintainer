package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import io.github.gregorpoloczek.projectmaintainer.analysis.service.ProjectAnalysisService;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext.analyzers.misc.LanguageAnalyzer;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.Label;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.LabelService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.Project;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.Workspace;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.WorkspaceService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.facets.BelongsToWorkspace;
import io.github.gregorpoloczek.projectmaintainer.integrationtests.TestApplication;
import io.github.gregorpoloczek.projectmaintainer.integrationtests.support.IntegrationTestCleanupExtension;
import io.github.gregorpoloczek.projectmaintainer.integrationtests.support.IntegrationTestFileSystemProjectConnection;
import io.github.gregorpoloczek.projectmaintainer.integrationtests.support.ObservableTestAnalyzer;
import io.github.gregorpoloczek.projectmaintainer.integrationtests.support.ClearProjectCachesEventRecorder;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLockMode;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLockState;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLock;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopyService;
import lombok.SneakyThrows;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static io.github.gregorpoloczek.projectmaintainer.integrationtests.support.OperationProgressAssertions.requireDone;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(classes = TestApplication.class)
@ActiveProfiles("test")
@ExtendWith(IntegrationTestCleanupExtension.class)
class ProjectAnalysisPersistenceIntegrationTest {

    private static final Label JAVA = Label.of("lang", "java");
    private static final Label BOGUS = Label.of("bogus", "label");
    private static final YAMLMapper MAPPER = new YAMLMapper();

    @TempDir
    static Path workspacesDirectory;

    @TempDir
    static Path remoteRepositoriesDirectory;

    @Autowired
    WorkspaceService workspaceService;
    @Autowired
    ProjectService projectService;
    @Autowired
    WorkingCopyService workingCopyService;
    @Autowired
    ProjectAnalysisService projectAnalysisService;
    @Autowired
    LabelService labelService;
    @Autowired
    AnalysisFingerprintRepository fingerprintRepository;
    @Autowired
    ProjectAnalysisStore store;
    @Autowired
    ObservableTestAnalyzer observableTestAnalyzer;
    @Autowired
    ClearProjectCachesEventRecorder clearProjectCachesEventRecorder;

    private Path remoteRepository;
    private RevCommit commit;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("project-maintainer.workspaces-directory", () -> workspacesDirectory.toString());
    }

    @BeforeEach
    @SneakyThrows
    void setUp() {
        remoteRepository = remoteRepositoriesDirectory.resolve("repository");
        Files.createDirectories(remoteRepository.resolve("src"));
        Files.writeString(remoteRepository.resolve("src/Main.java"), "class Main {}\n");
        try (Git git = Git.init().setDirectory(remoteRepository.toFile()).call()) {
            git.add().addFilepattern(".").call();
            commit = git.commit().setMessage("Initial commit").call();
        }
    }

    @AfterEach
    @SneakyThrows
    void tearDown() {
        observableTestAnalyzer.reset();
        clearProjectCachesEventRecorder.reset();
        FileUtils.deleteDirectory(remoteRepository.toFile());
    }

    @Test
    void analysisIsStoredInWorkspaceDirectory() {
        Project project = createAttachedProject();

        analyze(project);

        AnalysisFileV1 file = store.read(project).orElseThrow();
        assertThat(store.getAnalysisFile(project)).startsWith(workspacesDirectory).exists();
        assertThat(file.getVersion()).isEqualTo(AnalysisFileV1.VERSION);
        assertThat(file.getCommitHash()).isEqualTo(commit.getName());
        assertThat(file.getAnalyzers()).containsEntry(LanguageAnalyzer.class.getName(), 1);
        assertThat(file.getLabels()).extracting(AnalysisFileV1.LabelV1::getValue).contains(JAVA.getValue());
    }

    @Test
    void storedAnalysisIsReusedAfterRestart() {
        Project project = createAttachedProject();
        analyze(project);
        Instant analyzedAt = store.read(project).orElseThrow().getAnalyzedAt();

        forgetInMemoryState(project);
        analyze(project);

        assertThat(labelService.hasLabel(project, JAVA)).isTrue();
        assertThat(store.read(project).orElseThrow().getAnalyzedAt())
                .as("project has not been analyzed again")
                .isEqualTo(analyzedAt);
    }

    @Test
    void storedAnalysisIsRestoredAsIs() {
        // proves that the bogus label used below is visible, whenever a stored analysis is restored
        Project project = createAttachedProject();
        analyze(project);
        modifyAnalysisFile(project, _ -> {
        });

        forgetInMemoryState(project);
        analyze(project);

        assertThat(labelService.find(project)).containsExactly(BOGUS);
    }

    static Stream<Arguments> invalidAnalysisFiles() {
        return Stream.of(
                corrupted("broken YAML", "version: [\"1\"\nlabels: {"),
                corrupted("empty file", ""),
                corrupted("not an analysis", "- just\n- a\n- list\n"),
                modified("unsupported version", root -> root.put("version", "2")),
                modified("missing version", root -> root.remove("version")),
                modified("missing commit hash", root -> root.remove("commit-hash")),
                modified("other commit hash", root -> root.put("commit-hash", "0".repeat(40))),
                modified("missing time of analysis", root -> root.remove("analyzed-at")),
                modified("invalid time of analysis", root -> root.put("analyzed-at", "yesterday")),
                modified("missing analyzers", root -> root.remove("analyzers")),
                modified("null analyzers", root -> root.putNull("analyzers")),
                modified("other analyzer version", root -> analyzers(root).put(LanguageAnalyzer.class.getName(), 0)),
                modified("missing analyzer version", root -> analyzers(root).putNull(LanguageAnalyzer.class.getName())),
                modified("invalid analyzer version", root -> analyzers(root).put(LanguageAnalyzer.class.getName(), "one")),
                modified("analyzer missing", root -> analyzers(root).remove(LanguageAnalyzer.class.getName())),
                modified("unknown analyzer", root -> analyzers(root).put("com.example.UnknownAnalyzer", 1)),
                modified("missing labels", root -> root.remove("labels")),
                modified("null labels", root -> root.putNull("labels")),
                modified("label without value", root -> ((ArrayNode) root.get("labels")).addObject().put("location", "pom.xml")),
                modified("null label", root -> ((ArrayNode) root.get("labels")).addNull()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidAnalysisFiles")
    void invalidStoredAnalysisIsIgnoredCompletely(String description, BiConsumer<Path, YAMLMapper> corruption) {
        Project project = createAttachedProject();
        analyze(project);
        modifyAnalysisFile(project, _ -> {
        });
        corruption.accept(store.getAnalysisFile(project), MAPPER);

        forgetInMemoryState(project);
        analyze(project);

        assertThat(labelService.find(project)).contains(JAVA).doesNotContain(BOGUS);
        AnalysisFileV1 reanalyzed = store.read(project).orElseThrow();
        assertThat(reanalyzed.getCommitHash()).isEqualTo(commit.getName());
        assertThat(reanalyzed.getAnalyzers()).containsEntry(LanguageAnalyzer.class.getName(), 1);
        assertThat(reanalyzed.getLabels()).extracting(AnalysisFileV1.LabelV1::getValue)
                .contains(JAVA.getValue())
                .doesNotContain(BOGUS.getValue());
    }

    private static Arguments corrupted(String description, String content) {
        BiConsumer<Path, YAMLMapper> corruption = (file, _) -> write(file, content);
        return Arguments.of(description, corruption);
    }

    private static Arguments modified(String description, Consumer<ObjectNode> modification) {
        BiConsumer<Path, YAMLMapper> corruption = (file, mapper) -> {
            ObjectNode root = (ObjectNode) mapper.readTree(file.toFile());
            modification.accept(root);
            mapper.writeValue(file.toFile(), root);
        };
        return Arguments.of(description, corruption);
    }

    private static ObjectNode analyzers(ObjectNode root) {
        return (ObjectNode) root.get("analyzers");
    }

    @SneakyThrows
    private static void write(Path file, String content) {
        Files.writeString(file, content);
    }

    /**
     * Replaces the labels of the stored analysis with a bogus label (which no analyzer creates), keeping the file
     * valid otherwise, then applies the given modification.
     */
    private void modifyAnalysisFile(Project project, Consumer<ObjectNode> modification) {
        Path file = store.getAnalysisFile(project);
        ObjectNode root = (ObjectNode) MAPPER.readTree(file.toFile());
        ArrayNode labels = root.putArray("labels");
        labels.addObject().put("value", BOGUS.getValue());
        modification.accept(root);
        MAPPER.writeValue(file.toFile(), root);
    }

    @Test
    void analysesOfTheSameProjectDoNotRunInParallel() throws Exception {
        Project project = createAttachedProject();
        observableTestAnalyzer.block();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> analyze(project));
            observableTestAnalyzer.awaitEntered();

            Future<?> second = executor.submit(() -> analyze(project));
            ProjectLock lock = project.requireFacet(ProjectLock.class);
            await(() -> lock.getState().waiters().stream()
                    .anyMatch(w -> w.feature().equals(ProjectFeature.ANALYSIS)));
            // other readers are not affected by a running analysis
            try (var _ = lock.lockForReading(ProjectFeature.REPORTING, Interruptable.NEVER)) {
                assertThat(labelService.find(project)).isEmpty();
            }

            observableTestAnalyzer.release();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            observableTestAnalyzer.release();
            executor.shutdownNow();
        }

        assertThat(observableTestAnalyzer.getAnalyses())
                .as("the second analysis reuses the results of the first one")
                .isEqualTo(1);
        assertThat(labelService.hasLabel(project, JAVA)).isTrue();
    }

    @Test
    void storedAnalysisIsDeletedWhenProjectCachesAreCleared() throws Exception {
        Project project = createAttachedProject();
        analyze(project);
        Workspace workspace = project.requireFacet(BelongsToWorkspace.class).getWorkspace();
        Path analysisDirectory = store.getAnalysisFile(project).getParent();
        Path luceneDirectory = workspace.getDirectory().resolve("lucene-cache")
                .resolve(project.getFQPN().toString().replace("::", "/"));
        Path workingCopyDirectory = workingCopyService.require(project).getDirectory().toPath();
        assertThat(luceneDirectory).exists();

        int cleared = workspaceService.clearProjectCaches(workspace);

        assertThat(cleared).isEqualTo(1);
        assertThat(clearProjectCachesEventRecorder.getLockStates().get(project.getFQPN()).holders())
                .as("event is published while the project is locked for writing")
                .extracting(ProjectLockState.Holder::feature, ProjectLockState.Holder::mode)
                .containsExactly(tuple(ProjectFeature.CACHES, ProjectLockMode.WRITE));
        assertThat(analysisDirectory).doesNotExist();
        assertThat(luceneDirectory).doesNotExist();
        assertThat(labelService.find(project)).isEmpty();
        assertThat(fingerprintRepository.find(project)).isEmpty();
        assertThat(workingCopyService.isAttached(project)).isTrue();
        assertThat(workingCopyDirectory.resolve("src/Main.java")).exists();

        // the project gets analyzed from scratch
        analyze(project);
        assertThat(labelService.hasLabel(project, JAVA)).isTrue();
        assertThat(store.getAnalysisFile(project)).exists();
    }

    @Test
    void storedAnalysisIsDeletedOnDetach() {
        Project project = createAttachedProject();
        analyze(project);
        Path analysisFile = store.getAnalysisFile(project);
        assertThat(analysisFile).exists();

        requireDone(listener -> workingCopyService.detachProject(project, listener), Void.class);

        assertThat(analysisFile.getParent()).doesNotExist();
        assertThat(labelService.find(project)).isEmpty();
        assertThat(fingerprintRepository.find(project)).isEmpty();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition met in time").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private void analyze(Project project) {
        requireDone(listener -> projectAnalysisService.analyze(project, listener), Void.class);
    }

    /**
     * Simulates a restart of the application.
     */
    private void forgetInMemoryState(Project project) {
        labelService.delete(project);
        fingerprintRepository.delete(project);
        assertThat(labelService.find(project)).isEmpty();
    }

    private Project createAttachedProject() {
        Workspace workspace = workspaceService.createWorkspace(getClass().getSimpleName());
        workspace = workspaceService.updateConnections(workspace,
                List.of(IntegrationTestFileSystemProjectConnection.builder()
                        .remoteRepository(remoteRepository)
                        .build()));
        workspaceService.discoverProjects(workspace, _ -> {
        });
        List<Project> projects = projectService.findAllByWorkspaceId(workspace.getId());
        assertThat(projects).hasSize(1);
        Project project = projects.getFirst();
        requireDone(listener -> workingCopyService.attachProject(project, listener), Void.class);
        return project;
    }
}
