package br.com.duplicataescritural.signataria.teste;

import org.flywaydb.core.Flyway;
import org.testcontainers.postgresql.PostgreSQLContainer;

public class PostgresqlSignataria extends PostgreSQLContainer {
    public PostgresqlSignataria() {
        super("postgres:18-alpine");
    }

    @Override
    public void start() {
        super.start();
        try {
            Flyway.configure().dataSource(getJdbcUrl(), getUsername(), getPassword())
                    .schemas("escrituradora").load().migrate();
        } catch (RuntimeException falha) {
            stop();
            throw falha;
        }
    }
}
