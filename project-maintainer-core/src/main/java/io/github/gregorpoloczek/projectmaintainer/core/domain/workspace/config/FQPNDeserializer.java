package io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.config;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

import java.util.stream.Stream;

public class FQPNDeserializer extends ValueDeserializer<FQPN> {

    @Override
    public FQPN deserialize(JsonParser p, DeserializationContext context) {
        return new FQPN(Stream.of(p.getValueAsString().split(FQPN.SEPARATOR)).toList());
    }
}
