package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import static br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka.ConfiguracaoKafkaEscrituracao.TOPICO;

class RelayEscrituracao {
    private static final Logger LOG = LoggerFactory.getLogger(RelayEscrituracao.class);
    private static final Duration RESERVA = Duration.ofSeconds(30);
    private final OutboxEscrituracao outbox;
    private final TransporteEscrituracaoKafka transporte;
    private final Clock relogio;
    private final MeterRegistry metricas;
    private final int lote;
    private final Duration retencao;
    private final AtomicLong pendentes = new AtomicLong();
    private final AtomicLong idadeSegundos = new AtomicLong();

    RelayEscrituracao(OutboxEscrituracao outbox, TransporteEscrituracaoKafka transporte, Clock relogio,
            MeterRegistry metricas, int lote, Duration retencao) {
        if (lote < 1 || lote > 100 || retencao.compareTo(Duration.ofDays(1)) < 0) {
            throw new IllegalArgumentException("A Outbox exige lote entre 1 e 100 e retenção mínima de um dia");
        }
        this.outbox = outbox;
        this.transporte = transporte;
        this.relogio = relogio;
        this.metricas = metricas;
        this.lote = lote;
        this.retencao = retencao;
        metricas.gauge("signataria.escrituracao.outbox.pendentes", pendentes);
        metricas.gauge("signataria.escrituracao.outbox.idade_pendente_segundos", idadeSegundos);
    }

    @Scheduled(fixedDelayString = "${signataria.escrituracao.kafka.polling:1s}", scheduler = "agendadorOutbox")
    void publicarPendentes() {
        try {
            var pendencias = outbox.pendencias();
            pendentes.set(pendencias.total());
            idadeSegundos.set(pendencias.maisAntiga() == null ? 0
                    : Math.max(0, Duration.between(pendencias.maisAntiga().toInstant(), agora()).toSeconds()));
            outbox.expurgar(agora().minus(retencao), lote);
            for (int i = 0; i < lote; i++) {
                var proxima = outbox.reservar(agora(), RESERVA);
                if (proxima.isEmpty()) break;
                var reserva = proxima.orElseThrow();
                String id = reserva.id().toString();
                transporte.publicar(TOPICO, id, """
                        {"tipo":"ExecutarEscrituracao","versao":1,"idProcessamento":"%s"}
                        """.formatted(id).strip());
                registrar(outbox.confirmar(reserva, agora()) ? "publicado" : "reserva_obsoleta");
            }
        } catch (RuntimeException falha) {
            registrar("falha");
            LOG.warn("Ciclo da Outbox interrompido. Pendências serão reavaliadas após a reserva");
        }
    }

    private Instant agora() {
        return relogio.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private void registrar(String resultado) {
        metricas.counter("signataria.escrituracao.outbox.publicacao", "resultado", resultado).increment();
    }
}
