package io.github.gregorpoloczek.projectmaintainer.scm.service.workingcopy;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.ProjectFileLocation;
import io.github.gregorpoloczek.projectmaintainer.scm.service.git.Commit;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;

import lombok.Builder;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

@Getter
@Builder
@Slf4j
public class WorkingCopyImpl implements WorkingCopy {

    // TODO [Working-Copy] what is that?
    private final String currentBranch;
    private final FQPN fqpn;
    private final File directory;
    private final URI uri;
    private final Commit latestCommit;

    public Optional<Commit> getLatestCommit() {
        return Optional.ofNullable(latestCommit);
    }

    @Override
    public URI getURI() {
        return uri;
    }

    @Override
    public FQPN getFQPN() {
        return fqpn;
    }


    @Override
    public ProjectFileLocation createLocation(Path path) {
        return ProjectFileLocationImpl.of(this,
                this.getDirectory().toPath().resolve(path).toFile());
    }
}
