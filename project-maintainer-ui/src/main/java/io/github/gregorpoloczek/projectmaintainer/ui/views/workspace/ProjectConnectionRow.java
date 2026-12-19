package io.github.gregorpoloczek.projectmaintainer.ui.views.workspace;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.Composite;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.theme.lumo.LumoUtility;
import io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.service.ProjectConnection;
import io.github.gregorpoloczek.projectmaintainer.ui.views.workspace.connections.common.ProjectConnectionFormComponent;
import lombok.AccessLevel;
import lombok.Getter;
import org.vaadin.addons.gl0b3.materialicons.MaterialIcons;

/**
 * A row of the connections panel: the form of a single project connection, framed, next to a button to delete it.
 */
public class ProjectConnectionRow<T extends ProjectConnection> extends Composite<HorizontalLayout> {

    /**
     * Fired when the user wants the connection of the row to be deleted.
     */
    public static class DeleteEvent extends ComponentEvent<ProjectConnectionRow<?>> {
        public DeleteEvent(ProjectConnectionRow<?> source) {
            super(source, true);
        }
    }

    @Getter
    private final ProjectConnectionFormComponent<T> formComponent;

    @Getter(AccessLevel.PACKAGE)
    private final Button deleteButton;

    public ProjectConnectionRow(ProjectConnectionFormComponent<T> formComponent) {
        this.formComponent = formComponent;

        HorizontalLayout frame = new HorizontalLayout((Component) formComponent);
        frame.getStyle().setBorderRadius("var(--lumo-border-radius-l)");
        frame.addClassNames(LumoUtility.Border.ALL, LumoUtility.BorderColor.CONTRAST_20);

        this.deleteButton = new Button(MaterialIcons.DELETE.create(), _ -> fireEvent(new DeleteEvent(this)));
        this.deleteButton.setTooltipText("Delete connection");

        HorizontalLayout content = getContent();
        content.add(frame, deleteButton);
        content.setFlexGrow(1, frame);
        content.setPadding(false);
        content.setWidthFull();
    }

    public Registration addDeleteListener(ComponentEventListener<DeleteEvent> listener) {
        return addListener(DeleteEvent.class, listener);
    }
}
