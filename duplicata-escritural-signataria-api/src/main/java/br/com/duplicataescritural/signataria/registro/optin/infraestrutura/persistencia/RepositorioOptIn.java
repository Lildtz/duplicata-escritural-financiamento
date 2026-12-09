package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.IdentidadeOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Papel;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.Filtros;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.Pagina;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.AutorCancelamento;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Cancelamento;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Manifestacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

@Repository
public class RepositorioOptIn {

    private final JdbcClient jdbc;

    public RepositorioOptIn(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void incluir(OptIn optIn) {
        var dados = optIn.dados();
        var anuencia = optIn.anuencia();
        var insercao = jdbc.sql("""
                INSERT INTO escrituradora.opt_in_rde (
                    id, identificador_externo, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    codigo_autorizacao, data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia,
                    informado_em, limite_manifestacao, anuencia_financiador_id, anuencia_financiador_cnpj,
                    anuencia_sacador_id, anuencia_sacador_cnpj, anuencia_codigo_autorizacao, anuencia_data_autorizacao,
                    anuencia_abrangencia, anuencia_inicio_vigencia, anuencia_fim_vigencia,
                    resultado_manifestacao, motivo_recusa, manifestada_em, manifestacao_efetivada_em,
                    autor_cancelamento, cancelamento_efetivado_em)
                VALUES (
                    :id, :identificador_externo, :financiador_id, :financiador_cnpj, :sacador_id, :sacador_cnpj,
                    :codigo_autorizacao, :data_autorizacao, :abrangencia, :inicio_vigencia, :fim_vigencia,
                    :informado_em, :limite_manifestacao, :anuencia_financiador_id, :anuencia_financiador_cnpj,
                    :anuencia_sacador_id, :anuencia_sacador_cnpj, :anuencia_codigo_autorizacao, :anuencia_data_autorizacao,
                    :anuencia_abrangencia, :anuencia_inicio_vigencia, :anuencia_fim_vigencia,
                    :resultado_manifestacao, :motivo_recusa, :manifestada_em, :manifestacao_efetivada_em,
                    :autor_cancelamento, :cancelamento_efetivado_em)
                """).param("informado_em", timestamp(optIn.informadoEm()))
                .param("limite_manifestacao", timestamp(optIn.limiteManifestacao()))
                .params(camposAutorizacao("", dados.financiador(), dados.sacador(), dados.codigoAutorizacao(),
                        dados.dataAutorizacao(), dados.parametros()))
                .params(camposAutorizacao("anuencia_", anuencia.financiador(), anuencia.sacador(),
                        anuencia.codigoAutorizacao(), anuencia.dataAutorizacao(), anuencia.parametrosAutorizados()));
        vincularFatos(insercao, optIn).update();
    }

    public Optional<Leitura> buscarPorId(UUID id) {
        return jdbc.sql("SELECT * FROM escrituradora.opt_in_rde WHERE id = :id")
                .param("id", id).query(RepositorioOptIn::ler).optional();
    }

    public Optional<Leitura> buscarPorIdentificadorExterno(String identificador) {
        return jdbc.sql("SELECT * FROM escrituradora.opt_in_rde WHERE identificador_externo = :identificador")
                .param("identificador", identificador).query(RepositorioOptIn::ler).optional();
    }

    public Optional<Leitura> buscarDoTitular(IdentidadeOptIn titular, String referencia) {
        return buscarDoTitular(titular, referencia, "");
    }

    public Optional<Leitura> compartilharDoTitular(IdentidadeOptIn titular, String referencia) {
        return buscarDoTitular(titular, referencia, " FOR SHARE OF o");
    }

    private Optional<Leitura> buscarDoTitular(IdentidadeOptIn titular, String referencia, String lock) {
        return vincularTitular(jdbc.sql("""
                SELECT o.* FROM escrituradora.opt_in_rde o
                WHERE o.identificador_externo = :referencia AND
                """ + predicadoTitular(titular) + lock), titular)
                .param("referencia", referencia).query(RepositorioOptIn::ler).optional();
    }

    public Optional<Leitura> compartilharDoTitular(IdentidadeOptIn titular, UUID id) {
        return vincularTitular(jdbc.sql("""
                SELECT o.* FROM escrituradora.opt_in_rde o WHERE o.id = :id AND
                """ + predicadoTitular(titular) + " FOR SHARE OF o"), titular)
                .param("id", id).query(RepositorioOptIn::ler).optional();
    }

    public Optional<Leitura> bloquearParaCancelamento(UUID id) {
        return jdbc.sql("SELECT * FROM escrituradora.opt_in_rde WHERE id = :id FOR UPDATE")
                .param("id", id).query(RepositorioOptIn::ler).optional();
    }

    public Pagina listarDoTitular(IdentidadeOptIn titular, Filtros filtros) {
        // Uma única instrução dá à contagem e à página o mesmo snapshot, inclusive quando a página é vazia.
        var consulta = vincularTitular(jdbc.sql("""
                WITH visiveis AS (
                    SELECT o.* FROM escrituradora.opt_in_rde o
                    WHERE o.identificador_externo IS NOT NULL AND %s
                      AND (CAST(:codigo AS text) IS NULL OR o.codigo_autorizacao = :codigo)
                      AND (CAST(:sacador AS text) IS NULL OR o.sacador_cnpj = :sacador)
                      AND (CAST(:dataFinal AS date) IS NULL OR
                          CAST((o.fim_vigencia - INTERVAL '1 microsecond') AT TIME ZONE 'America/Sao_Paulo' AS date) = :dataFinal)
                      AND (CAST(:razao AS text) IS NULL OR EXISTS (
                          SELECT 1 FROM escrituradora.sacador s
                          WHERE s.id = o.sacador_id AND s.cnpj = o.sacador_cnpj
                            AND lower(btrim(s.nome)) = lower(:razao)))
                      AND (CAST(:processamento AS text) IS NULL OR (:financiador AND EXISTS (
                          SELECT 1 FROM escrituradora.processamento_opt_in p
                          WHERE p.identificador_externo = :processamento AND p.tipo = 'INFORME_OPT_IN'
                            AND p.estado = 'CONCLUIDO' AND p.opt_in_criado_id = o.id
                            AND p.financiador_id = :ator AND p.financiador_cnpj = :documento)))
                ), pagina AS (
                    SELECT * FROM visiveis ORDER BY informado_em DESC, id DESC LIMIT :limite OFFSET :offset
                )
                SELECT t.total, pagina.* FROM (SELECT count(*) AS total FROM visiveis) t
                LEFT JOIN pagina ON true ORDER BY pagina.informado_em DESC, pagina.id DESC
                """.formatted(predicadoTitular(titular))), titular)
                .param("codigo", filtros.codigo()).param("sacador", filtros.sacador() == null ? null : filtros.sacador().valor())
                .param("dataFinal", filtros.dataFinal()).param("razao", filtros.razaoSocial())
                .param("processamento", filtros.processamento()).param("financiador", titular.papel() == Papel.FINANCIADOR)
                .param("limite", filtros.tamanho()).param("offset", (filtros.pagina() - 1L) * filtros.tamanho());
        return consulta.query(linhas -> {
            var optIns = new ArrayList<OptIn>();
            long total = 0;
            while (linhas.next()) {
                total = linhas.getLong("total");
                if (linhas.getObject("id") != null) {
                    optIns.add(ler(linhas, 0).optIn());
                }
            }
            return new Pagina(optIns, total);
        });
    }

    private static String predicadoTitular(IdentidadeOptIn titular) {
        return titular.papel() == Papel.FINANCIADOR
                ? "o.financiador_id = :ator AND o.financiador_cnpj = :documento"
                : "o.sacador_id = :ator AND o.sacador_cnpj = :documento";
    }

    private static JdbcClient.StatementSpec vincularTitular(JdbcClient.StatementSpec consulta, IdentidadeOptIn titular) {
        return consulta.param("ator", titular.id()).param("documento", titular.documento().valor());
    }

    public void atualizar(Leitura leitura) {
        var atualizacao = jdbc.sql("""
                UPDATE escrituradora.opt_in_rde
                SET versao = versao + 1, identificador_externo = :identificador_externo,
                    resultado_manifestacao = :resultado_manifestacao, motivo_recusa = :motivo_recusa,
                    manifestada_em = :manifestada_em, manifestacao_efetivada_em = :manifestacao_efetivada_em,
                    autor_cancelamento = :autor_cancelamento, cancelamento_efetivado_em = :cancelamento_efetivado_em
                WHERE id = :id AND versao = :versao
                """).param("versao", leitura.versao);
        if (vincularFatos(atualizacao, leitura.optIn()).update() != 1) {
            throw new ObjectOptimisticLockingFailureException(OptIn.class, leitura.optIn().id());
        }
    }

    private static Map<String, ?> camposAutorizacao(String prefixo, Financiador financiador, Sacador sacador,
            String codigo, LocalDate data, ParametrosOptIn parametros) {
        return Map.of(
                prefixo + "financiador_id", financiador.id(),
                prefixo + "financiador_cnpj", financiador.documento().valor(),
                prefixo + "sacador_id", sacador.id(),
                prefixo + "sacador_cnpj", sacador.cnpj().valor(),
                prefixo + "codigo_autorizacao", codigo,
                prefixo + "data_autorizacao", data,
                prefixo + "abrangencia", parametros.abrangencia().name(),
                prefixo + "inicio_vigencia", timestamp(parametros.inicioVigencia()),
                prefixo + "fim_vigencia", timestamp(parametros.fimVigencia()));
    }

    private static JdbcClient.StatementSpec vincularFatos(JdbcClient.StatementSpec comando, OptIn optIn) {
        var manifestacao = optIn.manifestacao();
        var cancelamento = optIn.cancelamento();
        return comando.param("id", optIn.id())
                .param("identificador_externo", optIn.identificadorExterno().orElse(null))
                .param("resultado_manifestacao", manifestacao.map(Manifestacao::resultado).map(Enum::name).orElse(null))
                .param("motivo_recusa", manifestacao.flatMap(Manifestacao::motivo).map(Enum::name).orElse(null))
                .param("manifestada_em", manifestacao.map(Manifestacao::manifestadaEm).map(RepositorioOptIn::timestamp).orElse(null))
                .param("manifestacao_efetivada_em", manifestacao.map(Manifestacao::efetivadaEm).map(RepositorioOptIn::timestamp).orElse(null))
                .param("autor_cancelamento", cancelamento.map(Cancelamento::autor).map(Enum::name).orElse(null))
                .param("cancelamento_efetivado_em", cancelamento.map(Cancelamento::efetivadoEm).map(RepositorioOptIn::timestamp).orElse(null));
    }

    private static Leitura ler(ResultSet linha, int numeroLinha) throws SQLException {
        var dados = new DadosOptIn(financiador(linha, ""), sacador(linha, ""),
                linha.getString("codigo_autorizacao"), linha.getObject("data_autorizacao", LocalDate.class),
                parametros(linha, ""));
        var anuencia = new AnuenciaOptIn(financiador(linha, "anuencia_"), sacador(linha, "anuencia_"),
                linha.getString("anuencia_codigo_autorizacao"), linha.getObject("anuencia_data_autorizacao", LocalDate.class),
                parametros(linha, "anuencia_"));
        var optIn = OptIn.reconstituir(linha.getObject("id", UUID.class), dados, anuencia,
                instante(linha, "informado_em"), instante(linha, "limite_manifestacao"),
                Optional.ofNullable(linha.getString("identificador_externo")), lerManifestacao(linha), lerCancelamento(linha));
        return new Leitura(optIn, linha.getLong("versao"));
    }

    private static Financiador financiador(ResultSet linha, String prefixo) throws SQLException {
        return new Financiador(linha.getObject(prefixo + "financiador_id", UUID.class),
                new Cnpj(linha.getString(prefixo + "financiador_cnpj")));
    }

    private static Sacador sacador(ResultSet linha, String prefixo) throws SQLException {
        return new Sacador(linha.getObject(prefixo + "sacador_id", UUID.class),
                new Cnpj(linha.getString(prefixo + "sacador_cnpj")));
    }

    private static ParametrosOptIn parametros(ResultSet linha, String prefixo) throws SQLException {
        return new ParametrosOptIn(Abrangencia.valueOf(linha.getString(prefixo + "abrangencia")),
                instante(linha, prefixo + "inicio_vigencia"), instante(linha, prefixo + "fim_vigencia"));
    }

    private static Optional<Manifestacao> lerManifestacao(ResultSet linha) throws SQLException {
        String resultado = linha.getString("resultado_manifestacao");
        if (resultado == null) {
            return Optional.empty();
        }
        return Optional.of(new Manifestacao(Estado.valueOf(resultado),
                Optional.ofNullable(linha.getString("motivo_recusa")).map(MotivoRecusa::valueOf),
                instante(linha, "manifestada_em"), instante(linha, "manifestacao_efetivada_em")));
    }

    private static Optional<Cancelamento> lerCancelamento(ResultSet linha) throws SQLException {
        String autor = linha.getString("autor_cancelamento");
        if (autor == null) {
            return Optional.empty();
        }
        return Optional.of(new Cancelamento(AutorCancelamento.valueOf(autor), instante(linha, "cancelamento_efetivado_em")));
    }

    private static Instant instante(ResultSet linha, String coluna) throws SQLException {
        return linha.getObject(coluna, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime timestamp(Instant instante) {
        if (instante.getNano() % 1_000 != 0) {
            throw new IllegalArgumentException("Instante do Opt-in deve ser representável em microssegundos");
        }
        return instante.atOffset(ZoneOffset.UTC);
    }

    public static final class Leitura {
        private final OptIn optIn;
        private final long versao;

        private Leitura(OptIn optIn, long versao) {
            this.optIn = optIn;
            this.versao = versao;
        }

        public OptIn optIn() {
            return optIn;
        }
    }
}
