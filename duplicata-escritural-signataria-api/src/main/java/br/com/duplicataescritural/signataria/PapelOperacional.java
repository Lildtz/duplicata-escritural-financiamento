package br.com.duplicataescritural.signataria;

import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.ConfigurationPropertyState;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

public enum PapelOperacional {
    COMBINADO, API, WORKER;

    public static final String PROPRIEDADE = "signataria.papel";

    static PapelOperacional ler(Environment ambiente) {
        var valor = ambiente.getProperty(PROPRIEDADE);
        if (valor == null) {
            var nome = ConfigurationPropertyName.of(PROPRIEDADE);
            for (var fonte : ConfigurationPropertySources.get(ambiente)) {
                if (fonte.containsDescendantOf(nome) == ConfigurationPropertyState.PRESENT) {
                    throw new IllegalArgumentException(PROPRIEDADE + " exige um valor escalar");
                }
            }
            return COMBINADO;
        }
        return switch (valor) {
            case "combinado" -> COMBINADO;
            case "api" -> API;
            case "worker" -> WORKER;
            default -> throw new IllegalArgumentException(PROPRIEDADE + " exige combinado, api ou worker");
        };
    }

    public static class ComApi implements Condition {
        @Override
        public boolean matches(ConditionContext contexto, AnnotatedTypeMetadata metadados) {
            return ler(contexto.getEnvironment()) != WORKER;
        }
    }

    public static class ComWorker implements Condition {
        @Override
        public boolean matches(ConditionContext contexto, AnnotatedTypeMetadata metadados) {
            return ler(contexto.getEnvironment()) != API;
        }
    }
}
