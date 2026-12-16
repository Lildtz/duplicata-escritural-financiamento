package br.com.duplicataescritural.migracao;

import org.flywaydb.core.Flyway;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ImportAutoConfiguration({DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
public class MigracaoSignataria {
    public static void executar(String... argumentos) {
        try (var contexto = new SpringApplicationBuilder(MigracaoSignataria.class)
                .web(WebApplicationType.NONE).run(argumentos)) {
            contexto.getBean(Flyway.class).validate();
        }
    }
}
