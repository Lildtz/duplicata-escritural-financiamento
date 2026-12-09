package br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda.FatosDuplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.ChaveUnidade;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.DuplicataMaterializada;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.Unidade;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ItemAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.AvaliacaoFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Diagnostico;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Referencias;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Reserva;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RepositorioAgenda {
    private static final String CERCA = """
            id = :id AND estado = 'EM_EXECUCAO' AND tentativas = :tentativa AND reserva_token = :token
            """;
    private static final String VIGENTE = CERCA + " AND reservado_em <= :agora AND reserva_expira_em > :agora";
    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate lote;
    private final JsonMapper json;
    private final ObjectReader leitorFinanceiro;

    public RepositorioAgenda(JdbcClient jdbc, NamedParameterJdbcTemplate lote, JsonMapper json) {
        this.jdbc = jdbc;
        this.lote = lote;
        this.json = json;
        leitorFinanceiro = json.readerFor(FotografiaFinanceira.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                        DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    }

    public ProcessamentoAgenda incluir(UUID id, UUID optInId, Financiador financiador, Sacador sacador,
            ParametrosAgenda parametros, Instant recebidoEm) {
        return jdbc.sql("""
                INSERT INTO escrituradora.processamento_agenda (id, opt_in_id, financiador_id, financiador_cnpj,
                    sacador_id, sacador_cnpj, nome, abrangencia, termos_aceitos, vencimento_de, vencimento_ate,
                    valor_face_de, valor_face_ate, recebido_em, proxima_tentativa_em)
                VALUES (:id, :optIn, :financiador, :financiadorCnpj, :sacador, :sacadorCnpj, :nome, :abrangencia,
                    :termos, :vencimentoDe, :vencimentoAte, :valorDe, :valorAte, :recebido, :recebido)
                RETURNING *
                """).param("id", id).param("optIn", optInId)
                .param("financiador", financiador.id()).param("financiadorCnpj", financiador.documento().valor())
                .param("sacador", sacador.id()).param("sacadorCnpj", sacador.cnpj().valor())
                .param("nome", parametros.nome()).param("abrangencia", parametros.abrangencia().name())
                .param("termos", parametros.termosAceitos())
                .param("vencimentoDe", parametros.vencimentoDe()).param("vencimentoAte", parametros.vencimentoAte())
                .param("valorDe", parametros.valorFaceDe()).param("valorAte", parametros.valorFaceAte())
                .param("recebido", recebidoEm.atOffset(ZoneOffset.UTC))
                .query(RepositorioAgenda::ler).single();
    }

    public Optional<ProcessamentoAgenda> buscarDoFinanciador(Financiador financiador, String referencia) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE referencia_processamento = :referencia AND financiador_id = :id AND financiador_cnpj = :cnpj
                """).param("referencia", referencia)
                .param("id", financiador.id()).param("cnpj", financiador.documento().valor())
                .query(RepositorioAgenda::ler).optional();
    }

    public List<ProcessamentoAgenda> listarDoFinanciador(Financiador financiador) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE financiador_id = :id AND financiador_cnpj = :cnpj
                    AND estado IN ('PENDENTE', 'EM_EXECUCAO', 'CONCLUIDO')
                ORDER BY recebido_em DESC, id DESC
                """).param("id", financiador.id()).param("cnpj", financiador.documento().valor())
                .query(RepositorioAgenda::ler).list();
    }

    public Optional<ProcessamentoAgenda> buscarAgendaConcluida(Financiador financiador, String referencia) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE referencia_agenda = :referencia AND financiador_id = :id AND financiador_cnpj = :cnpj
                    AND estado = 'CONCLUIDO'
                """).param("referencia", referencia)
                .param("id", financiador.id()).param("cnpj", financiador.documento().valor())
                .query(RepositorioAgenda::ler).optional();
    }

    public FotografiaCarteira consultarCarteira(UUID processamentoId) {
        return jdbc.sql("""
                SELECT count(*) AS quantidade,
                    COALESCE(array_agg(DISTINCT sacado_cnpj ORDER BY sacado_cnpj), ARRAY[]::varchar[]) AS sacados
                FROM escrituradora.item_agenda WHERE processamento_id = :id
                """).param("id", processamentoId).query((linha, numero) -> {
                    var sacadosSql = linha.getArray("sacados");
                    try {
                        var sacados = Arrays.stream((String[]) sacadosSql.getArray()).map(Cnpj::new).toList();
                        return new FotografiaCarteira(linha.getLong("quantidade"), sacados);
                    } finally {
                        sacadosSql.free();
                    }
                }).single();
    }

    public record FotografiaCarteira(long quantidade, List<Cnpj> sacados) { }

    public CarteiraFinanceira.Recorte consultarRecorteFinanceiro(ProcessamentoAgenda agenda) {
        return jdbc.sql("""
                SELECT a.versao_financeira, i.duplicata_id, i.iud, i.sacado_cnpj, i.faturamento, i.vencimento,
                    i.valor_face, i.escriturada_em, i.evidencia_origem, i.evidencia_versao,
                    i.evidencia_origem_escrituracao, i.evidencia_referencia_em, i.evidencia_valida_ate,
                    i.evidencia_pagamento, i.evidencia_comprometimento, i.evidencia_bloqueio_sacador,
                    i.evidencia_bloqueio_judicial, i.evidencia_financeira
                FROM escrituradora.processamento_agenda a
                LEFT JOIN escrituradora.item_agenda i ON i.processamento_id = a.id
                WHERE a.id = :id AND a.estado = 'CONCLUIDO'
                ORDER BY i.sacado_cnpj, i.vencimento, i.iud
                """).param("id", agenda.id()).query(linhas -> {
                    if (!linhas.next()) {
                        throw new DataIntegrityViolationException("Fotografia concluída não encontrada para leitura financeira");
                    }
                    var versao = linhas.getObject("versao_financeira", Integer.class);
                    boolean legada = versao == null;
                    if (!legada && versao != FotografiaFinanceira.VERSAO) {
                        throw new DataIntegrityViolationException("Versão financeira da Agenda incompatível");
                    }
                    var itens = new ArrayList<CarteiraFinanceira.Item>();
                    do {
                        var duplicataId = linhas.getObject("duplicata_id", UUID.class);
                        if (duplicataId != null) {
                            itens.add(lerItemFinanceiro(agenda, linhas, duplicataId, legada));
                        }
                    } while (linhas.next());
                    if (!legada) {
                        validarAlocacoesPersistidas(itens);
                    }
                    return new CarteiraFinanceira.Recorte(legada, itens);
                });
    }

    private static void validarAlocacoesPersistidas(List<CarteiraFinanceira.Item> itens) {
        var documentos = itens.stream().map(CarteiraFinanceira.Item::evidencia).toList();
        ItemAgenda.conflitosDeAlocacao(documentos).forEach((indice, afetaComprometimento) -> {
            var documento = documentos.get(indice);
            if (documento.conjuntoEfeitos().estado() != MedidaFinanceira.Estado.CONTRADITÓRIO
                    || afetaComprometimento && documento.comprometimento().estado() != MedidaFinanceira.Estado.CONTRADITÓRIO) {
                throw new DataIntegrityViolationException("Consolidação persistida incompatível com as alocações compartilhadas");
            }
        });
    }

    private CarteiraFinanceira.Item lerItemFinanceiro(ProcessamentoAgenda agenda, ResultSet linha, UUID duplicataId,
            boolean legada) throws SQLException {
        var documento = linha.getString("evidencia_financeira");
        if (legada != (documento == null)) {
            throw new DataIntegrityViolationException("Documento financeiro divergente da versão da fotografia");
        }
        var iud = linha.getString("iud");
        var unidade = chaveUnidade(agenda.sacador().cnpj(), linha);
        if (legada) {
            return new CarteiraFinanceira.Item(iud, unidade, null);
        }
        FotografiaFinanceira financeira;
        try {
            financeira = leitorFinanceiro.readValue(documento);
        } catch (JacksonException falha) {
            throw new DataIntegrityViolationException("Documento financeiro persistido inválido", falha);
        }
        var fatos = new FatosDuplicata(duplicataId, iud, agenda.sacador().id(), unidade.sacador(), unidade.sacado(),
                linha.getObject("faturamento", LocalDate.class), unidade.vencimento(), linha.getBigDecimal("valor_face"),
                instante(linha, "escriturada_em"));
        if (financeira == null || !AvaliacaoFinanceira.capturaCompativel(financeira, fatos, lerCategoria(linha, fatos),
                agenda.referenciaRecebiveisEm())) {
            throw new DataIntegrityViolationException("Documento financeiro persistido incompatível com a fotografia");
        }
        return new CarteiraFinanceira.Item(iud, unidade, financeira);
    }

    private static EvidenciaDisponibilidade lerCategoria(ResultSet linha, FatosDuplicata fatos) throws SQLException {
        var fonte = new Fonte(linha.getString("evidencia_origem"), linha.getString("evidencia_versao"),
                linha.getString("evidencia_origem_escrituracao"));
        var identidade = new ReferenciaDuplicata(fonte.origemEscrituracao(), fatos.duplicataId(),
                fatos.sacadorId(), fatos.sacadorCnpj());
        return new EvidenciaDisponibilidade(identidade, fonte, instante(linha, "evidencia_referencia_em"),
                instante(linha, "evidencia_valida_ate"), SituacaoDuplicata.ATIVA,
                SituacaoPagamento.valueOf(linha.getString("evidencia_pagamento")),
                Comprometimento.valueOf(linha.getString("evidencia_comprometimento")),
                Bloqueio.valueOf(linha.getString("evidencia_bloqueio_sacador")),
                Bloqueio.valueOf(linha.getString("evidencia_bloqueio_judicial")));
    }

    public List<Unidade> agruparUnidadesNominais(UUID processamentoId, Cnpj sacador) {
        return jdbc.sql("""
                SELECT sacado_cnpj, vencimento, count(*) AS quantidade, sum(valor_face) AS valor_nominal_total
                FROM escrituradora.item_agenda
                WHERE processamento_id = :id
                GROUP BY sacado_cnpj, vencimento
                ORDER BY sacado_cnpj, vencimento
                """).param("id", processamentoId)
                .query((linha, numero) -> new Unidade(chaveUnidade(sacador, linha),
                        linha.getLong("quantidade"), linha.getBigDecimal("valor_nominal_total").setScale(2)))
                .list();
    }

    public Optional<DuplicataMaterializada> buscarDuplicataMaterializada(UUID processamentoId, Cnpj sacador, String iud) {
        return jdbc.sql("""
                SELECT iud, sacado_cnpj, vencimento, valor_face FROM escrituradora.item_agenda
                WHERE processamento_id = :id AND iud = :iud
                """).param("id", processamentoId).param("iud", iud)
                .query((linha, numero) -> new DuplicataMaterializada(linha.getString("iud"), chaveUnidade(sacador, linha),
                        linha.getBigDecimal("valor_face").setScale(2)))
                .optional();
    }

    private static ChaveUnidade chaveUnidade(Cnpj sacador, ResultSet linha) throws SQLException {
        return new ChaveUnidade(sacador, new Cnpj(linha.getString("sacado_cnpj")),
                linha.getObject("vencimento", LocalDate.class));
    }

    public Optional<ProcessamentoAgenda> buscarReservaExpirada(Instant agora) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE estado = 'EM_EXECUCAO' AND reserva_expira_em <= :agora
                ORDER BY reserva_expira_em, id
                LIMIT 1 FOR UPDATE SKIP LOCKED
                """).param("agora", timestamp(agora)).query(RepositorioAgenda::ler).optional();
    }

    public Optional<ProcessamentoAgenda> buscarPendente(Instant agora) {
        return jdbc.sql("""
                SELECT * FROM escrituradora.processamento_agenda
                WHERE estado = 'PENDENTE' AND proxima_tentativa_em <= :agora
                ORDER BY proxima_tentativa_em, id
                LIMIT 1 FOR UPDATE SKIP LOCKED
                """).param("agora", timestamp(agora)).query(RepositorioAgenda::ler).optional();
    }

    public Optional<ProcessamentoAgenda> bloquear(UUID id) {
        return jdbc.sql("SELECT * FROM escrituradora.processamento_agenda WHERE id = :id FOR UPDATE")
                .param("id", id).query(RepositorioAgenda::ler).optional();
    }

    public Reserva reservar(ProcessamentoAgenda processo, Instant agora, Instant expiraEm) {
        var token = UUID.randomUUID();
        var linhas = jdbc.sql("""
                UPDATE escrituradora.processamento_agenda
                SET estado = 'EM_EXECUCAO', tentativas = tentativas + 1, proxima_tentativa_em = NULL,
                    reserva_token = :token, reservado_em = :agora, reserva_expira_em = :expira, diagnostico = NULL
                WHERE id = :id AND estado = 'PENDENTE' AND tentativas = :anterior AND proxima_tentativa_em <= :agora
                """).param("id", processo.id()).param("anterior", processo.tentativas()).param("token", token)
                .param("agora", timestamp(agora)).param("expira", timestamp(expiraEm)).update();
        exigirLinha(linhas);
        return new Reserva(processo.id(), token, processo.tentativas() + 1);
    }

    public void iniciar(Reserva reserva, Instant agora) {
        exigirLinha(jdbc.sql("""
                UPDATE escrituradora.processamento_agenda SET tentativa_iniciada_em = :agora
                WHERE tentativa_iniciada_em IS NULL AND
                """ + VIGENTE).paramSource(parametros(reserva, agora)).update());
    }

    public void inserirItens(Reserva reserva, List<ItemAgenda> itens, Instant agora) {
        if (itens.isEmpty()) {
            return;
        }
        var parametros = itens.stream().map(item -> parametrosItem(reserva, item, agora)).toArray(SqlParameterSource[]::new);
        var contagens = lote.batchUpdate("""
                INSERT INTO escrituradora.item_agenda (processamento_id, duplicata_id, iud, sacado_cnpj,
                    faturamento, vencimento, valor_face, escriturada_em, evidencia_origem, evidencia_versao,
                    evidencia_origem_escrituracao, evidencia_referencia_em, evidencia_valida_ate, evidencia_pagamento,
                    evidencia_comprometimento, evidencia_bloqueio_sacador, evidencia_bloqueio_judicial, evidencia_financeira)
                SELECT id, :duplicata, :iud, :sacado, :faturamento, :vencimento, :valorFace, :escriturada,
                    :origem, :versao, :origemEscrituracao, :referencia, :validaAte, :pagamento, :comprometimento,
                    :bloqueioSacador, :bloqueioJudicial, CAST(:financeira AS jsonb)
                FROM escrituradora.processamento_agenda WHERE sacador_id = :sacadorId AND sacador_cnpj = :sacadorCnpj
                    AND tentativa_iniciada_em IS NOT NULL AND
                """ + VIGENTE, parametros);
        if (contagens.length != itens.size()) {
            throw new OptimisticLockingFailureException("Lote incompleto da Agenda");
        }
        for (var linhas : contagens) {
            exigirLinha(linhas);
        }
    }

    public void concluir(Reserva reserva, Instant referencia, Instant materializada, Instant decisao, Instant agora) {
        exigirLinha(jdbc.sql("""
                UPDATE escrituradora.processamento_agenda
                SET estado = 'CONCLUIDO', reserva_token = NULL, reservado_em = NULL, reserva_expira_em = NULL,
                    referencia_recebiveis_em = :referencia, materializada_em = :materializada,
                    autorizacao_decidida_em = :decisao, finalizado_em = :agora, diagnostico = NULL,
                    versao_financeira = :versaoFinanceira
                WHERE tentativa_iniciada_em IS NOT NULL AND NOT EXISTS (
                    SELECT 1 FROM escrituradora.item_agenda item
                    WHERE item.processamento_id = processamento_agenda.id AND item.evidencia_financeira IS NULL
                ) AND
                """ + VIGENTE).paramSource(parametros(reserva, agora).addValue("referencia", timestamp(referencia))
                        .addValue("materializada", timestamp(materializada)).addValue("decisao", timestamp(decisao))
                        .addValue("versaoFinanceira", FotografiaFinanceira.VERSAO)).update());
    }

    public void registrarFalha(Reserva reserva, Estado estado, Diagnostico diagnostico, Instant agora, Instant proxima) {
        encerrar(reserva, estado, diagnostico, agora, proxima, VIGENTE);
    }

    public void recuperar(Reserva reserva, Estado estado, Diagnostico diagnostico, Instant agora, Instant proxima) {
        encerrar(reserva, estado, diagnostico, agora, proxima, CERCA + " AND reserva_expira_em <= :agora");
    }

    public void esgotar(ProcessamentoAgenda processo, Instant agora) {
        exigirLinha(jdbc.sql("""
                UPDATE escrituradora.processamento_agenda SET estado = 'FALHA_DEFINITIVA', finalizado_em = :agora,
                    proxima_tentativa_em = NULL, diagnostico = 'TENTATIVAS_ESGOTADAS'
                WHERE id = :id AND estado = 'PENDENTE' AND tentativas = :tentativas
                """).param("id", processo.id()).param("tentativas", processo.tentativas()).param("agora", timestamp(agora)).update());
    }

    private void encerrar(Reserva reserva, Estado estado, Diagnostico diagnostico, Instant agora, Instant proxima, String cerca) {
        var pendente = estado == Estado.PENDENTE;
        exigirLinha(jdbc.sql("""
                UPDATE escrituradora.processamento_agenda
                SET estado = :estado, reserva_token = NULL, reservado_em = NULL, reserva_expira_em = NULL,
                    tentativa_iniciada_em = CASE WHEN :pendente THEN NULL ELSE tentativa_iniciada_em END,
                    proxima_tentativa_em = :proxima, finalizado_em = :finalizado, diagnostico = :diagnostico
                WHERE
                """ + cerca).paramSource(parametros(reserva, agora).addValue("estado", estado.name())
                        .addValue("pendente", pendente).addValue("diagnostico", diagnostico.name())
                        .addValue("proxima", proxima == null ? null : timestamp(proxima))
                        .addValue("finalizado", pendente ? null : timestamp(agora))).update());
    }

    private MapSqlParameterSource parametrosItem(Reserva reserva, ItemAgenda item, Instant agora) {
        var duplicata = item.duplicata();
        var evidencia = item.evidencia();
        return parametros(reserva, agora).addValue("duplicata", duplicata.duplicataId()).addValue("iud", duplicata.iud())
                .addValue("sacadorId", duplicata.sacadorId()).addValue("sacadorCnpj", duplicata.sacadorCnpj().valor())
                .addValue("sacado", duplicata.sacadoCnpj().valor()).addValue("faturamento", duplicata.faturamento())
                .addValue("vencimento", duplicata.vencimento()).addValue("valorFace", duplicata.valorFace())
                .addValue("escriturada", timestamp(duplicata.escrituradaEm())).addValue("origem", evidencia.fonte().origem())
                .addValue("versao", evidencia.fonte().versao()).addValue("origemEscrituracao", evidencia.fonte().origemEscrituracao())
                .addValue("referencia", timestamp(evidencia.referenciaEm())).addValue("validaAte", timestamp(evidencia.validaAte()))
                .addValue("pagamento", evidencia.pagamento().name()).addValue("comprometimento", evidencia.comprometimento().name())
                .addValue("bloqueioSacador", evidencia.bloqueioSacador().name()).addValue("bloqueioJudicial", evidencia.bloqueioJudicial().name())
                .addValue("financeira", json.writeValueAsString(item.financeira()));
    }

    private static MapSqlParameterSource parametros(Reserva reserva, Instant agora) {
        return new MapSqlParameterSource("id", reserva.id()).addValue("token", reserva.token())
                .addValue("tentativa", reserva.tentativa()).addValue("agora", timestamp(agora));
    }

    private static OffsetDateTime timestamp(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }

    private static void exigirLinha(int linhas) {
        if (linhas != 1) {
            throw new OptimisticLockingFailureException("Efeito não confirmado para a tentativa da Agenda");
        }
    }

    private static ProcessamentoAgenda ler(ResultSet linha, int numero) throws SQLException {
        var financiador = new Financiador(linha.getObject("financiador_id", UUID.class), new Cnpj(linha.getString("financiador_cnpj")));
        var sacador = new Sacador(linha.getObject("sacador_id", UUID.class), new Cnpj(linha.getString("sacador_cnpj")));
        var parametros = new ParametrosAgenda(sacador.cnpj(), linha.getString("nome"),
                Abrangencia.valueOf(linha.getString("abrangencia")), linha.getBoolean("termos_aceitos"),
                linha.getObject("vencimento_de", LocalDate.class), linha.getObject("vencimento_ate", LocalDate.class),
                linha.getBigDecimal("valor_face_de"), linha.getBigDecimal("valor_face_ate"));
        var referencias = new Referencias(linha.getString("referencia_processamento"), linha.getString("referencia_agenda"),
                linha.getString("referencia_carteira"));
        return new ProcessamentoAgenda(linha.getObject("id", UUID.class), referencias, linha.getObject("opt_in_id", UUID.class),
                financiador, sacador, parametros, instante(linha, "recebido_em"), Estado.valueOf(linha.getString("estado")),
                linha.getInt("tentativas"), instante(linha, "proxima_tentativa_em"), linha.getObject("reserva_token", UUID.class),
                instante(linha, "reservado_em"), instante(linha, "reserva_expira_em"), instante(linha, "tentativa_iniciada_em"),
                instante(linha, "referencia_recebiveis_em"), instante(linha, "materializada_em"),
                instante(linha, "autorizacao_decidida_em"), instante(linha, "finalizado_em"), linha.getString("diagnostico"));
    }

    private static Instant instante(ResultSet linha, String coluna) throws SQLException {
        var valor = linha.getObject(coluna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }
}
