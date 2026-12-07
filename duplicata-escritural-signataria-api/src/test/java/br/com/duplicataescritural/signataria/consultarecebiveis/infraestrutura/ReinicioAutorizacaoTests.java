package br.com.duplicataescritural.signataria.consultarecebiveis.infraestrutura;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.consultarecebiveis.aplicacao.ServicoAutorizacaoConsulta;
import br.com.duplicataescritural.signataria.consultarecebiveis.dominio.AutorizacaoConsulta;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.SacadorAutenticado;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class ReinicioAutorizacaoTests {
    @Container
    static final PostgreSQLContainer POSTGRESQL = new PostgreSQLContainer("postgres:18-alpine");

    @Test
    void aplicaV3V4EV5PreservandoMigracoesDadosEAutorizacoesAposReinicio() {
        var v2 = Flyway.configure().dataSource(POSTGRESQL.getJdbcUrl(), POSTGRESQL.getUsername(), POSTGRESQL.getPassword())
                .schemas("escrituradora").target("2").load();
        v2.migrate();
        var checksums = Arrays.stream(v2.info().applied()).filter(m -> m.getVersion() != null).map(m -> m.getChecksum()).toList();
        var jdbc = JdbcClient.create(new DriverManagerDataSource(POSTGRESQL.getJdbcUrl(), POSTGRESQL.getUsername(), POSTGRESQL.getPassword()));
        var json = new JsonMapper();
        var sacador = ExemploEscrituracao.sacador();
        jdbc.sql("""
                INSERT INTO escrituradora.sacador (id, cnpj, nome, domicilio, inicio_operacao, habilitado)
                VALUES (:id, :cnpj, :nome, CAST(:domicilio AS jsonb), :inicio, true)
                """).param("id", sacador.id()).param("cnpj", sacador.cnpj().valor()).param("nome", sacador.nome())
                .param("domicilio", json.writeValueAsString(sacador.domicilio())).param("inicio", sacador.inicioOperacao()).update();
        jdbc.sql("""
                INSERT INTO escrituradora.processamento_escrituracao
                    (id, sacador_id, operacao, chave_idempotencia, dados, sacador_no_recebimento, recebido_em, estado)
                VALUES (:id, :sacador, 'ESCRITURACAO_MANUAL', 'legado-v2', CAST(:dados AS jsonb),
                    CAST(:fotografia AS jsonb), CURRENT_TIMESTAMP, 'PENDENTE')
                """).param("id", UUID.randomUUID()).param("sacador", sacador.id())
                .param("dados", json.writeValueAsString(ExemploEscrituracao.dados()))
                .param("fotografia", json.writeValueAsString(sacador.fotografia())).update();
        jdbc.sql("""
                INSERT INTO escrituradora.duplicata
                    (id, sacador_id, sacador_cnpj, numero_duplicata, numero_fatura, numero_parcela, dados, escriturada_em)
                VALUES (:id, :sacador, :cnpj, 'DUP-1', 'FAT-1', 1, CAST(:dados AS jsonb), CURRENT_TIMESTAMP)
                """).param("id", UUID.randomUUID()).param("sacador", sacador.id()).param("cnpj", sacador.cnpj().valor())
                .param("dados", json.writeValueAsString(ExemploEscrituracao.dados())).update();
        String pedidoLegado = jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_escrituracao p").query(String.class).single();
        String tituloLegado = jdbc.sql("SELECT to_jsonb(d)::text FROM escrituradora.duplicata d").query(String.class).single();
        var financiador = new FinanciadorAutenticado(UUID.randomUUID());
        var chave = new ChaveIdempotencia("persistencia");
        Instant fim = Instant.now().plusSeconds(3600);
        UUID id;
        Instant decidida;
        List<Integer> checksumsV3;
        List<Integer> checksumsV4;
        String optInV4;
        try (var primeira = iniciar(financiador.id(), 3)) {
            var flyway = primeira.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().toString()).isEqualTo("3");
            checksumsV3 = Arrays.stream(flyway.info().applied()).filter(m -> m.getVersion() != null)
                    .map(m -> m.getChecksum()).toList();
            assertThat(checksumsV3.subList(0, 2)).isEqualTo(checksums);
            flyway.validate();
            assertThat(jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_escrituracao p").query(String.class).single()).isEqualTo(pedidoLegado);
            assertThat(jdbc.sql("SELECT to_jsonb(d)::text FROM escrituradora.duplicata d").query(String.class).single()).isEqualTo(tituloLegado);
            var servico = primeira.getBean(ServicoAutorizacaoConsulta.class);
            var autorizacao = servico.solicitar(financiador, chave, sacador.cnpj(), fim);
            id = autorizacao.id();
            decidida = servico.decidir(new SacadorAutenticado(sacador.fotografia()), id, AutorizacaoConsulta.Decisao.APROVAR).decididaEm();
        }
        try (var segunda = iniciar(financiador.id(), 4)) {
            var flyway = segunda.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().toString()).isEqualTo("4");
            checksumsV4 = Arrays.stream(flyway.info().applied()).filter(m -> m.getVersion() != null)
                    .map(m -> m.getChecksum()).toList();
            assertThat(checksumsV4.subList(0, 3)).isEqualTo(checksumsV3);
            flyway.validate();
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.opt_in_rde").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_escrituracao p").query(String.class).single()).isEqualTo(pedidoLegado);
            assertThat(jdbc.sql("SELECT to_jsonb(d)::text FROM escrituradora.duplicata d").query(String.class).single()).isEqualTo(tituloLegado);
            var servico = segunda.getBean(ServicoAutorizacaoConsulta.class);
            var persistida = servico.consultar(financiador, id);
            assertThat(persistida.estado()).isEqualTo(AutorizacaoConsulta.Estado.ATIVA);
            assertThat(persistida.decididaEm()).isEqualTo(decidida);
            assertThat(persistida.vigente(Instant.now())).isTrue();
            assertThat(servico.solicitar(financiador, chave, new Cnpj("11.222.333/0001-81"), fim).id()).isEqualTo(id);
            servico.revogar(financiador, id);

            var beneficiario = new DadosOptIn.Financiador(financiador.id(), new Cnpj("12ABC34501DE35"));
            var emitente = new DadosOptIn.Sacador(sacador.id(), sacador.cnpj());
            var informado = Instant.parse("2026-11-12T09:00:00.123456Z");
            var data = LocalDate.of(2026, 11, 11);
            var parametros = new ParametrosOptIn(ParametrosOptIn.Abrangencia.AGENDA_ATIVA, informado, informado.plusSeconds(86400));
            var informe = new DadosOptIn(beneficiario, emitente, "anuencia-legada", data, parametros);
            var anuencia = new AnuenciaOptIn(beneficiario, emitente, "anuencia-legada", data, parametros);
            var optIn = OptIn.informar(UUID.randomUUID(), beneficiario, informe, Optional.of(anuencia),
                    informado, informado.plusSeconds(86400));
            segunda.getBean(RepositorioOptIn.class).incluir(optIn);
            optInV4 = jdbc.sql("SELECT to_jsonb(o)::text FROM escrituradora.opt_in_rde o").query(String.class).single();
        }
        try (var terceira = iniciar(financiador.id(), 5)) {
            var flyway = terceira.getBean(Flyway.class);
            assertThat(flyway.info().current().getVersion().toString()).isEqualTo("5");
            assertThat(Arrays.stream(flyway.info().applied()).filter(m -> m.getVersion() != null)
                    .limit(4).map(m -> m.getChecksum()).toList()).isEqualTo(checksumsV4);
            flyway.validate();
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.processamento_opt_in").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("SELECT to_jsonb(o)::text FROM escrituradora.opt_in_rde o").query(String.class).single()).isEqualTo(optInV4);
            assertThat(jdbc.sql("SELECT to_jsonb(p)::text FROM escrituradora.processamento_escrituracao p").query(String.class).single()).isEqualTo(pedidoLegado);
            assertThat(jdbc.sql("SELECT to_jsonb(d)::text FROM escrituradora.duplicata d").query(String.class).single()).isEqualTo(tituloLegado);
            assertThat(terceira.getBean(ServicoAutorizacaoConsulta.class).consultar(financiador, id).estado())
                    .isEqualTo(AutorizacaoConsulta.Estado.REVOGADA);
        }
    }

    private ConfigurableApplicationContext iniciar(UUID financiador, int versaoFlyway) {
        return new SpringApplicationBuilder(SignatariaApplication.class).run(
                "--server.port=0", "--spring.profiles.active=local",
                "--spring.datasource.url=" + POSTGRESQL.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRESQL.getUsername(),
                "--spring.datasource.password=" + POSTGRESQL.getPassword(),
                "--spring.flyway.target=" + versaoFlyway,
                "--signataria.escrituracao.processamento.habilitado=false",
                "--signataria.autenticacao-local.tokens[0].sha256=" + "a".repeat(64),
                "--signataria.autenticacao-local.tokens[0].financiador-id=" + financiador);
    }
}
