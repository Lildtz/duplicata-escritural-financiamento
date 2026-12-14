package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public class OutboxEscrituracao {
    private final JdbcClient jdbc;

    OutboxEscrituracao(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(UUID id, Instant recebidoEm) {
        jdbc.sql("""
                INSERT INTO escrituradora.outbox_escrituracao (processamento_id, criado_em)
                VALUES (:id, :recebidoEm)
                """).param("id", id).param("recebidoEm", recebidoEm.atOffset(ZoneOffset.UTC)).update();
    }

    Optional<Reserva> reservar(Instant agora, Duration duracao) {
        var token = UUID.randomUUID();
        return jdbc.sql("""
                WITH pendente AS (
                    SELECT processamento_id FROM escrituradora.outbox_escrituracao
                    WHERE publicado_em IS NULL AND (reserva IS NULL OR reserva_expira_em <= :agora)
                    ORDER BY criado_em, processamento_id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE escrituradora.outbox_escrituracao o
                SET reserva = :token, reserva_expira_em = :expira
                FROM pendente p WHERE o.processamento_id = p.processamento_id
                RETURNING o.processamento_id
                """).param("agora", agora.atOffset(ZoneOffset.UTC)).param("token", token)
                .param("expira", agora.plus(duracao).atOffset(ZoneOffset.UTC))
                .query(UUID.class).optional().map(id -> new Reserva(id, token));
    }

    boolean confirmar(Reserva reserva, Instant agora) {
        return jdbc.sql("""
                UPDATE escrituradora.outbox_escrituracao
                SET publicado_em = :agora, reserva = NULL, reserva_expira_em = NULL
                WHERE processamento_id = :id AND reserva = :token
                  AND publicado_em IS NULL AND reserva_expira_em > :agora
                """).param("agora", agora.atOffset(ZoneOffset.UTC))
                .param("id", reserva.id()).param("token", reserva.token()).update() == 1;
    }

    void expurgar(Instant limite, int lote) {
        jdbc.sql("""
                DELETE FROM escrituradora.outbox_escrituracao
                WHERE processamento_id IN (
                    SELECT processamento_id FROM escrituradora.outbox_escrituracao WHERE publicado_em <= :limite
                    ORDER BY publicado_em, processamento_id LIMIT :lote FOR UPDATE SKIP LOCKED
                )
                """).param("limite", limite.atOffset(ZoneOffset.UTC)).param("lote", lote).update();
    }

    Pendencias pendencias() {
        return jdbc.sql("""
                SELECT count(*) AS total, min(criado_em) AS mais_antiga
                FROM escrituradora.outbox_escrituracao WHERE publicado_em IS NULL
                """).query((linha, numero) -> new Pendencias(linha.getLong("total"),
                        linha.getObject("mais_antiga", OffsetDateTime.class))).single();
    }

    record Pendencias(long total, OffsetDateTime maisAntiga) { }
    record Reserva(UUID id, UUID token) { }
}
