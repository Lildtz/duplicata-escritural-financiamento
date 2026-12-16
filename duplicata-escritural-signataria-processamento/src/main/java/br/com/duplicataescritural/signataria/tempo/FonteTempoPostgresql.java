package br.com.duplicataescritural.signataria.tempo;

import java.time.Instant;
import java.time.OffsetDateTime;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class FonteTempoPostgresql implements FonteTempoOperacional {
    private final JdbcClient jdbc;

    FonteTempoPostgresql(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Instant agora() {
        return jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
    }
}
