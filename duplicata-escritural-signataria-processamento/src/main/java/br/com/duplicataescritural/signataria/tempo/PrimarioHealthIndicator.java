package br.com.duplicataescritural.signataria.tempo;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component("primario")
class PrimarioHealthIndicator implements HealthIndicator {
    private final JdbcClient jdbc;

    PrimarioHealthIndicator(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Health health() {
        try {
            boolean primario = jdbc.sql("""
                    SELECT NOT pg_is_in_recovery() AND current_setting('transaction_read_only') = 'off'
                    """).query(Boolean.class).single();
            return primario ? Health.up().build() : Health.down().build();
        } catch (DataAccessException falha) {
            return Health.down().build();
        }
    }
}
