package io.github.gregorpoloczek.projectmaintainer.ui.views.patching;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequest;
import io.github.gregorpoloczek.projectmaintainer.core.domain.discovery.service.PullRequestReviewState;
import io.github.gregorpoloczek.projectmaintainer.patching.service.patch.execution.RemoteBranch;
import org.vaadin.addons.gl0b3.materialicons.MaterialIcons;

public class PatchOperationDetailView extends VerticalLayout {

    protected Component toComponent(String text, RemoteBranch remoteBranch) {
        Component branchName = remoteBranch.getHref()
                .map(href -> {
                    Anchor anchor = new Anchor();
                    anchor.setHref(href);
                    anchor.setText(remoteBranch.getName());
                    anchor.setTarget("_blank");
                    return anchor;
                }).map(Component.class::cast)
                .orElseGet(() -> new Span(remoteBranch.getName()));

        return new HorizontalLayout(
                MaterialIcons.OPEN_IN_NEW.create(),
                new Span(text),
                branchName);
    }

    /**
     * Triggered by the merge button of a pull request. The handler is responsible for re-enabling the button (which is
     * disabled on click) in case merging fails.
     */
    @FunctionalInterface
    public interface MergeHandler {
        void merge(PullRequest pullRequest, Button mergeButton);
    }

    /**
     * Like {@link #toComponent(String, PullRequest)}, with an additional button for merging the pull request, which is
     * disabled if the pull request may not be merged.
     */
    protected Component toComponent(String text, PullRequest pullRequest, boolean mergeable,
                                    MergeHandler mergeHandler) {
        Button mergeButton = new Button("Merge", MaterialIcons.CALL_MERGE.create());
        mergeButton.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_PRIMARY);
        mergeButton.setEnabled(mergeable);
        mergeButton.setTooltipText(mergeable
                ? "Merge the pull request."
                : "The pull request cannot be merged (e.g. missing approvals or permissions, conflicts, or failed"
                + " merge checks).");
        mergeButton.addClickListener(e -> {
            mergeButton.setEnabled(false);
            mergeHandler.merge(pullRequest, mergeButton);
        });

        HorizontalLayout layout = (HorizontalLayout) this.toComponent(text, pullRequest);
        layout.add(mergeButton);
        return layout;
    }

    protected Component toComponent(String text, PullRequest pullRequest) {
        Anchor pullRequestTitle = new Anchor();
        pullRequestTitle.setHref(pullRequest.getBrowserLink());
        pullRequestTitle.setText(pullRequest.getTitle());
        pullRequestTitle.setTarget("_blank");

        HorizontalLayout layout = new HorizontalLayout(
                MaterialIcons.OPEN_IN_NEW.create(),
                new Span(text),
                pullRequestTitle,
                toReviewStateBadge(pullRequest.getReviewState()));
        layout.setAlignItems(Alignment.CENTER);
        return layout;
    }

    private static Component toReviewStateBadge(PullRequestReviewState reviewState) {
        Span badge = switch (reviewState) {
            case PENDING -> new Span("Review pending");
            case APPROVED -> new Span("Approved");
            case CHANGES_REQUESTED -> new Span("Changes requested");
        };
        String theme = switch (reviewState) {
            case PENDING -> "badge contrast";
            case APPROVED -> "badge success";
            case CHANGES_REQUESTED -> "badge error";
        };
        badge.getElement().getThemeList().add(theme);
        return badge;
    }

}
