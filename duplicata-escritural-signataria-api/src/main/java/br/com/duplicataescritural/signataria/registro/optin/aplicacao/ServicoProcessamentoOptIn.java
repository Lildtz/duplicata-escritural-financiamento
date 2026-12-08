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
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteImpedimentoOptOut.Evidencia;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Alteracao;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Reserva;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Papel;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import br.com.duplicataescritural.signataria.seguranca.SacadorAutenticado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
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
public class ServicoProcessamentoOptIn {
    private static final Logger LOG = LoggerFactory.getLogger(ServicoProcessamentoOptIn.class);
    private static final Duration JANELA_MANIFESTACAO = Duration.ofHours(24);

    private final RepositorioProcessamentoOptIn processamentos;
    private final RepositorioOptIn optIns;
    private final SacadorRepository sacadores;
    private final FonteAnuenciaOptIn anuencias;
    private final FonteImpedimentoOptOut impedimentos;
    private final PoliticaProcessamentoOptIn politica;
    private final Clock relogio;
    private final TransactionTemplate transacao;

    public ServicoProcessamentoOptIn(RepositorioProcessamentoOptIn processamentos, RepositorioOptIn optIns,
            SacadorRepository sacadores, FonteAnuenciaOptIn anuencias, FonteImpedimentoOptOut impedimentos,
            PoliticaProcessamentoOptIn politica,
            Clock relogio, PlatformTransactionManager transactionManager) {
        this.processamentos = processamentos;
        this.optIns = optIns;
        this.sacadores = sacadores;
        this.anuencias = anuencias;
        this.impedimentos = impedimentos;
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
            registrarAposCommit("RECEBIMENTO", Tipo.INFORME_OPT_IN, id, 0, null);
            return id;
        });
    }

    public UUID confirmar(ParticipanteAutenticado ator, UUID optInId) {
        return receberAlteracao(ator, optInId, Tipo.CONFIRMACAO, null);
    }

    public UUID recusar(ParticipanteAutenticado ator, UUID optInId, MotivoRecusa motivo) {
        if (motivo == null) {
            throw new IllegalArgumentException("Motivo de recusa obrigatório");
        }
        return receberAlteracao(ator, optInId, Tipo.RECUSA, motivo);
    }

    public UUID solicitarOptOutPeloSacador(ParticipanteAutenticado ator, UUID optInId) {
        return receberAlteracao(ator, optInId, Tipo.OPT_OUT_SACADOR, null);
    }

    public UUID solicitarOptOutPeloFinanciador(ParticipanteAutenticado ator, UUID optInId) {
        return receberAlteracao(ator, optInId, Tipo.OPT_OUT_FINANCIADOR, null);
    }

    private UUID receberAlteracao(ParticipanteAutenticado ator, UUID optInId, Tipo tipo, MotivoRecusa motivo) {
        if (optInId == null) {
            throw new IllegalArgumentException("Identidade do Opt-in obrigatória");
        }
        var recebidoEm = agora();
        return transacao.execute(status -> {
            var dados = optIns.buscarPorId(optInId).orElseThrow(ServicoProcessamentoOptIn::optInIndisponivel).optIn().dados();
            if (tipo.papel() == Papel.SACADOR) {
                if (!(ator instanceof SacadorAutenticado autenticado)
                        || !dados.sacador().equals(new Sacador(autenticado.sacador().id(), autenticado.sacador().cnpj()))
                        || !sacadorHabilitado(dados.sacador())) {
                    throw optInIndisponivel();
                }
            } else if (!(ator instanceof FinanciadorAutenticado autenticado)
                    || !dados.financiador().id().equals(autenticado.id())
                    || autenticado.documento().filter(dados.financiador().documento()::equals).isEmpty()) {
                throw optInIndisponivel();
            }
            var id = UUID.randomUUID();
            processamentos.incluir(id, tipo, new Alteracao(optInId, dados.financiador(), dados.sacador(), motivo), recebidoEm);
            registrarAposCommit("RECEBIMENTO", tipo, id, 0, null);
            return id;
        });
    }

    private static IllegalArgumentException optInIndisponivel() {
        return new IllegalArgumentException("Opt-in indisponível para o solicitante");
    }

    private boolean sacadorHabilitado(Sacador sacador) {
        return sacadores.findById(sacador.id())
                .filter(cadastro -> cadastro.habilitado() && cadastro.cnpj().equals(sacador.cnpj())).isPresent();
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
                registrarAposCommit("RECUPERACAO", processo.tipo(), processo.id(), processo.tentativas(), Diagnostico.RESERVA_EXPIRADA);
                registrarFalhaTecnica(processo, agora, Diagnostico.RESERVA_EXPIRADA, true);
                return Optional.empty();
            }
            if (processo.tentativas() >= politica.maximoTentativas()) {
                registrarFalhaTecnica(processo, agora, Diagnostico.TENTATIVAS_ESGOTADAS, false);
                return Optional.empty();
            }
            var reserva = processamentos.reservar(processo, agora, agora.plus(politica.duracaoReserva()));
            registrarAposCommit("RESERVA", processo.tipo(), processo.id(), reserva.tentativa(), null);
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
        LOG.atInfo().addKeyValue("evento", "EXECUCAO").addKeyValue("tipoComando", processo.tipo())
                .addKeyValue("idProcessamento", processo.id()).addKeyValue("tentativa", reserva.tentativa())
                .addKeyValue("executadoEm", executadoEm).log("Processamento de Opt-in");

        if (processo.tipo() == Tipo.INFORME_OPT_IN) {
            executarInforme(processo, reserva, executadoEm);
        } else {
            executarAlteracao(processo, reserva);
        }
        exigirReserva(processo, reserva, agora());
        registrarAposCommit("CONCLUSAO", processo.tipo(), processo.id(), reserva.tentativa(), null);
    }

    private void executarInforme(ProcessamentoOptIn processo, Reserva reserva, Instant executadoEm) {
        var informe = processo.informe();
        var limiteManifestacao = processo.recebidoEm().plus(JANELA_MANIFESTACAO);
        validarPrazos(informe, limiteManifestacao, executadoEm);
        var sacador = informe.sacador();
        if (!sacadorHabilitado(sacador)) {
            throw new RejeicaoComando(Diagnostico.SACADOR_INCOMPATIVEL);
        }
        var evidencia = anuencias.buscar(informe.financiador(), sacador, informe.codigoAutorizacao())
                .orElseThrow(() -> new RejeicaoComando(Diagnostico.ANUENCIA_AUSENTE));
        if (!evidencia.correspondeA(informe)) {
            throw new RejeicaoComando(Diagnostico.ANUENCIA_INCOMPATIVEL);
        }
        OptIn optIn;
        try {
            optIn = OptIn.informar(processo.optInPrevistoId(), informe.financiador(), informe,
                    Optional.of(evidencia), processo.recebidoEm(), limiteManifestacao);
        } catch (IllegalArgumentException rejeicao) {
            throw new RejeicaoComando(Diagnostico.PARAMETROS_INVALIDOS);
        }

        validarInstanteDoEfeito(processo, reserva, limiteManifestacao, agora());
        optIns.incluir(optIn);
        var concluidoEm = agora();
        validarInstanteDoEfeito(processo, reserva, limiteManifestacao, concluidoEm);
        processamentos.concluir(reserva, concluidoEm);
    }

    private void executarAlteracao(ProcessamentoOptIn processo, Reserva reserva) {
        var comando = processo.alteracao();
        var leitura = optIns.buscarPorId(comando.optInAlvoId()).orElseThrow();
        var optIn = leitura.optIn();
        if (!optIn.dados().financiador().equals(comando.financiador()) || !optIn.dados().sacador().equals(comando.sacador())) {
            throw new RejeicaoComando(Diagnostico.PARTES_INCOMPATIVEIS);
        }
        if (processo.tipo().papel() == Papel.SACADOR && !sacadorHabilitado(comando.sacador())) {
            throw new RejeicaoComando(Diagnostico.SACADOR_INCOMPATIVEL);
        }
        var efetivadoEm = agora();
        exigirReserva(processo, reserva, efetivadoEm);
        Evidencia evidencia = null;
        if (processo.tipo() == Tipo.OPT_OUT_SACADOR) {
            // Uma alteração concorrente pode tornar o comando inválido antes de consultar a fonte.
            try {
                optIn.validarCancelamento(efetivadoEm);
            } catch (IllegalStateException rejeicao) {
                throw new RejeicaoComando(Diagnostico.ESTADO_INCOMPATIVEL);
            } catch (IllegalArgumentException rejeicao) {
                throw rejeicaoEfetivacao(optIn, efetivadoEm);
            }
            evidencia = avaliarImpedimento(optIn, efetivadoEm);
        }
        exigirReserva(processo, reserva, agora());
        aplicarAlteracao(processo, optIn, efetivadoEm, evidencia);
        optIns.atualizar(leitura);
        var concluidoEm = agora();
        exigirReserva(processo, reserva, concluidoEm);
        processamentos.concluir(reserva, concluidoEm, efetivadoEm, evidencia);
    }

    private Evidencia avaliarImpedimento(OptIn optIn, Instant efetivadoEm) {
        var financiador = optIn.dados().financiador();
        var raiz = optIn.dados().sacador().cnpj().valor().substring(0, 8);
        var evidencia = impedimentos.avaliar(financiador, raiz, efetivadoEm)
                .orElseThrow(() -> new RejeicaoComando(Diagnostico.IMPEDIMENTO_AUSENTE));
        var impedimento = evidencia.impedimento();
        if (!impedimento.financiador().equals(financiador) || !impedimento.raizCnpjSacador().equals(raiz)
                || !impedimento.referenciaEm().equals(efetivadoEm)) {
            throw new RejeicaoComando(Diagnostico.IMPEDIMENTO_INCOMPATIVEL);
        }
        return switch (impedimento.situacao()) {
            case AUSENCIA_COMPROVADA -> evidencia;
            case IMPEDIMENTO_COMPROVADO -> throw new RejeicaoComando(Diagnostico.IMPEDIMENTO_COMPROVADO);
            case INDETERMINADA -> throw new RejeicaoComando(Diagnostico.IMPEDIMENTO_INDETERMINADO);
        };
    }

    private static void aplicarAlteracao(ProcessamentoOptIn processo, OptIn optIn, Instant efetivadoEm, Evidencia evidencia) {
        var comando = processo.alteracao();
        var manifestadaEm = processo.recebidoEm();
        try {
            switch (processo.tipo()) {
                case CONFIRMACAO -> optIn.aprovar(comando.sacador(), manifestadaEm, efetivadoEm);
                case RECUSA -> optIn.recusar(comando.sacador(), comando.motivoRecusa(), manifestadaEm, efetivadoEm);
                case OPT_OUT_SACADOR -> optIn.cancelarPeloSacador(comando.sacador(), Optional.of(evidencia.impedimento()), efetivadoEm);
                case OPT_OUT_FINANCIADOR -> optIn.cancelarPeloFinanciador(comando.financiador(), efetivadoEm);
                case INFORME_OPT_IN -> throw new IllegalArgumentException("Informe não altera Opt-in existente");
            }
        } catch (IllegalStateException rejeicao) {
            throw new RejeicaoComando(Diagnostico.ESTADO_INCOMPATIVEL);
        } catch (IllegalArgumentException rejeicao) {
            if (processo.tipo() == Tipo.CONFIRMACAO || processo.tipo() == Tipo.RECUSA) {
                if (manifestadaEm.isBefore(optIn.informadoEm()) || !manifestadaEm.isBefore(optIn.limiteManifestacao())) {
                    throw new RejeicaoComando(Diagnostico.JANELA_MANIFESTACAO_ENCERRADA);
                }
            }
            throw rejeicaoEfetivacao(optIn, efetivadoEm);
        }
    }

    private static RejeicaoComando rejeicaoEfetivacao(OptIn optIn, Instant efetivadoEm) {
        var diagnostico = efetivadoEm.isBefore(optIn.dados().parametros().fimVigencia())
                ? Diagnostico.EFETIVACAO_INVALIDA : Diagnostico.VIGENCIA_ENCERRADA;
        return new RejeicaoComando(diagnostico);
    }

    private static void validarInstanteDoEfeito(ProcessamentoOptIn processo, Reserva reserva, Instant limite, Instant instante) {
        exigirReserva(processo, reserva, instante);
        validarPrazos(processo.informe(), limite, instante);
    }

    private static void exigirReserva(ProcessamentoOptIn processo, Reserva reserva, Instant instante) {
        if (!processo.reservaValida(reserva, instante)) {
            throw new TransactionTimedOutException("Reserva de Opt-in expirada durante a execução");
        }
    }

    private static void validarPrazos(DadosOptIn informe, Instant limiteManifestacao, Instant instante) {
        if (!instante.isBefore(informe.parametros().fimVigencia())) {
            throw new RejeicaoComando(Diagnostico.VIGENCIA_ENCERRADA);
        }
        if (!instante.isBefore(limiteManifestacao)) {
            throw new RejeicaoComando(Diagnostico.JANELA_MANIFESTACAO_ENCERRADA);
        }
    }

    private void registrarFalha(Reserva reserva, RuntimeException falha) {
        var processo = processamentos.bloquear(reserva.processamentoId()).orElseThrow();
        var agora = agora();
        if (!processo.reservaValida(reserva, agora)) {
            return;
        }
        if (falha instanceof RejeicaoComando rejeicao) {
            processamentos.registrarDesfecho(processo, Estado.REJEITADO, rejeicao.diagnostico, agora, null);
            registrarAposCommit("REJEICAO", processo.tipo(), processo.id(), processo.tentativas(), rejeicao.diagnostico);
        } else if (falha instanceof OptimisticLockingFailureException) {
            registrarAposCommit("CONFLITO_CONCORRENTE", processo.tipo(), processo.id(), processo.tentativas(),
                    Diagnostico.CONFLITO_CONCORRENTE);
            registrarFalhaTecnica(processo, agora, Diagnostico.CONFLITO_CONCORRENTE, true);
        } else {
            boolean recuperavel = recuperavel(falha);
            LOG.atWarn().addKeyValue("tipoComando", processo.tipo()).addKeyValue("idProcessamento", processo.id())
                    .addKeyValue("tentativa", processo.tentativas())
                    .addKeyValue("tipoFalha", falha.getClass().getSimpleName()).log("Falha técnica no processamento de Opt-in");
            registrarFalhaTecnica(processo, agora, recuperavel ? Diagnostico.FALHA_TRANSITORIA : Diagnostico.ERRO_TECNICO, recuperavel);
        }
    }

    private void registrarFalhaTecnica(ProcessamentoOptIn processo, Instant agora, Diagnostico diagnostico, boolean recuperavel) {
        if (recuperavel && processo.tentativas() < politica.maximoTentativas()) {
            processamentos.registrarDesfecho(processo, Estado.PENDENTE, diagnostico, null,
                    agora.plus(politica.esperaApos(processo.tentativas())));
            registrarAposCommit("RETENTATIVA", processo.tipo(), processo.id(), processo.tentativas(), diagnostico);
        } else {
            processamentos.registrarDesfecho(processo, Estado.FALHA_DEFINITIVA, diagnostico, agora, null);
            registrarAposCommit("FALHA_DEFINITIVA", processo.tipo(), processo.id(), processo.tentativas(), diagnostico);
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

    private static void registrarAposCommit(String evento, Tipo tipo, UUID id, int tentativa, Diagnostico diagnostico) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                var log = evento.equals("FALHA_DEFINITIVA") ? LOG.atWarn() : LOG.atInfo();
                log.addKeyValue("evento", evento).addKeyValue("tipoComando", tipo).addKeyValue("idProcessamento", id).addKeyValue("tentativa", tentativa);
                if (diagnostico != null) {
                    log.addKeyValue("diagnostico", diagnostico);
                }
                log.log("Processamento de Opt-in");
            }
        });
    }

    private static final class RejeicaoComando extends RuntimeException {
        private final Diagnostico diagnostico;

        private RejeicaoComando(Diagnostico diagnostico) {
            this.diagnostico = diagnostico;
        }
    }
}
