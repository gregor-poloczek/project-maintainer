package io.github.gregorpoloczek.projectmaintainer.reporting;

import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.Label;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.label.LabelService;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.ProjectAnalysisService;
import io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext.ProjectFullTextSearchService;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.GenericOperationProgress;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.GenericOperationProgress.GenericOperationProgressBuilder;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgress.State;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.OperationProgressListener;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.Project;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectFileLocation;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.reporting.projectreport.ColumnTextAlignment;
import io.github.gregorpoloczek.projectmaintainer.reporting.projectreport.ProjectReport;
import io.github.gregorpoloczek.projectmaintainer.reporting.projectreport.ProjectReportCell;
import io.github.gregorpoloczek.projectmaintainer.reporting.common.ReportColumn;
import io.github.gregorpoloczek.projectmaintainer.reporting.projectreport.ProjectReportDefinition;
import io.github.gregorpoloczek.projectmaintainer.reporting.projectreport.ProjectReportRow;
import io.github.gregorpoloczek.projectmaintainer.reporting.config.ProjectReportConfig;
import io.github.gregorpoloczek.projectmaintainer.reporting.config.ColumnConfig;
import io.github.gregorpoloczek.projectmaintainer.reporting.config.ReportConfig;
import io.github.gregorpoloczek.projectmaintainer.reporting.config.ReportFile;
import io.github.gregorpoloczek.projectmaintainer.reporting.common.ReportCellBooleanValue;
import io.github.gregorpoloczek.projectmaintainer.reporting.common.ReportCellErrorValue;
import io.github.gregorpoloczek.projectmaintainer.reporting.common.ReportCellStringValue;
import io.github.gregorpoloczek.projectmaintainer.reporting.common.ReportCellValue;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopyService;
import io.github.gregorpoloczek.projectmaintainer.core.common.service.progress.Interruptable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectFeature;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking.ProjectLock;
import jakarta.annotation.PostConstruct;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReportGeneratorService {

    /**
     * Number of projects analyzed at the same time while generating a report.
     */
    private static final int ANALYSIS_PARALLELISM = Runtime.getRuntime().availableProcessors();

    private final LabelService labelService;
    private final WorkingCopyService workingCopyService;
    private final ProjectService projectService;
    private final ProjectAnalysisService projectAnalysisService;
    private final ProjectFullTextSearchService projectFullTextSearchService;


    @Value("file:./.reports/*.yml")
    private Resource[] reportFiles;

    private final SortedMap<String, ReportConfig> reportConfigs =
            Collections.synchronizedSortedMap(new TreeMap<>());

    @PostConstruct
    void init() {
        ObjectMapper objectMapper = YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
                .build();
        for (Resource resource : reportFiles) {
            try {
                ReportFile reportFile;
                try (InputStream in = resource.getInputStream()) {
                    reportFile = objectMapper.readValue(in, ReportFile.class);
                }

                try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
                    Validator validator = factory.getValidator();

                    Set<ConstraintViolation<ReportFile>> violations = validator.validate(reportFile);
                    if (!violations.isEmpty()) {
                        String text = violations.stream()
                                .map(v -> "* " +
                                        v.getPropertyPath() + ": " + v.getInvalidValue() + " -> " + v.getMessage())
                                .collect(Collectors.joining("\n"));
                        throw new IllegalStateException(
                                "Yaml \"%s\" is invalid:%n%s".formatted(resource.getFilename(), text));
                    }
                }

                String reportId = FilenameUtils.removeExtension(resource.getFile().getName());
                reportFile.getReport().setId(reportId);
                reportConfigs.put(reportId, reportFile.getReport());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public List<ProjectReportConfig> getProjectReportConfigs() {
        return this.reportConfigs.values().stream()
                .filter(ProjectReportConfig.class::isInstance)
                .map(ProjectReportConfig.class::cast)
                .toList();
    }

    /**
     * Generates the given report for all attached projects of the given workspace. The projects are analyzed in
     * parallel beforehand.
     * <p>
     * Blocks until the report has been generated. Each analyzed project is reported as {@code RUNNING} progress
     * carrying the report so far, the outcome ({@code DONE} carrying the report, or {@code FAILED}) is reported once to
     * the given listener.
     *
     * @return the generated report
     */
    public ProjectReport generateProjectReport(String workspaceId, String reportId,
                                               OperationProgressListener<ProjectReport, GenericOperationProgress<ProjectReport>> progressListener) {
        try {
            ReportConfig reportConfig = this.reportConfigs.get(reportId);
            if (reportConfig == null) {
                throw new IllegalArgumentException("Cannot find report definition with id " + reportId);
            }
            if (!(reportConfig instanceof ProjectReportConfig projectReportConfig)) {
                throw new IllegalArgumentException("Report definition is not of type project-report");
            }

            List<Project> projects = projectService.findAllByWorkspaceId(workspaceId)
                    .stream()
                    .filter(workingCopyService::isAttached).toList();

            ProjectReport report = this.buildReport(projectReportConfig);

            GenericOperationProgressBuilder<ProjectReport> progress =
                    GenericOperationProgress.<ProjectReport>builder()
                            .result(report)
                            .progressTotal(projects.size());
            progressListener.onProgress(progress.state(State.SCHEDULED).progressCurrent(0).build());

            this.analyzeAndAddToReport(projects, projectReportConfig, report, progress, progressListener);

            progressListener.onProgress(progress.state(State.DONE).progressCurrent(projects.size()).build());
            return report;
        } catch (RuntimeException e) {
            // every kind of failure is reported exactly once
            progressListener.onProgress(GenericOperationProgress.<ProjectReport>builder()
                    .state(State.FAILED)
                    .throwable(e)
                    .build());
            throw e;
        }
    }

    /**
     * Analyzes the given projects in parallel, and adds each of them to the report as soon as it has been analyzed.
     * Adding to the report and reporting the progress happen one at a time. If one analysis fails, the others are
     * cancelled.
     */
    private void analyzeAndAddToReport(List<Project> projects, ProjectReportConfig reportConfig, ProjectReport report,
                                       GenericOperationProgressBuilder<ProjectReport> progress,
                                       OperationProgressListener<ProjectReport, GenericOperationProgress<ProjectReport>> progressListener) {
        Object lock = new Object();
        AtomicInteger analyzed = new AtomicInteger(0);
        ExecutorService executor = Executors.newFixedThreadPool(ANALYSIS_PARALLELISM);
        try {
            List<Future<?>> analyses = projects.stream()
                    .<Future<?>>map(project -> executor.submit(() -> {
                        // the project must not change between analyzing it and adding it to the report, the analysis
                        // requires the lock for upgradable reading (it excludes other analyses)
                        try (var _ = project.requireFacet(ProjectLock.class)
                                .lockForUpgradableReading(ProjectFeature.REPORTING, Interruptable.NEVER)) {
                            projectAnalysisService.analyze(project, _ -> {
                            });
                            synchronized (lock) {
                                addToReport(report, reportConfig, project);
                                progressListener.onProgress(progress.state(State.RUNNING)
                                        .progressCurrent(analyzed.incrementAndGet())
                                        .build());
                            }
                        }
                    }))
                    .toList();
            for (Future<?> analysis : analyses) {
                analysis.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Report generation has been interrupted", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException re ? re : new IllegalStateException(e.getCause());
        } finally {
            // cancels the remaining analyses on failure or interrupt
            executor.shutdownNow();
        }
    }

    private void addToReport(ProjectReport report, ProjectReportConfig reportConfig, Project project) {
        ProjectReportRow row = generateRow(reportConfig, project);

        boolean addRow;
        Optional<List<String>> requiredLabels = reportConfig.getRequiredLabels();
        if (requiredLabels.isPresent()) {
            // row is visible, if it matches the required labels
            addRow = labelService.hasLabelsMatchingAll(project, requiredLabels.get());
        } else {
            // default case: row is visible only at least cell has a value
            addRow = row.getCells().stream().anyMatch(c -> c.getValue() != null);
        }

        if (addRow) {
            List<ProjectReportRow> rows = new ArrayList<>(report.getRows());
            rows.add(row);
            rows.sort(Comparator.comparing(r -> r.getProject().getFQPN()));
            report.setRows(rows);
        }
    }

    private ProjectReportRow generateRow(ProjectReportConfig reportConfig, Project project) {
        ProjectReportRow row = new ProjectReportRow(project);
        for (ColumnConfig column : reportConfig.getColumns()) {
            ReportCellValue value = generateReportCellValue(project, column);
            ProjectReportCell cell = ProjectReportCell.builder().value(value).build();
            row.getCells().add(cell);
        }
        return row;
    }

    private ReportCellValue generateReportCellValue(Project project, ColumnConfig column) {
        // TODO multiple values per cell

        ReportCellValue value;
        if (column.getFilePresence() != null) {
            // TODO with text optional machen
            List<ProjectFileLocation> textMatches = projectFullTextSearchService.search(project,
                    column.getFilePresence().getFile(),
                    "\"" + column.getFilePresence().getWithText() + "\"");

            List<ProjectFileLocation> fileMatches = projectFullTextSearchService.search(project,
                    column.getFilePresence().getFile());

            // TODO das pfad filtering über den index machen (path steht bereits im document)
            value = textMatches.stream()
                    .findFirst()
                    .map(location -> ReportCellBooleanValue.builder().booleanValue(true).location(location).build())
                    .orElseGet(() -> fileMatches.stream()
                            .findFirst()
                            .map(location -> ReportCellBooleanValue.builder()
                                    .booleanValue(false)
                                    .location(location)
                                    .build())
                            .orElseGet(() -> ReportCellBooleanValue.builder().booleanValue(false).build()));
        } else if (column.getLabelBase() != null) {
            value = this.labelService.findLabelsByBase(project, Label.fromString(column.getLabelBase()))
                    .stream()
                    .findFirst()
                    .map(label -> {
                        if (label.getLocation().isPresent()) {
                            return ReportCellStringValue.builder()
                                    .stringValue(label.getLastSegment())
                                    .location(label.getLocation().get())
                                    .build();
                        } else {
                            return ReportCellStringValue.builder().stringValue(label.getLastSegment()).build();
                        }
                    }).orElse(null);
        } else if (column.getLabelPresence() != null) {
            boolean hasLabel = this.labelService.hasLabel(project, Label.fromString(column.getLabelPresence()));
            value = ReportCellBooleanValue.builder().booleanValue(hasLabel).build();
        } else {
            value = ReportCellErrorValue.builder().message("??column-type??").build();
        }
        return value;
    }

    private ProjectReport buildReport(ProjectReportConfig reportConfig) {
        ProjectReportDefinition reportDefinition = new ProjectReportDefinition();
        reportDefinition.setId(reportConfig.getId());
        reportDefinition.setName(reportConfig.getName());
        reportDefinition.setColumns(reportConfig.getColumns()
                .stream()
                .map(c -> ReportColumn.builder()
                        .label(c.getName())
                        .textAlignment(ColumnTextAlignment.fromString(c.getTextAlignment()))
                        .build())
                .toList());

        ProjectReport report = new ProjectReport();
        report.setDefinition(reportDefinition);
        return report;
    }


}
