package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import br.com.duplicataescritural.signataria.registro.optin.dominio.VigenciaCivilOptIn.LimitesFim;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RepositorioOptIn {

    private final JdbcClient jdbc;
    private final RepositorioOptInJpa persistidos;
    private final EntityManager entidades;

    RepositorioOptIn(JdbcClient jdbc, RepositorioOptInJpa persistidos, EntityManager entidades) {
        this.jdbc = jdbc;
        this.persistidos = persistidos;
        this.entidades = entidades;
    }

    @Transactional
    public void incluir(OptIn optIn) {
        var persistido = new OptInPersistido(optIn);
        entidades.persist(persistido);
        gravar(persistido);
    }

    @Transactional(readOnly = true)
    public Optional<Leitura> buscarPorId(UUID id) {
        return persistidos.findById(id).map(this::lerEDesvincular);
    }

    @Transactional(readOnly = true)
    public Optional<Leitura> buscarPorIdentificadorExterno(String identificador) {
        if (identificador == null) {
            return Optional.empty();
        }
        return persistidos.findByIdentificadorExterno(identificador).map(this::lerEDesvincular);
    }

    @Transactional(readOnly = true)
    public Optional<Leitura> buscarDoTitular(IdentidadeOptIn titular, String referencia) {
        if (referencia == null) {
            return Optional.empty();
        }
        var persistido = switch (titular.papel()) {
            case FINANCIADOR -> persistidos.findByIdentificadorExternoAndFinanciadorIdAndFinanciadorCnpj(
                    referencia, titular.id(), titular.documento().valor());
            case SACADOR -> persistidos.findByIdentificadorExternoAndSacadorIdAndSacadorCnpj(
                    referencia, titular.id(), titular.documento().valor());
        };
        return persistido.map(this::lerEDesvincular);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Leitura> compartilharDoTitular(IdentidadeOptIn titular, String referencia) {
        if (referencia == null) {
            return Optional.empty();
        }
        var persistido = switch (titular.papel()) {
            case FINANCIADOR -> persistidos.findCompartilhadoByIdentificadorExternoAndFinanciadorIdAndFinanciadorCnpj(
                    referencia, titular.id(), titular.documento().valor());
            case SACADOR -> persistidos.findCompartilhadoByIdentificadorExternoAndSacadorIdAndSacadorCnpj(
                    referencia, titular.id(), titular.documento().valor());
        };
        return persistido.map(this::lerEDesvincular);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Leitura> compartilharDoTitular(IdentidadeOptIn titular, UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        var persistido = switch (titular.papel()) {
            case FINANCIADOR -> persistidos.findCompartilhadoByIdAndFinanciadorIdAndFinanciadorCnpj(
                    id, titular.id(), titular.documento().valor());
            case SACADOR -> persistidos.findCompartilhadoByIdAndSacadorIdAndSacadorCnpj(
                    id, titular.id(), titular.documento().valor());
        };
        return persistido.map(this::lerEDesvincular);
    }

    public Optional<Leitura> bloquearParaCancelamento(UUID id) {
        // PESSIMISTIC_WRITE gera FOR NO KEY UPDATE neste dialeto e permite FOR KEY SHARE.
        return jdbc.sql("SELECT * FROM escrituradora.opt_in_rde WHERE id = :id FOR UPDATE")
                .param("id", id).query(RepositorioOptIn::ler).optional();
    }

    public Pagina listarDoTitular(IdentidadeOptIn titular, Filtros filtros, LimitesFim limitesFim) {
        // Uma única instrução dá à contagem e à página o mesmo snapshot, inclusive quando a página é vazia.
        var consulta = vincularTitular(jdbc.sql("""
                WITH visiveis AS (
                    SELECT o.* FROM escrituradora.opt_in_rde o
                    WHERE o.identificador_externo IS NOT NULL AND %s
                      AND (CAST(:codigo AS text) IS NULL OR o.codigo_autorizacao = :codigo)
                      AND (CAST(:sacador AS text) IS NULL OR o.sacador_cnpj = :sacador)
                      AND (CAST(:fimInferior AS timestamptz) IS NULL OR
                          (o.fim_vigencia > :fimInferior AND o.fim_vigencia <= :fimSuperior))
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
                .param("fimInferior", limitesFim == null ? null : timestamp(limitesFim.inferiorExclusivo()))
                .param("fimSuperior", limitesFim == null ? null : timestamp(limitesFim.superiorInclusivo()))
                .param("razao", filtros.razaoSocial())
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

    @Transactional
    public void atualizar(Leitura leitura) {
        var optIn = leitura.optIn();
        var persistido = persistidos.findById(optIn.id())
                .filter(atual -> atual.versao() == leitura.versao)
                .orElseThrow(() -> new ObjectOptimisticLockingFailureException(OptIn.class, optIn.id()));
        persistido.atualizarFatos(optIn);
        gravar(persistido);
    }

    private void gravar(OptInPersistido persistido) {
        // O comando JDBC precisa observar a escrita antes de concluir na mesma transa??o.
        entidades.flush();
        entidades.detach(persistido);
    }

    private Leitura lerEDesvincular(OptInPersistido persistido) {
        // A próxima leitura observa o banco. O lock segue até o fim da transação.
        entidades.detach(persistido);
        return new Leitura(persistido.reconstituir(), persistido.versao());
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
