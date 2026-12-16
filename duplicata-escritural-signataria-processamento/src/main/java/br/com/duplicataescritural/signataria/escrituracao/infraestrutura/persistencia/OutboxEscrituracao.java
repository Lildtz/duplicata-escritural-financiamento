package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 10)
public class OutboxEscrituracao {
    private final JdbcClient jdbc;
    private final FonteTempoOperacional tempo;
    private final boolean habilitada;

    OutboxEscrituracao(JdbcClient jdbc, FonteTempoOperacional tempo, boolean habilitada) {
        this.jdbc = jdbc;
        this.tempo = tempo;
        this.habilitada = habilitada;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(UUID id, Instant recebidoEm) {
        if (!habilitada) {
            return;
        }
        jdbc.sql("""
                INSERT INTO escrituradora.outbox_escrituracao (processamento_id, criado_em)
                VALUES (:id, :recebidoEm)
                """).param("id", id).param("recebidoEm", recebidoEm.atOffset(ZoneOffset.UTC)).update();
    }

    public Optional<Reserva> reservar(Duration duracao) {
        var agora = agora();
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

    public boolean confirmar(Reserva reserva) {
        var bloqueada = jdbc.sql("""
                SELECT processamento_id FROM escrituradora.outbox_escrituracao
                WHERE processamento_id = :id AND reserva = :token AND publicado_em IS NULL
                FOR UPDATE
                """).param("id", reserva.id()).param("token", reserva.token()).query(UUID.class).optional();
        if (bloqueada.isEmpty()) {
            return false;
        }
        var agora = agora();
        return jdbc.sql("""
                UPDATE escrituradora.outbox_escrituracao
                SET publicado_em = :agora, reserva = NULL, reserva_expira_em = NULL
                WHERE processamento_id = :id AND reserva = :token
                  AND publicado_em IS NULL AND reserva_expira_em > :agora
                """).param("agora", agora.atOffset(ZoneOffset.UTC))
                .param("id", reserva.id()).param("token", reserva.token()).update() == 1;
    }

    public void expurgar(Duration retencao, int lote) {
        var limite = agora().minus(retencao).truncatedTo(ChronoUnit.MICROS);
        jdbc.sql("""
                DELETE FROM escrituradora.outbox_escrituracao
                WHERE processamento_id IN (
                    SELECT processamento_id FROM escrituradora.outbox_escrituracao WHERE publicado_em <= :limite
                    ORDER BY publicado_em, processamento_id LIMIT :lote FOR UPDATE SKIP LOCKED
                )
                """).param("limite", limite.atOffset(ZoneOffset.UTC)).param("lote", lote).update();
    }

    public Pendencias pendencias() {
        var agora = agora();
        return jdbc.sql("""
                SELECT count(*) AS total, min(criado_em) AS mais_antiga
                FROM escrituradora.outbox_escrituracao WHERE publicado_em IS NULL
                """).query((linha, numero) -> {
                    var maisAntiga = linha.getObject("mais_antiga", OffsetDateTime.class);
                    var idade = maisAntiga == null ? 0
                            : Math.max(0, Duration.between(maisAntiga.toInstant(), agora).toSeconds());
                    return new Pendencias(linha.getLong("total"), idade);
                }).single();
    }

    private Instant agora() {
        return tempo.agora().truncatedTo(ChronoUnit.MICROS);
    }

    public record Pendencias(long total, long idadeSegundos) { }
    public record Reserva(UUID id, UUID token) { }
}
