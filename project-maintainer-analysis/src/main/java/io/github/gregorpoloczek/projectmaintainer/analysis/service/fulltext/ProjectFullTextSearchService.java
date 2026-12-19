package io.github.gregorpoloczek.projectmaintainer.analysis.service.fulltext;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectFileLocation;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectRelatable;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events.ClearProjectCachesEvent;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.events.ProjectDeletedEvent;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.Workspace;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.facets.BelongsToWorkspace;
import io.github.gregorpoloczek.projectmaintainer.scm.service.git.Commit;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.ProjectDetachedEvent;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.ProjectFileLocationImpl;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopy;
import io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy.WorkingCopyService;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.RegexpQuery;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.FSDirectory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectFullTextSearchService {


    private final ProjectService projectService;
    private final WorkingCopyService workingCopyService;

    public void index(ProjectRelatable projectRelatable, Collection<? extends ProjectFileLocation> locations) {
        WorkingCopy workingCopy = this.workingCopyService.require(projectRelatable);
        boolean isUpToDate = this.prepareIndexing(workingCopy, locations);

        if (isUpToDate) {
            return;
        }

        try (IndexWriter writer = createWriter(workingCopy)) {
            for (ProjectFileLocation location : locations) {
                this.indexFile(writer, location);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean prepareIndexing(WorkingCopy workingCopy, Collection<? extends ProjectFileLocation> locations) {
        // TODO wenn locations sich unterscheiden, stimmt auch irgendetwas nicht. Der Index könnte
        //  dann bleiben, aber müsste aktualisiert werden

        // TODO state json datei mit echter klasse abbilden
        ObjectMapper objectMapper = new JsonMapper();
        String currentLatestCommitHash = workingCopy.getLatestCommit()
                .map(Commit::getHash)
                .orElse("NOT_AVAILABLE");

        boolean isUpToDate = false;
        try {
            Path stateJsonFile = calculateLuceneContentProjectPath(workingCopy).resolve("state.json");
            if (stateJsonFile.toFile().exists()) {
                Map<String, Object> parsed = objectMapper.readValue(stateJsonFile.toFile(), Map.class);
                String lastLatestCommitHash = (String) parsed.get("latestCommitHash");
                File indexDirectory = calculateLuceneContentProjectPath(workingCopy).resolve("index").toFile();

                boolean hashMissMatch = !lastLatestCommitHash.equals(currentLatestCommitHash);
                if (hashMissMatch && indexDirectory.exists()) {
                    FileUtils.deleteDirectory(indexDirectory);
                }
                isUpToDate = !hashMissMatch;
            } else {
                stateJsonFile.getParent().toFile().mkdirs();
            }
            objectMapper.writeValue(stateJsonFile.toFile(), Map.of("latestCommitHash", currentLatestCommitHash));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return isUpToDate;
    }


    public List<ProjectFileLocation> search(ProjectRelatable projectRelatable, String fileNameQuery) {
        WorkingCopy workingCopy = this.workingCopyService.require(projectRelatable);

        try (IndexReader reader = this.createReader(workingCopy)) {
            Term term = new Term(DocumentConstants.PATH, fileNameQuery);
            Query query = new RegexpQuery(term);

            // TODO change limit
            IndexSearcher searcher = new IndexSearcher(reader);
            TopDocs results = searcher.search(query, 10);
            return this.toProjectFileLocations(workingCopy, searcher, results);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    public List<ProjectFileLocation> search(ProjectRelatable projectRelatable, String fileNameQueryString,
                                            String contentQueryString) {
        WorkingCopy workingCopy = this.workingCopyService.require(projectRelatable);

        try (IndexReader reader = this.createReader(workingCopy)) {
            // Create a RegexpQuery for the path
            Query fileNameQuery = new RegexpQuery(new Term(DocumentConstants.PATH, fileNameQueryString));

            // Create a QueryParser for the content
            QueryParser parser = new QueryParser(DocumentConstants.CONTENT, new StandardAnalyzer());
            Query contentQuery = parser.parse(contentQueryString);

            // Combine the queries using a BooleanQuery
            BooleanQuery query = new BooleanQuery.Builder()
                    .add(fileNameQuery, BooleanClause.Occur.MUST)
                    .add(contentQuery, BooleanClause.Occur.MUST)
                    .build();
            // TODO change limit
            IndexSearcher searcher = new IndexSearcher(reader);
            TopDocs results = searcher.search(query, 10);
            return this.toProjectFileLocations(workingCopy, searcher, results);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (ParseException e) {
            throw new IllegalStateException(e);
        }
    }

    private IndexWriter createWriter(WorkingCopy workingCopy) throws IOException {
        return new IndexWriter(getIndexDirectory(workingCopy), new IndexWriterConfig(new StandardAnalyzer()));
    }

    private IndexReader createReader(WorkingCopy workingCopy) throws IOException {
        return DirectoryReader.open(getIndexDirectory(workingCopy));
    }

    private Document createDocument(ProjectFileLocation projectFileLocation) throws IOException {
        String path = projectFileLocation.getRelativePath().toString();
        String id = path;
        String content = IOUtils.toString(projectFileLocation.getAbsolutePath().toUri(), StandardCharsets.UTF_8);

        Document doc = new Document();
        doc.add(new StringField(DocumentConstants.ID, id, Field.Store.YES));
        doc.add(new TextField(DocumentConstants.PATH, path, Field.Store.YES));
        doc.add(new TextField(DocumentConstants.CONTENT, content, Field.Store.YES));
        return doc;
    }


    private void indexFile(IndexWriter writer, ProjectFileLocation projectFileLocation) throws IOException {
        Document doc = createDocument(projectFileLocation);
        writer.updateDocument(new Term(DocumentConstants.ID, doc.get(DocumentConstants.ID)), doc);
    }

    private FSDirectory getIndexDirectory(WorkingCopy workingCopy) {
        try {
            Path path = calculateLuceneContentProjectPath(workingCopy).resolve("index");
            return FSDirectory.open(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private @NonNull Path calculateLuceneContentProjectPath(ProjectRelatable projectRelatable) {
        Workspace workspace = projectService.require(projectRelatable).requireFacet(BelongsToWorkspace.class).getWorkspace();
        return workspace.getDirectory()
                .resolve("lucene-cache")
                .resolve(Path.of(projectRelatable.getFQPN().toString().replaceAll("::", "/")));
    }


    private List<ProjectFileLocation> toProjectFileLocations(WorkingCopy workingCopy, IndexSearcher searcher,
                                                             TopDocs results)
            throws IOException {
        ScoreDoc[] hits = results.scoreDocs;

        List<ProjectFileLocation> result = new ArrayList<>();
        for (ScoreDoc hit : hits) {
            Document doc = searcher.doc(hit.doc);
            result.add(toProjectFileLocation(workingCopy, doc));
        }
        return result;
    }


    private ProjectFileLocation toProjectFileLocation(WorkingCopy workingCopy, Document doc) {
        File file = workingCopy.getDirectory().toPath().resolve(Path.of(doc.get("path"))).toFile();
        // TODO nicht hier erzeugen
        return ProjectFileLocationImpl.of(workingCopy, file);
    }

    @SneakyThrows(IOException.class)
    @EventListener
    void on(ProjectDeletedEvent event) {
        deletingLuceneDirectory(event.getId());
    }

    @SneakyThrows(IOException.class)
    @EventListener
    void on(ProjectDetachedEvent event) {
        deletingLuceneDirectory(event.getId());
    }

    @SneakyThrows(IOException.class)
    @EventListener
    void on(ClearProjectCachesEvent event) {
        deletingLuceneDirectory(event.getFQPN());
    }

    private void deletingLuceneDirectory(FQPN fqpn) throws IOException {
        Path path = calculateLuceneContentProjectPath(fqpn);
        log.info("Deleting lucene directory for project {} at {}", fqpn, path);
        if (Files.exists(path)) {
            FileUtils.deleteDirectory(path.toFile());
        }
    }

}
