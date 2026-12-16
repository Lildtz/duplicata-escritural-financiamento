package br.com.duplicataescritural.worker.escrituracao.infraestrutura.kafka;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.OutboxEscrituracao;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

import static br.com.duplicataescritural.worker.escrituracao.infraestrutura.kafka.ConfiguracaoKafkaEscrituracao.TOPICO;

class RelayEscrituracao {
    private static final Logger LOG = LoggerFactory.getLogger(RelayEscrituracao.class);
    private static final Duration RESERVA = Duration.ofSeconds(30);
    private final OutboxEscrituracao outbox;
    private final TransporteEscrituracaoKafka transporte;
    private final MeterRegistry metricas;
    private final int lote;
    private final Duration retencao;
    private final AtomicLong pendentes = new AtomicLong();
    private final AtomicLong idadeSegundos = new AtomicLong();
    private volatile boolean encerrando;

    RelayEscrituracao(OutboxEscrituracao outbox, TransporteEscrituracaoKafka transporte,
            MeterRegistry metricas, int lote, Duration retencao) {
        if (lote < 1 || lote > 100 || retencao.compareTo(Duration.ofDays(1)) < 0) {
            throw new IllegalArgumentException("A Outbox exige lote entre 1 e 100 e retenção mínima de um dia");
        }
        this.outbox = outbox;
        this.transporte = transporte;
        this.metricas = metricas;
        this.lote = lote;
        this.retencao = retencao;
        metricas.gauge("signataria.escrituracao.outbox.pendentes", pendentes);
        metricas.gauge("signataria.escrituracao.outbox.idade_pendente_segundos", idadeSegundos);
    }

    @Scheduled(fixedDelayString = "${signataria.escrituracao.kafka.polling:1s}", scheduler = "agendadorOutbox")
    void publicarPendentes() {
        if (encerrando) return;
        try {
            var pendencias = outbox.pendencias();
            pendentes.set(pendencias.total());
            idadeSegundos.set(pendencias.idadeSegundos());
            outbox.expurgar(retencao, lote);
            for (int i = 0; i < lote && !encerrando; i++) {
                var proxima = outbox.reservar(RESERVA);
                if (proxima.isEmpty()) break;
                var reserva = proxima.orElseThrow();
                String id = reserva.id().toString();
                transporte.publicar(TOPICO, id, """
                        {"tipo":"ExecutarEscrituracao","versao":1,"idProcessamento":"%s"}
                        """.formatted(id).strip());
                registrar(outbox.confirmar(reserva) ? "publicado" : "reserva_obsoleta");
            }
        } catch (RuntimeException falha) {
            registrar("falha");
            LOG.warn("Ciclo da Outbox interrompido. Pendências serão reavaliadas após a reserva");
        }
    }

    @EventListener(ContextClosedEvent.class)
    void pararNovasReservas() {
        encerrando = true;
    }

    private void registrar(String resultado) {
        metricas.counter("signataria.escrituracao.outbox.publicacao", "resultado", resultado).increment();
    }
}
