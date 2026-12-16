package br.com.duplicataescritural.signataria.observabilidade;

import java.util.function.Supplier;

import br.com.duplicataescritural.signataria.consultarecebiveis.aplicacao.ParametrosConsultaInvalidos;
import br.com.duplicataescritural.signataria.consultarecebiveis.aplicacao.RecursoConsultaNaoEncontrado;
import br.com.duplicataescritural.signataria.consultarecebiveis.aplicacao.ServicoAutorizacaoConsulta.AutorizacaoAvaliada;
import br.com.duplicataescritural.signataria.consultarecebiveis.dominio.ConflitoAutorizacao;
import br.com.duplicataescritural.signataria.consultarecebiveis.dominio.AutorizacaoConsulta;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ConflitoIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.RejeicaoEscrituracao;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

@Component
public class Observabilidade {
    private static final Logger LOG = LoggerFactory.getLogger(Observabilidade.class);
    private final ObservationRegistry observacoes;
    public Observabilidade(ObservationRegistry observacoes) {
        this.observacoes = observacoes;
    }

    // Chamadores HTTP envolvem o proxy transacional: sucesso só após seu retorno/commit.
    public <T> T observar(String operacao, Supplier<T> chamada) {
        var observacao = Observation.createNotStarted("signataria.operacao", observacoes)
                .lowCardinalityKeyValue("operacao", operacao).start();
        String resultado = "sucesso";
        String motivo = "nenhum";
        String estadoAutorizacao = null;
        try (var scope = observacao.openScope()) {
            try {
                T retorno = chamada.get();
                if (retorno instanceof AutorizacaoConsulta autorizacao) {
                    estadoAutorizacao = autorizacao.estado().name();
                } else if (retorno instanceof AutorizacaoAvaliada avaliada) {
                    estadoAutorizacao = avaliada.autorizacao().estado().name();
                }
                return retorno;
            } catch (RuntimeException falha) {
                motivo = motivo(falha);
                resultado = motivo.equals("infraestrutura") || motivo.equals("interno") ? "falha" : "rejeitado";
                observacao.error(new IllegalStateException(motivo));
                throw falha;
            } finally {
                observacao.lowCardinalityKeyValue("resultado", resultado).lowCardinalityKeyValue("motivo", motivo);
                var evento = LOG.atInfo().addKeyValue("operacao", operacao).addKeyValue("resultado", resultado)
                        .addKeyValue("motivo", motivo);
                if (estadoAutorizacao != null) evento.addKeyValue("estadoAutorizacao", estadoAutorizacao);
                evento.log("Operação da Signatária finalizada");
            }
        } finally {
            observacao.stop();
        }
    }

    public void recebimentoConfirmado(ProcessamentoEscrituracao processamento) {
        LOG.atInfo().addKeyValue("processamentoId", processamento.id())
                .log("Recebimento de Escrituração confirmado; repetição pode referir processamento existente");
    }

    private String motivo(RuntimeException falha) {
        if (falha instanceof AccessDeniedException) return "acesso_negado";
        if (falha instanceof RecursoConsultaNaoEncontrado) return "nao_encontrado";
        if (falha instanceof ConflitoAutorizacao || falha instanceof ConflitoIdempotencia) return "conflito";
        if (falha instanceof ParametrosConsultaInvalidos || falha instanceof IllegalArgumentException) return "parametros";
        if (falha instanceof RejeicaoEscrituracao) return "negocio";
        if (falha instanceof DataAccessException || falha instanceof TransactionException) return "infraestrutura";
        return "interno";
    }
}
