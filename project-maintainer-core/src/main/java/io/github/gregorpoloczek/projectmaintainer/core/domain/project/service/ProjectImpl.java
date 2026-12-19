package io.github.gregorpoloczek.projectmaintainer.core.domain.project.service;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

@Getter
@Slf4j
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class ProjectImpl implements Project {

    private final String workspaceId;
    private final String connectionId;
    private final ProjectMetaData metaData;
    private Map<Class<?>, Object> facets = new LinkedHashMap<>();

    public ProjectImpl(String workspaceId, String connectionId, ProjectMetaData metaData) {
        this.workspaceId = workspaceId;
        this.connectionId = connectionId;
        this.metaData = metaData;
    }

    public <C, F extends C> void addFacet(Class<C> facetClass, F facet) {
        this.facets.put(facetClass, facet);
    }

    @Override
    public <C> Optional<C> getFacet(Class<C> facetClass) {
        return Optional.ofNullable(this.facets.get(facetClass)).map(facetClass::cast);
    }

    public URI getURI() {
        return this.metaData.getURI();
    }

    @EqualsAndHashCode.Include
    @Override
    public FQPN getFQPN() {
        return this.metaData.getFQPN();
    }
}
