package br.com.duplicataescritural.signataria;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class MigracaoSignatariaTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Test
    void apiExigeMigracaoPontualAntesDaSubida() {
        String url = "--spring.datasource.url=" + POSTGRES.getJdbcUrl();
        String usuario = "--spring.datasource.username=" + POSTGRES.getUsername();
        String senha = "--spring.datasource.password=" + POSTGRES.getPassword();
        var flyway = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("escrituradora").load();
        assertThatThrownBy(() -> new SpringApplicationBuilder(SignatariaApplication.class)
                .run("--server.port=0", url, usuario, senha)).hasStackTraceContaining("Validate failed");
        assertThat(flyway.info().applied()).isEmpty();
        SignatariaApplication.main(new String[]{"migrar", url, usuario, senha});
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("11");
        var checksums = java.util.Arrays.stream(flyway.info().applied()).map(m -> m.getChecksum()).toList();
        try (var api = new SpringApplicationBuilder(SignatariaApplication.class)
                .run("--server.port=0", url, usuario, senha)) {
            api.getBean(Flyway.class).validate();
        }
        assertThat(java.util.Arrays.stream(flyway.info().applied()).map(m -> m.getChecksum()).toList())
                .isEqualTo(checksums);
    }
}
