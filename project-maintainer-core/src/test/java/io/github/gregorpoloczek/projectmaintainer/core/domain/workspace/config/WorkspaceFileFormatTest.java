package io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.config;

import io.github.gregorpoloczek.projectmaintainer.core.domain.encryption.service.EncryptionService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.encryption.service.SecretString;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.WorkspaceFileV1;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Ensures that the format of workspace files stays stable, so that existing workspace files can still be read and are
 * not rewritten differently.
 */
class WorkspaceFileFormatTest {

    private static final String YAML = """
            ---
            version: "1"
            workspace:
              id: "ws-id"
              name: "My Workspace"
              project-connections:
              - type: "github"
                id: "conn-1"
                version: "1"
                settings:
                  password: "enc:secret"
                  region: "eu-central-1"
              projects:
              - fqpn: "github::owner::repo"
                connection-id: "conn-1"
                meta-data:
                  name: "repo"
                  owner: "owner"
                  description: null
                  uri: "https://example.com/repo.git"
                  default-branch: "main"
                  website-link: null
                  browser-link: "https://example.com/repo"
            """;

    private record Settings(SecretString password, String region) {
    }

    private YAMLMapper mapper;

    @BeforeEach
    void setUp() {
        EncryptionService encryptionService = mock(EncryptionService.class);
        when(encryptionService.encrypt(anyString())).thenAnswer(i -> "enc:" + i.getArgument(0));
        when(encryptionService.decrypt(anyString())).thenAnswer(i -> i.<String>getArgument(0).substring("enc:".length()));
        mapper = new WorkspaceConfiguration().workspaceFileObjectMapper(encryptionService);
    }

    @Test
    void writesWorkspaceFile() {
        assertThat(mapper.writeValueAsString(workspaceFile())).isEqualTo(YAML);
    }

    @Test
    void readsWorkspaceFile() {
        WorkspaceFileV1 read = mapper.readValue(YAML, WorkspaceFileV1.class);

        assertThat(read).isEqualTo(workspaceFile());
        Settings settings = mapper.treeToValue(read.getWorkspace().getProjectConnections().getFirst().getSettings(),
                Settings.class);
        assertThat(settings.password().getValue()).isEqualTo("secret");
    }

    private WorkspaceFileV1 workspaceFile() {
        ObjectNode settings = mapper.valueToTree(new Settings(new SecretString("secret"), "eu-central-1"));
        return WorkspaceFileV1.builder()
                .version("1")
                .workspace(WorkspaceFileV1.WorkspaceV1.builder()
                        .id("ws-id")
                        .name("My Workspace")
                        .projectConnections(List.of(WorkspaceFileV1.ProjectConnectionV1.builder()
                                .type("github").id("conn-1").version("1").settings(settings).build()))
                        .projects(List.of(WorkspaceFileV1.ProjectV1.builder()
                                .fqpn(new FQPN(List.of("github", "owner", "repo")))
                                .connectionId("conn-1")
                                .metaData(WorkspaceFileV1.ProjectMetaDataV1.builder()
                                        .name("repo")
                                        .owner("owner")
                                        .uri(URI.create("https://example.com/repo.git"))
                                        .defaultBranch("main")
                                        .browserLink("https://example.com/repo")
                                        .build())
                                .build()))
                        .build())
                .build();
    }
}
