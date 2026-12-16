package br.com.duplicataescritural.signataria.tempo;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
class ConfiguracaoSchemaOperacional {
    ConfiguracaoSchemaOperacional(Environment ambiente) {
        if (!ambiente.getProperty("spring.flyway.enabled", Boolean.class, true)
                || !"validate".equals(ambiente.getProperty("spring.jpa.hibernate.ddl-auto"))) {
            throw new IllegalArgumentException("A Signatária exige validação do histórico Flyway e do schema Hibernate");
        }
    }

    @Bean
    FlywayConfigurationCustomizer historicoSemExcecoes() {
        return configuracao -> configuracao.ignoreMigrationPatterns(new String[0]);
    }

    @Bean
    FlywayMigrationStrategy validarSchemaOperacional() {
        return Flyway::validate;
    }
}
