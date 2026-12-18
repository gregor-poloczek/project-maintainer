package io.github.gregorpoloczek.projectmaintainer.core.domain.workspace.config;

import io.github.gregorpoloczek.projectmaintainer.core.domain.encryption.service.EncryptionService;
import io.github.gregorpoloczek.projectmaintainer.core.domain.encryption.service.SecretString;
import io.github.gregorpoloczek.projectmaintainer.core.domain.project.service.FQPN;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.dataformat.yaml.YAMLMapper;

@Configuration
public class WorkspaceConfiguration {

    @Bean
    public YAMLMapper workspaceFileObjectMapper(EncryptionService encryptionService) {
        SimpleModule module = new SimpleModule();
        module.addSerializer(FQPN.class, new FQPNSerializer());
        module.addDeserializer(FQPN.class, new FQPNDeserializer());
        module.addSerializer(SecretString.class, encryptionService.new SecretStringSerializer());
        module.addDeserializer(SecretString.class, encryptionService.new SecretStringDeserializer());

        return YAMLMapper.builder()
                .addModule(module)
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
                // keeps the property order of workspace files as written by Jackson 2 (declaration order)
                .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .build();
    }
}
