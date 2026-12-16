package br.com.duplicataescritural.signataria;

import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

public class ConfiguracaoPapelOperacional implements EnvironmentPostProcessor, Ordered {
    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment ambiente, SpringApplication aplicacao) {
        if (PapelOperacional.ler(ambiente) != PapelOperacional.WORKER) {
            return;
        }
        if (ambiente.containsProperty("management.server.port")
                || ambiente.containsProperty("management.server.address")) {
            throw new IllegalArgumentException("Worker exige Actuator no servidor local do próprio papel");
        }
        var exposicao = ambiente.acceptsProfiles(Profiles.of("monitoramento")) ? "health,prometheus" : "health";
        // As restrições do Worker também valem quando o perfil local habilita OpenAPI.
        ambiente.getPropertySources().addFirst(new MapPropertySource("restricoesWorker", Map.of(
                "server.address", "127.0.0.1",
                "springdoc.api-docs.enabled", "false",
                "springdoc.swagger-ui.enabled", "false",
                "management.endpoints.web.exposure.include", exposicao,
                "management.endpoint.health.show-details", "never",
                "management.endpoint.health.show-components", "never")));
    }
}
