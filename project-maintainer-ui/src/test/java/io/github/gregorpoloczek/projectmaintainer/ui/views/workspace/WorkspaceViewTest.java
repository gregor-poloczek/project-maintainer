package io.github.gregorpoloczek.projectmaintainer.ui.views.workspace;

import com.vaadin.browserless.SpringBrowserlessTest;
import com.vaadin.browserless.ViewPackages;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Span;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.Workspace;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.WorkspaceService;
import io.github.gregorpoloczek.projectmaintainer.ui.ProjectMaintainerUIApplication;
import io.github.gregorpoloczek.projectmaintainer.ui.common.IconText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Browserless UI test of the {@link WorkspaceView}: the view runs in memory against the real Spring context, no
 * browser is involved.
 */
@SpringBootTest(classes = ProjectMaintainerUIApplication.class,
        properties = "project-maintainer.encryption-master-key=ui-tests-master-key")
@ViewPackages(packages = "io.github.gregorpoloczek.projectmaintainer.ui")
class WorkspaceViewTest extends SpringBrowserlessTest {

    @TempDir
    static Path workspacesDirectory;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("project-maintainer.workspaces-directory", () -> workspacesDirectory.toString());
    }

    @Autowired
    WorkspaceService workspaceService;

    Workspace workspace;

    @BeforeEach
    void createWorkspace() {
        workspace = workspaceService.createWorkspace("UI Test Workspace");
    }

    @AfterEach
    void deleteWorkspaces() {
        workspaceService.findWorkspaces().forEach(workspaceService::deleteWorkspace);
    }

    @Test
    void showsWorkspaceWithoutConnections() {
        navigate(WorkspaceView.class, Map.of(WorkspaceView.Parameters.WORKSPACE_ID, workspace.getId()));

        assertThat(findInView(H1.class).single().getText()).isEqualTo("Workspace - UI Test Workspace");
        assertThat(findInView(Span.class).withTextContaining("Attached projects:").single().getElement().getTextRecursively())
                .isEqualTo("Attached projects: 0 / 0");
        assertThat(button("Discover projects").isEnabled()).isFalse();
        assertThat(findInView(IconText.class).withTextContaining("Please add at least one project connection").single().isVisible())
                .isTrue();
    }

    @Test
    void addsAndRemovesConnection() {
        navigate(WorkspaceView.class, Map.of(WorkspaceView.Parameters.WORKSPACE_ID, workspace.getId()));
        assertThat(connectionRows()).isEmpty();

        test(button("Add Connection")).click();
        assertThat(connectionRows()).hasSize(1);

        test(connectionRows().getFirst().getDeleteButton()).click();
        assertThat(connectionRows()).isEmpty();
    }

    private Button button(String text) {
        return findInView(Button.class).withText(text).single();
    }

    @SuppressWarnings("rawtypes")
    private List<ProjectConnectionRow> connectionRows() {
        return findInView(ProjectConnectionRow.class).all();
    }
}
