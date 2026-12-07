package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Reserva;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
public class ServicoInformeOptIn {
    private static final Logger LOG = LoggerFactory.getLogger(ServicoInformeOptIn.class);
    private static final Duration JANELA_MANIFESTACAO = Duration.ofHours(24);

    private final RepositorioProcessamentoOptIn processamentos;
    private final RepositorioOptIn optIns;
    private final SacadorRepository sacadores;
    private final FonteAnuenciaOptIn anuencias;
    private final PoliticaProcessamentoOptIn politica;
    private final Clock relogio;
    private final TransactionTemplate transacao;

    public ServicoInformeOptIn(RepositorioProcessamentoOptIn processamentos, RepositorioOptIn optIns,
            SacadorRepository sacadores, FonteAnuenciaOptIn anuencias, PoliticaProcessamentoOptIn politica,
            Clock relogio, PlatformTransactionManager transactionManager) {
        this.processamentos = processamentos;
        this.optIns = optIns;
        this.sacadores = sacadores;
        this.anuencias = anuencias;
        this.politica = politica;
        this.relogio = relogio;
        this.transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transacao.setTimeout(Math.toIntExact(politica.timeoutExecucao().toSeconds()));
    }

    public UUID receber(ParticipanteAutenticado ator, Cnpj cnpjSacador, String codigoAutorizacao,
            LocalDate dataAutorizacao, ParametrosOptIn parametros) {
        if (!(ator instanceof FinanciadorAutenticado autenticado) || autenticado.documento().isEmpty()) {
            throw new IllegalArgumentException("Informe de Opt-in exige Financiador autenticado com documento provisionado");
        }
        Objects.requireNonNull(cnpjSacador, "CNPJ do Sacador obrigatório");
        Objects.requireNonNull(parametros, "Parâmetros do Informe de Opt-in obrigatórios");
        var financiador = new Financiador(autenticado.id(), autenticado.documento().orElseThrow());
        var parametrosNormalizados = new ParametrosOptIn(parametros.abrangencia(),
                parametros.inicioVigencia().truncatedTo(ChronoUnit.MICROS), parametros.fimVigencia().truncatedTo(ChronoUnit.MICROS));
        var recebidoEm = agora();
        return transacao.execute(status -> {
            var sacador = sacadores.findByCnpj(cnpjSacador).filter(cadastro -> cadastro.habilitado())
                    .orElseThrow(() -> new IllegalArgumentException("Sacador local habilitado exigido para o Informe de Opt-in"));
            var informe = new DadosOptIn(financiador, new Sacador(sacador.id(), sacador.cnpj()),
                    codigoAutorizacao, dataAutorizacao, parametrosNormalizados);
            var id = UUID.randomUUID();
            processamentos.incluir(id, UUID.randomUUID(), informe, recebidoEm);
            registrarAposCommit("RECEBIMENTO", id, 0, null);
            return id;
        });
    }

    public void processarProximo() {
        reservarProximo().ifPresent(this::executar);
    }

    Optional<Reserva> reservarProximo() {
        return transacao.execute(status -> {
            var agora = agora();
            var elegivel = processamentos.buscarExecutavel(agora);
            if (elegivel.isEmpty()) {
                return Optional.empty();
            }
            var processo = elegivel.orElseThrow();
            if (processo.estado() == Estado.EM_EXECUCAO) {
                registrarAposCommit("RECUPERACAO", processo.id(), processo.tentativas(), Diagnostico.RESERVA_EXPIRADA);
                registrarFalhaTecnica(processo, agora, Diagnostico.RESERVA_EXPIRADA, true);
                return Optional.empty();
            }
            if (processo.tentativas() >= politica.maximoTentativas()) {
                registrarFalhaTecnica(processo, agora, Diagnostico.TENTATIVAS_ESGOTADAS, false);
                return Optional.empty();
            }
            var reserva = processamentos.reservar(processo, agora, agora.plus(politica.duracaoReserva()));
            registrarAposCommit("RESERVA", processo.id(), reserva.tentativa(), null);
            return Optional.of(reserva);
        });
    }

    void executar(Reserva reserva) {
        try {
            transacao.executeWithoutResult(status -> executarNaTransacao(reserva));
        } catch (RuntimeException falha) {
            // A execução já sofreu rollback. O diagnóstico usa uma transação independente.
            transacao.executeWithoutResult(status -> registrarFalha(reserva, falha));
        }
    }

    private void executarNaTransacao(Reserva reserva) {
        var processo = processamentos.bloquear(reserva.processamentoId()).orElseThrow();
        var executadoEm = agora();
        if (!processo.reservaValida(reserva, executadoEm)) {
            return;
        }
        LOG.atInfo().addKeyValue("evento", "EXECUCAO").addKeyValue("idProcessamento", processo.id())
                .addKeyValue("tentativa", reserva.tentativa()).addKeyValue("executadoEm", executadoEm).log("Informe de Opt-in");

        var informe = processo.informe();
        var limiteManifestacao = processo.recebidoEm().plus(JANELA_MANIFESTACAO);
        validarPrazos(informe, limiteManifestacao, executadoEm);
        var sacador = informe.sacador();
        if (sacadores.findById(sacador.id()).filter(cadastro -> cadastro.habilitado() && cadastro.cnpj().equals(sacador.cnpj())).isEmpty()) {
            throw new RejeicaoInforme(Diagnostico.SACADOR_INCOMPATIVEL);
        }
        var evidencia = anuencias.buscar(informe.financiador(), sacador, informe.codigoAutorizacao())
                .orElseThrow(() -> new RejeicaoInforme(Diagnostico.ANUENCIA_AUSENTE));
        if (!evidencia.correspondeA(informe)) {
            throw new RejeicaoInforme(Diagnostico.ANUENCIA_INCOMPATIVEL);
        }
        OptIn optIn;
        try {
            optIn = OptIn.informar(processo.optInPrevistoId(), informe.financiador(), informe,
                    Optional.of(evidencia), processo.recebidoEm(), limiteManifestacao);
        } catch (IllegalArgumentException rejeicao) {
            throw new RejeicaoInforme(Diagnostico.PARAMETROS_INVALIDOS);
        }

        validarInstanteDoEfeito(processo, reserva, limiteManifestacao, agora());
        optIns.incluir(optIn);
        var concluidoEm = agora();
        validarInstanteDoEfeito(processo, reserva, limiteManifestacao, concluidoEm);
        processamentos.concluir(reserva, concluidoEm);
        registrarAposCommit("CONCLUSAO", processo.id(), reserva.tentativa(), null);
    }

    private static void validarInstanteDoEfeito(ProcessamentoOptIn processo, Reserva reserva, Instant limite, Instant instante) {
        if (!processo.reservaValida(reserva, instante)) {
            throw new TransactionTimedOutException("Reserva de Opt-in expirada durante a execução");
        }
        validarPrazos(processo.informe(), limite, instante);
    }

    private static void validarPrazos(DadosOptIn informe, Instant limiteManifestacao, Instant instante) {
        if (!instante.isBefore(informe.parametros().fimVigencia())) {
            throw new RejeicaoInforme(Diagnostico.VIGENCIA_ENCERRADA);
        }
        if (!instante.isBefore(limiteManifestacao)) {
            throw new RejeicaoInforme(Diagnostico.JANELA_MANIFESTACAO_ENCERRADA);
        }
    }

    private void registrarFalha(Reserva reserva, RuntimeException falha) {
        var processo = processamentos.bloquear(reserva.processamentoId()).orElseThrow();
        var agora = agora();
        if (!processo.reservaValida(reserva, agora)) {
            return;
        }
        if (falha instanceof RejeicaoInforme rejeicao) {
            processamentos.registrarDesfecho(processo, Estado.REJEITADO, rejeicao.diagnostico, agora, null);
            registrarAposCommit("REJEICAO", processo.id(), processo.tentativas(), rejeicao.diagnostico);
        } else {
            boolean recuperavel = recuperavel(falha);
            LOG.atWarn().addKeyValue("idProcessamento", processo.id()).addKeyValue("tentativa", processo.tentativas())
                    .addKeyValue("tipoFalha", falha.getClass().getSimpleName()).log("Falha técnica na execução do Informe de Opt-in");
            registrarFalhaTecnica(processo, agora, recuperavel ? Diagnostico.FALHA_TRANSITORIA : Diagnostico.ERRO_TECNICO, recuperavel);
        }
    }

    private void registrarFalhaTecnica(ProcessamentoOptIn processo, Instant agora, Diagnostico diagnostico, boolean recuperavel) {
        if (recuperavel && processo.tentativas() < politica.maximoTentativas()) {
            processamentos.registrarDesfecho(processo, Estado.PENDENTE, diagnostico, null,
                    agora.plus(politica.esperaApos(processo.tentativas())));
            registrarAposCommit("RETENTATIVA", processo.id(), processo.tentativas(), diagnostico);
        } else {
            processamentos.registrarDesfecho(processo, Estado.FALHA_DEFINITIVA, diagnostico, agora, null);
            registrarAposCommit("FALHA_DEFINITIVA", processo.id(), processo.tentativas(), diagnostico);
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
        return relogio.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static void registrarAposCommit(String evento, UUID id, int tentativa, Diagnostico diagnostico) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                var log = evento.equals("FALHA_DEFINITIVA") ? LOG.atWarn() : LOG.atInfo();
                log.addKeyValue("evento", evento).addKeyValue("idProcessamento", id).addKeyValue("tentativa", tentativa);
                if (diagnostico != null) {
                    log.addKeyValue("diagnostico", diagnostico);
                }
                log.log("Informe de Opt-in");
            }
        });
    }

    private static final class RejeicaoInforme extends RuntimeException {
        private final Diagnostico diagnostico;

        private RejeicaoInforme(Diagnostico diagnostico) {
            this.diagnostico = diagnostico;
        }
    }
}
