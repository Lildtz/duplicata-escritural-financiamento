package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.AvaliacaoFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.PertencaAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Diagnostico;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Reserva;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura.CatalogoDisponibilidadeSimulado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoAutorizacaoAgenda;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Profile("local")
@EnableConfigurationProperties(PoliticaProcessamentoAgenda.class)
public class ServicoProcessamentoAgenda {
    private static final Logger LOG = LoggerFactory.getLogger(ServicoProcessamentoAgenda.class);
    private final RepositorioAgenda agendas;
    private final ServicoAutorizacaoAgenda autorizacoes;
    private final ConsultaEscrituracaoAgenda escrituracao;
    private final CatalogoDisponibilidadeSimulado catalogo;
    private final PoliticaProcessamentoAgenda politica;
    private final FonteTempoOperacional tempo;
    private final TransactionTemplate transacao;

    public ServicoProcessamentoAgenda(RepositorioAgenda agendas, ServicoAutorizacaoAgenda autorizacoes,
            ConsultaEscrituracaoAgenda escrituracao, CatalogoDisponibilidadeSimulado catalogo,
            PoliticaProcessamentoAgenda politica, FonteTempoOperacional tempo, PlatformTransactionManager gerenciador) {
        this.agendas = agendas;
        this.autorizacoes = autorizacoes;
        this.escrituracao = escrituracao;
        this.catalogo = catalogo;
        this.politica = politica;
        this.tempo = tempo;
        transacao = new TransactionTemplate(gerenciador);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transacao.setTimeout(Math.toIntExact(politica.timeoutExecucao().toSeconds()));
    }

    public void processarProximo() {
        reservarProximo().ifPresent(this::executar);
    }

    Optional<Reserva> reservarProximo() {
        return transacao.execute(status -> {
            var agora = agora();
            var expirada = agendas.buscarReservaExpirada(agora);
            if (expirada.isPresent()) {
                var reserva = expirada.orElseThrow().reserva();
                var proxima = proximaTentativa(reserva, agora);
                var estado = proxima == null ? Estado.FALHA_DEFINITIVA : Estado.PENDENTE;
                var diagnostico = proxima == null ? Diagnostico.TENTATIVAS_ESGOTADAS : Diagnostico.RESERVA_EXPIRADA;
                agendas.recuperar(reserva, estado, diagnostico, agora, proxima);
                registrarAposCommit("RECUPERACAO", reserva, diagnostico);
                return Optional.empty();
            }
            var pendente = agendas.buscarPendente(agora);
            if (pendente.isEmpty()) {
                return Optional.empty();
            }
            var processo = pendente.orElseThrow();
            if (processo.tentativas() >= politica.maximoTentativas()) {
                agendas.esgotar(processo, agora);
                registrarAposCommit("FALHA_DEFINITIVA", processo.reserva(), Diagnostico.TENTATIVAS_ESGOTADAS);
                return Optional.empty();
            }
            var reserva = agendas.reservar(processo, agora, agora.plus(politica.duracaoReserva()));
            registrarAposCommit("RESERVA", reserva, null);
            return Optional.of(reserva);
        });
    }

    void executar(Reserva reserva) {
        try {
            transacao.executeWithoutResult(status -> executarNaTransacao(reserva));
        } catch (RuntimeException falha) {
            // Uma exceção de um participante MANDATORY pode marcar T2 como rollback-only.
            transacao.executeWithoutResult(status -> registrarFalha(reserva, falha));
        }
    }

    private void executarNaTransacao(Reserva reserva) {
        var processo = agendas.bloquear(reserva.id()).orElse(null);
        var inicio = agora();
        if (processo == null || !processo.reservaValida(reserva, inicio)) {
            return;
        }
        agendas.iniciar(reserva, inicio);
        autorizacoes.comOptInOriginal(processo.optInId(), processo.financiador(), processo.sacador(),
                processo.parametros().abrangencia(), autorizacao -> {
                    var referencia = agora();
                    exigirReserva(processo, reserva, referencia);
                    var itens = classificar(processo, referencia);
                    var antesDaInsercao = agora();
                    exigirReserva(processo, reserva, antesDaInsercao);
                    agendas.inserirItens(reserva, itens, antesDaInsercao);
                    var materializada = agora();
                    exigirReserva(processo, reserva, materializada);
                    var decisao = autorizacao.revalidar();
                    var finalizado = agora();
                    exigirReserva(processo, reserva, finalizado);
                    agendas.concluir(reserva, referencia, materializada, decisao, finalizado);
                    exigirReserva(processo, reserva, agora());
                    return null;
                });
        registrarAposCommit("CONCLUSAO", reserva, null);
    }

    private List<ItemAgenda> classificar(ProcessamentoAgenda processo, Instant referencia) {
        var sacador = processo.sacador();
        var membros = new ArrayList<ItemAgenda>();
        for (var duplicata : escrituracao.consultar(sacador.id(), sacador.cnpj(), referencia)) {
            if (!sacador.id().equals(duplicata.sacadorId()) || !sacador.cnpj().equals(duplicata.sacadorCnpj())
                    || duplicata.escrituradaEm().isAfter(referencia)) {
                throw new IllegalStateException("Candidato incompatível com o recorte da Escrituração");
            }
            if (!processo.parametros().abrange(duplicata.vencimento(), duplicata.valorFace())) {
                continue;
            }
            var esperada = new ReferenciaDuplicata(ConsultaEscrituracaoAgenda.ORIGEM_ESCRITURACAO,
                    duplicata.duplicataId(), sacador.id(), sacador.cnpj());
            var evidencia = catalogo.buscar(esperada);
            var pertenca = PertencaAgenda.avaliar(esperada, catalogo.fonte(), duplicata.escrituradaEm(), referencia, evidencia);
            switch (pertenca) {
                case PERTENCE, NAO_PERTENCE -> {
                    var categorica = evidencia.orElseThrow();
                    var avaliacao = AvaliacaoFinanceira.avaliar(duplicata, categorica, referencia, pertenca,
                            catalogo.buscarFinanceira(esperada));
                    if (avaliacao.pertencaIndeterminada()) {
                        throw new RejeicaoAgenda(Diagnostico.PERTENCA_INDETERMINADA);
                    }
                    if (pertenca == PertencaAgenda.PERTENCE) {
                        membros.add(new ItemAgenda(duplicata, categorica, avaliacao.fotografia()));
                    }
                }
                case EVIDENCIA_AUSENTE -> throw new RejeicaoAgenda(Diagnostico.EVIDENCIA_AUSENTE);
                case EVIDENCIA_INVALIDA -> throw new RejeicaoAgenda(Diagnostico.EVIDENCIA_INVALIDA);
                case INDETERMINADA -> throw new RejeicaoAgenda(Diagnostico.PERTENCA_INDETERMINADA);
            }
        }
        return ItemAgenda.validarAlocacoes(membros);
    }

    private void registrarFalha(Reserva reserva, RuntimeException falha) {
        var processo = agendas.bloquear(reserva.id()).orElse(null);
        var agora = agora();
        if (processo == null || !processo.reservaValida(reserva, agora)) {
            return;
        }
        if (falha instanceof AcessoOptIn || falha instanceof RejeicaoAgenda) {
            var diagnostico = falha instanceof RejeicaoAgenda rejeicao
                    ? rejeicao.diagnostico : Diagnostico.AUTORIZACAO_INDISPONIVEL;
            agendas.registrarFalha(reserva, Estado.REJEITADO, diagnostico, agora, null);
            registrarAposCommit("REJEICAO", reserva, diagnostico);
            return;
        }
        var recuperavel = recuperavel(falha);
        var proxima = recuperavel ? proximaTentativa(reserva, agora) : null;
        var estado = proxima == null ? Estado.FALHA_DEFINITIVA : Estado.PENDENTE;
        var diagnostico = !recuperavel ? Diagnostico.ERRO_TECNICO
                : proxima == null ? Diagnostico.TENTATIVAS_ESGOTADAS : Diagnostico.FALHA_TRANSITORIA;
        agendas.registrarFalha(reserva, estado, diagnostico, agora, proxima);
        registrarAposCommit(proxima == null ? "FALHA_DEFINITIVA" : "RETENTATIVA", reserva, diagnostico);
    }

    private Instant proximaTentativa(Reserva reserva, Instant agora) {
        return reserva.tentativa() < politica.maximoTentativas() ? agora.plus(politica.esperaApos(reserva.tentativa())) : null;
    }

    private static void exigirReserva(ProcessamentoAgenda processo, Reserva reserva, Instant agora) {
        if (!processo.reservaValida(reserva, agora)) {
            throw new TransactionTimedOutException("Reserva da Agenda fora da vigência");
        }
    }

    private static boolean recuperavel(RuntimeException falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof TransientDataAccessException || causa instanceof RecoverableDataAccessException
                    || causa instanceof TransactionTimedOutException || causa instanceof SQLTransientException
                    || causa instanceof SQLRecoverableException) {
                return true;
            }
            if (causa instanceof SQLException sql && sql.getSQLState() != null) {
                var estado = sql.getSQLState();
                if (estado.startsWith("08") || estado.equals("40001") || estado.equals("40P01")) {
                    return true;
                }
            }
        }
        return false;
    }

    private Instant agora() {
        return tempo.agora().truncatedTo(ChronoUnit.MICROS);
    }

    private static void registrarAposCommit(String evento, Reserva reserva, Diagnostico diagnostico) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                var log = evento.equals("FALHA_DEFINITIVA") ? LOG.atWarn() : LOG.atInfo();
                log.addKeyValue("evento", evento).addKeyValue("idProcessamento", reserva.id())
                        .addKeyValue("tentativa", reserva.tentativa()).addKeyValue("diagnostico", diagnostico)
                        .log("Processamento de Agenda");
            }
        });
    }

    private static final class RejeicaoAgenda extends RuntimeException {
        private final Diagnostico diagnostico;

        private RejeicaoAgenda(Diagnostico diagnostico) {
            this.diagnostico = diagnostico;
        }
    }
}
