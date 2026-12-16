package br.com.duplicataescritural.signataria.escrituracao.infraestrutura;

import br.com.duplicataescritural.signataria.escrituracao.dominio.ConflitoIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.RejeicaoEscrituracao;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class ObservabilidadeEscrituracao {
    // Mantém a categoria já usada pela telemetria da Signatária.
    private static final Logger LOG = LoggerFactory.getLogger("br.com.duplicataescritural.signataria.observabilidade.Observabilidade");
    private final ObservationRegistry observacoes;
    private final MeterRegistry metricas;

    public ObservabilidadeEscrituracao(ObservationRegistry observacoes, MeterRegistry metricas) {
        this.observacoes = observacoes;
        this.metricas = metricas;
    }

    public void observarExecucao(Runnable executar) {
        String operacao = "executar_escrituracao";
        var observacao = Observation.createNotStarted("signataria.operacao", observacoes)
                .lowCardinalityKeyValue("operacao", operacao).start();
        String resultado = "sucesso";
        String motivo = "nenhum";
        try (var scope = observacao.openScope()) {
            try {
                executar.run();
            } catch (RuntimeException falha) {
                motivo = motivo(falha);
                resultado = motivo.equals("infraestrutura") || motivo.equals("interno") ? "falha" : "rejeitado";
                observacao.error(new IllegalStateException(motivo));
                throw falha;
            } finally {
                observacao.lowCardinalityKeyValue("resultado", resultado).lowCardinalityKeyValue("motivo", motivo);
                LOG.atInfo().addKeyValue("operacao", operacao).addKeyValue("resultado", resultado)
                        .addKeyValue("motivo", motivo).log("Operação da Signatária finalizada");
            }
        } finally {
            observacao.stop();
        }
    }

    public void transicaoAposCommit(ProcessamentoEscrituracao processamento) {
        var id = processamento.id();
        var estado = processamento.estado().name();
        var tentativa = processamento.tentativas();
        var motivo = processamento.codigoResultado() == null ? "nenhum" : processamento.codigoResultado().name();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                metricas.counter("signataria.escrituracao.transicoes", "estado", estado, "motivo", motivo).increment();
                LOG.atInfo().addKeyValue("processamentoId", id).addKeyValue("tentativa", tentativa)
                        .addKeyValue("estado", estado).addKeyValue("motivo", motivo)
                        .log("Transição de Escrituração confirmada");
            }
        });
    }

    private static String motivo(RuntimeException falha) {
        if (falha instanceof ConflitoIdempotencia) return "conflito";
        if (falha instanceof IllegalArgumentException) return "parametros";
        if (falha instanceof RejeicaoEscrituracao) return "negocio";
        if (falha instanceof DataAccessException || falha instanceof TransactionException) return "infraestrutura";
        return "interno";
    }
}
