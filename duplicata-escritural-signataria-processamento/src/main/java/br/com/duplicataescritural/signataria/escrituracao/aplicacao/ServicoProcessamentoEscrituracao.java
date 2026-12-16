package br.com.duplicataescritural.signataria.escrituracao.aplicacao;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.CodigoResultado;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.RejeicaoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ReservaExecucao;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.ProcessamentoEscrituracaoRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.ObservabilidadeEscrituracao;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ServicoProcessamentoEscrituracao {
    private static final Set<String> UNICIDADES_COMERCIAIS = Set.of("uk_duplicata_sacador_numero",
            "uk_duplicata_sacador_fatura_parcela");

    private final ProcessamentoEscrituracaoRepository processamentos;
    private final DuplicataRepository duplicatas;
    private final SacadorRepository sacadores;
    private final FonteTempoOperacional tempo;
    private final ConfiguracaoProcessamento configuracao;
    private final TransactionTemplate transacao;
    private final ObservabilidadeEscrituracao observabilidade;

    public ServicoProcessamentoEscrituracao(ProcessamentoEscrituracaoRepository processamentos, DuplicataRepository duplicatas,
            SacadorRepository sacadores, FonteTempoOperacional tempo, ConfiguracaoProcessamento configuracao,
            PlatformTransactionManager transactionManager, ObservabilidadeEscrituracao observabilidade) {
        this.observabilidade = observabilidade;
        this.processamentos = processamentos;
        this.duplicatas = duplicatas;
        this.sacadores = sacadores;
        this.tempo = tempo;
        this.configuracao = configuracao;
        this.transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transacao.setTimeout(Math.toIntExact(configuracao.timeoutExecucao().toSeconds()));
    }

    public void processarProximo() {
        reservarProximo().ifPresent(this::processarReserva);
    }

    public boolean processarDisparo(UUID id) {
        // Ausência é confirmada sob transação. Estado terminal, reservado ou reagendado
        // continua coberto pela varredura; uma falha na leitura ou na gravação propaga.
        var decisao = transacao.execute(status -> processamentos.bloquear(id).map(processamento -> {
            var agora = agoraOperacional();
            var prazo = switch (processamento.estado()) {
                case PENDENTE -> processamento.proximaExecucaoEm();
                case EM_PROCESSAMENTO -> processamento.reservaExpiraEm();
                default -> null;
            };
            return prazo != null && !prazo.isAfter(agora) ? reservar(processamento, agora) : Optional.<ReservaExecucao>empty();
        }));
        if (decisao.isEmpty()) return false;
        decisao.orElseThrow().ifPresent(this::processarReserva);
        return true;
    }

    private void processarReserva(ReservaExecucao reserva) {
        try {
            observabilidade.observarExecucao(() -> executar(reserva));
        } catch (RuntimeException exception) {
            // T2 só retorna ou lança após commit ou rollback. T3 abre outra transação.
            registrarFalha(reserva, exception);
        }
    }

    public Optional<ReservaExecucao> reservarProximo() {
        return transacao.execute(status -> {
            var agora = agoraOperacional();
            return processamentos.buscarElegivel(agora).flatMap(processamento -> reservar(processamento, agora));
        });
    }

    private Optional<ReservaExecucao> reservar(ProcessamentoEscrituracao processamento, Instant agora) {
        if (processamento.estado() == ProcessamentoEscrituracao.Estado.EM_PROCESSAMENTO) {
            var abandonada = new ReservaExecucao(processamento.id(), processamento.tentativas());
            processamento.falhar(abandonada, agora, true, configuracao.maximoTentativas(),
                    configuracao.esperaApos(abandonada.tentativa()), CodigoResultado.RESERVA_EXPIRADA);
            observabilidade.transicaoAposCommit(processamento);
            return Optional.empty();
        }
        if (processamento.tentativas() >= configuracao.maximoTentativas()) {
            processamento.esgotarTentativas(agora, configuracao.maximoTentativas());
            observabilidade.transicaoAposCommit(processamento);
            return Optional.empty();
        }
        var reserva = processamento.reservar(agora, configuracao.duracaoReserva(), configuracao.maximoTentativas());
        observabilidade.transicaoAposCommit(processamento);
        return Optional.of(reserva);
    }

    public void executar(ReservaExecucao reserva) {
        transacao.executeWithoutResult(status -> {
            var processamento = processamentos.bloquear(reserva.idProcessamento()).orElseThrow();
            if (!processamento.reservaValida(reserva, agoraOperacional())) {
                return;
            }
            var sacador = sacadores.findById(processamento.sacadorId()).orElseThrow();
            if (!sacador.habilitado()) {
                throw new RejeicaoEscrituracao(CodigoResultado.SACADOR_NAO_HABILITADO);
            }
            var duplicata = Duplicata.escriturar(processamento, agoraOperacional());
            duplicatas.saveAndFlush(duplicata);
            var agora = agoraOperacional();
            if (!processamento.reservaValida(reserva, agora)) {
                throw new TransactionTimedOutException("Reserva expirada durante a execução");
            }
            processamento.concluir(reserva, duplicata, agora);
            processamentos.flush();
            observabilidade.transicaoAposCommit(processamento);
        });
    }

    public void registrarFalha(ReservaExecucao reserva, RuntimeException exception) {
        var codigo = classificar(exception);
        transacao.executeWithoutResult(status -> {
            var processamento = processamentos.bloquear(reserva.idProcessamento()).orElseThrow();
            var agora = agoraOperacional();
            if (!processamento.reservaValida(reserva, agora)) {
                return;
            }
            if (codigo.negocio()) {
                processamento.rejeitar(reserva, codigo, agora);
            } else {
                processamento.falhar(reserva, agora, codigo == CodigoResultado.FALHA_TRANSITORIA,
                        configuracao.maximoTentativas(), configuracao.esperaApos(reserva.tentativa()), codigo);
            }
            observabilidade.transicaoAposCommit(processamento);
        });
    }

    private Instant agoraOperacional() {
        return tempo.agora().truncatedTo(ChronoUnit.MICROS);
    }

    private CodigoResultado classificar(RuntimeException exception) {
        boolean transitoria = false;
        for (Throwable causa = exception; causa != null; causa = causa.getCause()) {
            if (causa instanceof RejeicaoEscrituracao rejeicao) {
                return rejeicao.codigo();
            }
            if (causa instanceof ConstraintViolationException violacao
                    && violacao.getConstraintName() != null
                    && UNICIDADES_COMERCIAIS.contains(violacao.getConstraintName())) {
                return CodigoResultado.DUPLICATA_JA_ESCRITURADA;
            }
            transitoria |= causa instanceof TransientDataAccessException
                    || causa instanceof RecoverableDataAccessException
                    || causa instanceof TransactionTimedOutException
                    || causa instanceof SQLTransientException || causa instanceof SQLRecoverableException
                    || (causa instanceof SQLException sql && sql.getSQLState() != null
                        && (sql.getSQLState().startsWith("08") || sql.getSQLState().equals("40001")
                            || sql.getSQLState().equals("40P01")));
        }
        return transitoria ? CodigoResultado.FALHA_TRANSITORIA : CodigoResultado.ERRO_TECNICO;
    }
}
