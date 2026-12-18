package io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.config;

import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class FQPNSerializer extends ValueSerializer<FQPN> {

    @Override
    public void serialize(FQPN value, JsonGenerator gen, SerializationContext context) {
        gen.writeString(value.getValue());
    }
}
