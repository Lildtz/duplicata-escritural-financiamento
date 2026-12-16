package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteImpedimentoOptOut.Evidencia;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.IdentidadeOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ReciboOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.ProcessamentoConsultado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Alteracao;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Reserva;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RepositorioProcessamentoOptIn {

    private final JdbcClient jdbc;

    public RepositorioProcessamentoOptIn(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ReciboOptIn incluir(UUID id, UUID optInPrevisto, DadosOptIn informe, Instant recebidoEm) {
        return jdbc.sql("""
                INSERT INTO escrituradora.processamento_opt_in (
                    id, tipo, opt_in_previsto_id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    codigo_autorizacao, data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia,
                    recebido_em, estado, tentativas, proxima_tentativa_em)
                VALUES (:id, 'INFORME_OPT_IN', :optInPrevisto, :financiadorId, :financiadorCnpj,
                    :sacadorId, :sacadorCnpj, :codigo, :data, :abrangencia, :inicio, :fim, :recebido, 'PENDENTE', 0, :recebido)
                RETURNING id, identificador_externo, recebido_em
                """).param("id", id).param("optInPrevisto", optInPrevisto)
                .param("financiadorId", informe.financiador().id()).param("financiadorCnpj", informe.financiador().documento().valor())
                .param("sacadorId", informe.sacador().id()).param("sacadorCnpj", informe.sacador().cnpj().valor())
                .param("codigo", informe.codigoAutorizacao()).param("data", informe.dataAutorizacao())
                .param("abrangencia", informe.parametros().abrangencia().name())
                .param("inicio", timestamp(informe.parametros().inicioVigencia()))
                .param("fim", timestamp(informe.parametros().fimVigencia()))
                .param("recebido", timestamp(recebidoEm)).query(RepositorioProcessamentoOptIn::lerRecibo).single();
    }

    public Optional<ProcessamentoOptIn> buscarPorId(UUID id) {
        return jdbc.sql("SELECT * FROM escrituradora.processamento_opt_in WHERE id = :id")
                .param("id", id).query(RepositorioProcessamentoOptIn::ler).optional();
    }

    public ReciboOptIn incluir(UUID id, Tipo tipo, Alteracao comando, Instant recebidoEm) {
        return jdbc.sql("""
                INSERT INTO escrituradora.processamento_opt_in (
                    id, tipo, opt_in_alvo_id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    motivo_recusa, recebido_em, estado, tentativas, proxima_tentativa_em)
                VALUES (:id, :tipo, :alvo, :financiadorId, :financiadorCnpj, :sacadorId, :sacadorCnpj,
                    :motivo, :recebido, 'PENDENTE', 0, :recebido)
                RETURNING id, identificador_externo, recebido_em
                """).param("id", id).param("tipo", tipo.name()).param("alvo", comando.optInAlvoId())
                .param("financiadorId", comando.financiador().id()).param("financiadorCnpj", comando.financiador().documento().valor())
                .param("sacadorId", comando.sacador().id()).param("sacadorCnpj", comando.sacador().cnpj().valor())
                .param("motivo", comando.motivoRecusa() == null ? null : comando.motivoRecusa().name())
                .param("recebido", timestamp(recebidoEm)).query(RepositorioProcessamentoOptIn::lerRecibo).single();
    }

    public Optional<ProcessamentoConsultado> buscarDoSolicitante(IdentidadeOptIn titular, String referencia,
            List<Tipo> tiposPermitidos) {
        if (tiposPermitidos.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT p.identificador_externo, p.tipo, p.estado, p.diagnostico, p.recebido_em, p.concluido_em,
                       o.identificador_externo AS opt_in_externo
                FROM escrituradora.processamento_opt_in p
                LEFT JOIN escrituradora.opt_in_rde o
                    ON p.estado = 'CONCLUIDO' AND o.id = COALESCE(p.opt_in_criado_id, p.opt_in_alvo_id)
                WHERE p.identificador_externo = :referencia
                  AND p.tipo IN (:tiposPermitidos)
                  AND ((:financiador AND p.financiador_id = :ator AND p.financiador_cnpj = :documento)
                    OR (NOT :financiador AND p.sacador_id = :ator AND p.sacador_cnpj = :documento))
                """).param("referencia", referencia).param("ator", titular.id()).param("documento", titular.documento().valor())
                .param("tiposPermitidos", tiposPermitidos.stream().map(Tipo::name).toList())
                .param("financiador", titular.papel() == ProcessamentoOptIn.Papel.FINANCIADOR)
                .query((linha, numero) -> {
                    var diagnostico = linha.getString("diagnostico");
                    return new ProcessamentoConsultado(linha.getString("identificador_externo"), Tipo.valueOf(linha.getString("tipo")),
                            Estado.valueOf(linha.getString("estado")), diagnostico == null ? null : Diagnostico.valueOf(diagnostico),
                            instante(linha, "recebido_em"), instante(linha, "concluido_em"), linha.getString("opt_in_externo"));
                }).optional();
    }

    private static ReciboOptIn lerRecibo(ResultSet linha, int numero) throws SQLException {
        return new ReciboOptIn(linha.getObject("id", UUID.class), linha.getString("identificador_externo"),
                instante(linha, "recebido_em"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ProcessamentoOptIn> buscarExecutavel(Instant agora) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_opt_in
                WHERE estado IN ('PENDENTE', 'EM_EXECUCAO')
                    AND COALESCE(proxima_tentativa_em, reserva_expira_em) <= :agora
                ORDER BY COALESCE(proxima_tentativa_em, reserva_expira_em), recebido_em, id
                LIMIT 1 FOR UPDATE SKIP LOCKED
                """).param("agora", timestamp(agora)).query(RepositorioProcessamentoOptIn::ler).optional();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ProcessamentoOptIn> bloquear(UUID id) {
        return jdbc.sql("SELECT * FROM escrituradora.processamento_opt_in WHERE id = :id FOR UPDATE")
                .param("id", id).query(RepositorioProcessamentoOptIn::ler).optional();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Reserva reservar(ProcessamentoOptIn processo, Instant agora, Instant expiraEm) {
        var linhas = jdbc.sql("""
                UPDATE escrituradora.processamento_opt_in
                SET estado = 'EM_EXECUCAO', tentativas = tentativas + 1, reservado_em = :agora, reserva_expira_em = :expira,
                    proxima_tentativa_em = NULL, diagnostico = NULL
                WHERE id = :id AND estado = 'PENDENTE' AND tentativas = :tentativas AND proxima_tentativa_em <= :agora
                """).param("id", processo.id()).param("tentativas", processo.tentativas())
                .param("agora", timestamp(agora)).param("expira", timestamp(expiraEm)).update();
        exigirAtualizacao(linhas);
        return new Reserva(processo.id(), processo.tentativas() + 1);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void concluir(Reserva reserva, Instant agora) {
        concluir(reserva, agora, null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void concluir(Reserva reserva, Instant agora, Instant efetivadoEm, Evidencia evidencia) {
        var linhas = jdbc.sql("""
                UPDATE escrituradora.processamento_opt_in
                SET estado = 'CONCLUIDO', reserva_expira_em = NULL, concluido_em = :agora,
                    opt_in_criado_id = opt_in_previsto_id, efetivado_em = :efeito,
                    impedimento_situacao = :situacao, impedimento_referencia_em = :referencia, impedimento_origem = :origem
                WHERE id = :id AND estado = 'EM_EXECUCAO' AND tentativas = :tentativa
                    AND reservado_em <= :agora AND reserva_expira_em > :agora
                """).param("id", reserva.processamentoId()).param("tentativa", reserva.tentativa())
                .param("agora", timestamp(agora)).param("efeito", efetivadoEm == null ? null : timestamp(efetivadoEm))
                .param("situacao", evidencia == null ? null : evidencia.impedimento().situacao().name())
                .param("referencia", evidencia == null ? null : timestamp(evidencia.impedimento().referenciaEm()))
                .param("origem", evidencia == null ? null : evidencia.origem()).update();
        exigirAtualizacao(linhas);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarDesfecho(ProcessamentoOptIn processo, Estado destino, Diagnostico diagnostico,
            Instant concluidoEm, Instant proximaTentativaEm) {
        var linhas = jdbc.sql("""
                UPDATE escrituradora.processamento_opt_in
                SET estado = :destino, reserva_expira_em = NULL, concluido_em = :conclusao,
                    proxima_tentativa_em = :proxima, diagnostico = :diagnostico
                WHERE id = :id AND estado = :estadoAtual AND tentativas = :tentativas
                """).param("id", processo.id()).param("estadoAtual", processo.estado().name())
                .param("tentativas", processo.tentativas()).param("destino", destino.name())
                .param("conclusao", concluidoEm == null ? null : timestamp(concluidoEm))
                .param("proxima", proximaTentativaEm == null ? null : timestamp(proximaTentativaEm))
                .param("diagnostico", diagnostico.name()).update();
        exigirAtualizacao(linhas);
    }

    private static ProcessamentoOptIn ler(ResultSet linha, int numeroLinha) throws SQLException {
        var financiador = new Financiador(linha.getObject("financiador_id", UUID.class),
                new Cnpj(linha.getString("financiador_cnpj")));
        var sacador = new Sacador(linha.getObject("sacador_id", UUID.class), new Cnpj(linha.getString("sacador_cnpj")));
        var tipo = Tipo.valueOf(linha.getString("tipo"));
        DadosOptIn informe = null;
        Alteracao alteracao = null;
        if (tipo == Tipo.INFORME_OPT_IN) {
            var parametros = new ParametrosOptIn(Abrangencia.valueOf(linha.getString("abrangencia")),
                    instante(linha, "inicio_vigencia"), instante(linha, "fim_vigencia"));
            informe = new DadosOptIn(financiador, sacador, linha.getString("codigo_autorizacao"),
                    linha.getObject("data_autorizacao", LocalDate.class), parametros);
        } else {
            var motivo = linha.getString("motivo_recusa");
            alteracao = new Alteracao(linha.getObject("opt_in_alvo_id", UUID.class), financiador, sacador,
                    motivo == null ? null : MotivoRecusa.valueOf(motivo));
        }
        var situacao = linha.getString("impedimento_situacao");
        var evidencia = situacao == null ? null : new Evidencia(new ImpedimentoOptOut(financiador,
                sacador.cnpj().valor().substring(0, 8), instante(linha, "impedimento_referencia_em"), Situacao.valueOf(situacao)),
                linha.getString("impedimento_origem"));
        var diagnostico = linha.getString("diagnostico");
        return new ProcessamentoOptIn(linha.getObject("id", UUID.class), tipo,
                linha.getObject("opt_in_previsto_id", UUID.class), informe, alteracao, instante(linha, "recebido_em"),
                Estado.valueOf(linha.getString("estado")), linha.getInt("tentativas"), instante(linha, "reservado_em"),
                instante(linha, "reserva_expira_em"), instante(linha, "proxima_tentativa_em"), instante(linha, "concluido_em"),
                linha.getObject("opt_in_criado_id", UUID.class), instante(linha, "efetivado_em"), evidencia,
                diagnostico == null ? null : Diagnostico.valueOf(diagnostico));
    }

    private static Instant instante(ResultSet linha, String coluna) throws SQLException {
        var instante = linha.getObject(coluna, OffsetDateTime.class);
        return instante == null ? null : instante.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instante) {
        if (instante.getNano() % 1_000 != 0) {
            throw new IllegalArgumentException("Instante do processamento de Opt-in deve ser representável em microssegundos");
        }
        return instante.atOffset(ZoneOffset.UTC);
    }

    private static void exigirAtualizacao(int linhas) {
        if (linhas != 1) {
            throw new OptimisticLockingFailureException("O processamento de Opt-in mudou desde a leitura");
        }
    }
}
