package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.locking;

import lombok.NonNull;

/**
 * A feature accessing the files of a project, e.g. to tell who holds or waits for a {@link ProjectLock}.
 *
 * @param name the name of the feature
 */
public record ProjectFeature(@NonNull String name) {

    public static final ProjectFeature GIT = new ProjectFeature("Git");
    public static final ProjectFeature PATCHING = new ProjectFeature("Patching");
    public static final ProjectFeature ANALYSIS = new ProjectFeature("Analysis");
    public static final ProjectFeature REPORTING = new ProjectFeature("Reporting");
    public static final ProjectFeature CACHES = new ProjectFeature("Caches");

    @Override
    public String toString() {
        return name;
    }
}
