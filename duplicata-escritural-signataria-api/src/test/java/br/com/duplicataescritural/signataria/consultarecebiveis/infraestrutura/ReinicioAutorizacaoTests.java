package br.com.duplicataescritural.signataria.consultarecebiveis.infraestrutura;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.consultarecebiveis.aplicacao.ServicoAutorizacaoConsulta;
import br.com.duplicataescritural.signataria.consultarecebiveis.dominio.AutorizacaoConsulta;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

@Testcontainers
class ReinicioAutorizacaoTests {
    private static final Instant AGORA = Instant.parse("2026-11-13T10:00:00.123456789Z");

    @Container
    static final PostgreSQLContainer POSTGRESQL = new PostgreSQLContainer("postgres:18-alpine");

    @Test
    void preservaSchemasHistoricosEConfirmaIdentidadesEAcessoAposReinicioNaV11() {
        var fonte = new DriverManagerDataSource(POSTGRESQL.getJdbcUrl(), POSTGRESQL.getUsername(), POSTGRESQL.getPassword());
        var jdbc = JdbcClient.create(fonte);
        var v2 = Flyway.configure().dataSource(fonte).schemas("escrituradora").target("2").load();
        assertThat(v2.migrate().migrationsExecuted).isEqualTo(2);
        var sacador = ExemploEscrituracao.sacador();
        var outro = new Sacador(UUID.randomUUID(), new Cnpj("12ABC34501DE35"), "Sacador alfanumérico",
                sacador.domicilio(), sacador.inicioOperacao(), true);
        var idNumerico = inserirDuplicataHistorica(jdbc, sacador);
        var idAlfanumerico = inserirDuplicataHistorica(jdbc, outro);
        var idPendente = UUID.randomUUID();
        var json = new JsonMapper();
        var decidida = AGORA.truncatedTo(ChronoUnit.MICROS);
        jdbc.sql("""
                INSERT INTO escrituradora.processamento_escrituracao
                    (id, sacador_id, operacao, chave_idempotencia, dados, sacador_no_recebimento, recebido_em,
                     estado, proxima_execucao_em)
                VALUES (:id, :sacador, 'ESCRITURACAO_MANUAL', 'legado-v2', CAST(:dados AS jsonb),
                    CAST(:fotografia AS jsonb), :recebido, 'PENDENTE', :agendado)
                """).param("id", idPendente).param("sacador", sacador.id())
                .param("dados", json.writeValueAsString(ExemploEscrituracao.dados()))
                .param("fotografia", json.writeValueAsString(sacador.fotografia()))
                .param("recebido", decidida.minus(1, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC))
                .param("agendado", decidida.plus(1, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC)).update();
        var pedidos = linhas(jdbc, "processamento_escrituracao");
        var duplicatas = linhas(jdbc, "duplicata");
        var sacadores = linhas(jdbc, "sacador");
        var financiador = new FinanciadorAutenticado(UUID.randomUUID());
        var idAutorizacao = UUID.randomUUID();
        var chave = new ChaveIdempotencia("persistencia");
        var fim = decidida.plusSeconds(3600);

        var v3 = migrar(fonte, 3, checksums(v2));
        jdbc.sql("""
                INSERT INTO escrituradora.autorizacao_consulta
                    (id, financiador_id, sacador_id, cnpj_sacador, operacao, chave_idempotencia,
                     solicitada_em, fim_vigencia, estado, decidida_em, inicio_vigencia)
                VALUES (:id, :financiador, :sacador, :cnpj, 'SOLICITAR_AUTORIZACAO_CONSULTA', :chave,
                    CAST(:decidida AS timestamptz), CAST(:fim AS timestamptz), 'ATIVA',
                    CAST(:decidida AS timestamptz), CAST(:decidida AS timestamptz))
                """).param("id", idAutorizacao).param("financiador", financiador.id()).param("sacador", sacador.id())
                .param("cnpj", sacador.cnpj().valor()).param("chave", chave.valor())
                .param("decidida", decidida.toString()).param("fim", fim.toString()).update();
        var autorizacaoAtiva = linhas(jdbc, "autorizacao_consulta");
        verificarEscrituracaoHistorica(jdbc, pedidos, duplicatas);

        var v4 = migrar(fonte, 4, checksums(v3));
        assertThat(linhas(jdbc, "opt_in_rde")).isEmpty();
        assertThat(linhas(jdbc, "autorizacao_consulta")).isEqualTo(autorizacaoAtiva);
        verificarEscrituracaoHistorica(jdbc, pedidos, duplicatas);

        var idRevogada = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO escrituradora.autorizacao_consulta
                    (id, financiador_id, sacador_id, cnpj_sacador, operacao, chave_idempotencia, solicitada_em,
                     fim_vigencia, estado, decidida_em, inicio_vigencia, revogada_em, revogado_por)
                SELECT :novo, financiador_id, sacador_id, cnpj_sacador, operacao, 'revogada-legada', solicitada_em,
                    fim_vigencia, 'REVOGADA', decidida_em, inicio_vigencia, decidida_em, 'FINANCIADOR'
                FROM escrituradora.autorizacao_consulta WHERE id = :ativa
                """).param("novo", idRevogada).param("ativa", idAutorizacao).update();
        var autorizacoes = linhas(jdbc, "autorizacao_consulta");
        var optIn = incluirOptInHistorico(jdbc, financiador, sacador);
        var optInsV4 = linhas(jdbc, "opt_in_rde");

        var v5 = migrar(fonte, 5, checksums(v4));
        assertThat(linhas(jdbc, "processamento_opt_in")).isEmpty();
        assertThat(linhas(jdbc, "opt_in_rde")).isEqualTo(optInsV4);
        assertThat(linhas(jdbc, "autorizacao_consulta")).isEqualTo(autorizacoes);
        verificarEscrituracaoHistorica(jdbc, pedidos, duplicatas);

        var v7 = migrar(fonte, 7, checksums(v5));
        var optInsV7 = linhas(jdbc, "opt_in_rde");
        new RepositorioProcessamentoOptIn(jdbc).incluir(UUID.randomUUID(), UUID.randomUUID(), optIn.dados(), optIn.informadoEm());
        var processamentosOptIn = linhas(jdbc, "processamento_opt_in");
        var v8 = migrar(fonte, 8, checksums(v7));
        var checksumsV8 = checksums(v8);
        var duplicatasV8 = linhas(jdbc, "duplicata");
        var v9 = migrar(fonte, 9, checksumsV8);
        var checksumsV9 = checksums(v9);
        assertThat(linhas(jdbc, "duplicata")).isEqualTo(duplicatasV8);
        incluirFotografiasV9(jdbc, optIn, sacador, idNumerico, decidida);
        var agendasV9 = linhas(jdbc, "processamento_agenda");
        var itensV9 = jdbc.sql("SELECT to_jsonb(i)::text FROM escrituradora.item_agenda i").query(String.class).list();
        migrar(fonte, 11, checksumsV9);

        List<String> iudsHistoricos;
        UUID idNova;
        String iudNova;
        try (var contexto = iniciar(financiador.id())) {
            var flyway = contexto.getBean(Flyway.class);
            verificarMigracoes(flyway, 11, checksumsV9);
            assertThat(linhas(jdbc, "sacador")).isEqualTo(sacadores);
            assertThat(linhas(jdbc, "processamento_escrituracao")).isEqualTo(pedidos);
            assertThat(linhas(jdbc, "autorizacao_consulta")).isEqualTo(autorizacoes);
            assertThat(linhas(jdbc, "opt_in_rde")).isEqualTo(optInsV7);
            assertThat(linhas(jdbc, "processamento_opt_in")).isEqualTo(processamentosOptIn);
            assertThat(linhas(jdbc, "duplicata")).isEqualTo(duplicatasV8);
            assertThat(jdbc.sql("""
                    SELECT (to_jsonb(a) - 'versao_financeira')::text
                    FROM escrituradora.processamento_agenda a ORDER BY id
                    """).query(String.class).list()).isEqualTo(agendasV9);
            assertThat(jdbc.sql("""
                    SELECT (to_jsonb(i) - 'evidencia_financeira')::text FROM escrituradora.item_agenda i
                    """).query(String.class).list()).isEqualTo(itensV9);
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.processamento_agenda WHERE versao_financeira IS NULL")
                    .query(Long.class).single()).isEqualTo(2);
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.item_agenda WHERE evidencia_financeira IS NULL")
                    .query(Long.class).single()).isOne();
            assertThat(jdbc.sql("""
                    SELECT (to_jsonb(d) - 'iud')::text FROM escrituradora.duplicata d ORDER BY id
                    """).query(String.class).list()).isEqualTo(duplicatas);
            var optInMigrado = contexto.getBean(RepositorioOptIn.class).buscarPorId(optIn.id()).orElseThrow().optIn();
            assertThat(optInMigrado.identificadorExterno()).isPresent();
            assertThat(optInMigrado.dados()).isEqualTo(optIn.dados());
            assertThat(optInMigrado.anuencia()).isEqualTo(optIn.anuencia());
            assertThat(optInMigrado.informadoEm()).isEqualTo(optIn.informadoEm());
            assertThat(optInMigrado.limiteManifestacao()).isEqualTo(optIn.limiteManifestacao());
            assertThat(optInMigrado.estado()).isEqualTo(OptIn.Estado.CANCELADO);
            assertThat(optInMigrado.manifestacao()).isEqualTo(optIn.manifestacao());
            assertThat(optInMigrado.cancelamento()).contains(new OptIn.Cancelamento(
                    OptIn.AutorCancelamento.SACADOR, optIn.informadoEm().plusSeconds(1)));

            var repositorio = contexto.getBean(DuplicataRepository.class);
            iudsHistoricos = List.of(repositorio.findById(idNumerico).orElseThrow().iud(),
                    repositorio.findById(idAlfanumerico).orElseThrow().iud());
            assertThat(iudsHistoricos).doesNotHaveDuplicates().allSatisfy(iud -> assertThat(iud).matches("0[0-9]{19}"));

            var autorizacao = contexto.getBean(ServicoAutorizacaoConsulta.class);
            var avaliacao = autorizacao.consultar(financiador, idAutorizacao);
            var persistida = avaliacao.autorizacao();
            assertThat(persistida.estado()).isEqualTo(AutorizacaoConsulta.Estado.ATIVA);
            assertThat(persistida.decididaEm()).isEqualTo(decidida);
            assertThat(avaliacao.vigente()).isTrue();
            assertThat(autorizacao.solicitar(financiador, chave, new Cnpj("11.222.333/0001-81"), fim).id())
                    .isEqualTo(idAutorizacao);
            assertThat(autorizacao.consultar(financiador, idRevogada).autorizacao().estado())
                    .isEqualTo(AutorizacaoConsulta.Estado.REVOGADA);
            assertThat(autorizacao.consultarDuplicatas(financiador, idAutorizacao, 0, 10).duplicatas().getContent())
                    .singleElement().satisfies(item -> assertThat(item.idDuplicata()).isEqualTo(idNumerico));
            autorizacao.revogar(financiador, idAutorizacao);

            var escrituracao = contexto.getBean(ServicoEscrituracao.class);
            assertThat(escrituracao.consultar(idPendente, sacador.id()).orElseThrow().idDuplicata()).isNull();
            var nova = escrituracao.receber(sacador.fotografia(), new ChaveIdempotencia("depois-v9"), ExemploEscrituracao.dados());
            assertThat(nova.recebidoEm()).isEqualTo(decidida);
            assertThat(nova.proximaExecucaoEm()).isEqualTo(decidida);
            contexto.getBean(ServicoProcessamentoEscrituracao.class).processarProximo();
            var concluida = escrituracao.consultar(nova.id(), sacador.id()).orElseThrow();
            assertThat(concluida.estado()).isEqualTo(ProcessamentoEscrituracao.Estado.CONCLUIDO);
            assertThat(concluida.finalizadoEm()).isEqualTo(decidida);
            idNova = concluida.idDuplicata();
            iudNova = repositorio.findById(idNova).orElseThrow().iud();
            assertThat(iudNova).matches("0[0-9]{19}").isNotIn(iudsHistoricos);
        }
        try (var reiniciado = iniciar(financiador.id())) {
            var flyway = reiniciado.getBean(Flyway.class);
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            verificarMigracoes(flyway, 11, checksumsV9);
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.outbox_escrituracao")
                    .query(Long.class).single()).isZero();
            assertThat(linhas(jdbc, "processamento_opt_in")).isEqualTo(processamentosOptIn);
            var repositorio = reiniciado.getBean(DuplicataRepository.class);
            assertThat(repositorio.findAllById(List.of(idNumerico, idAlfanumerico, idNova)))
                    .extracting(Duplicata::id, Duplicata::iud)
                    .containsExactlyInAnyOrder(tuple(idNumerico, iudsHistoricos.get(0)),
                            tuple(idAlfanumerico, iudsHistoricos.get(1)), tuple(idNova, iudNova));
            assertThat(reiniciado.getBean(ServicoAutorizacaoConsulta.class)
                    .consultar(financiador, idAutorizacao).autorizacao().estado())
                    .isEqualTo(AutorizacaoConsulta.Estado.REVOGADA);
        }
    }

    private void incluirFotografiasV9(JdbcClient jdbc, OptIn optIn, Sacador sacador, UUID duplicata, Instant referencia) {
        var idComItem = UUID.randomUUID();
        for (var id : List.of(idComItem, UUID.randomUUID())) {
            jdbc.sql("""
                    INSERT INTO escrituradora.processamento_agenda
                        (id, opt_in_id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                         nome, abrangencia, termos_aceitos, estado, tentativas, recebido_em,
                         tentativa_iniciada_em, referencia_recebiveis_em, materializada_em,
                         autorizacao_decidida_em, finalizado_em)
                    VALUES (:id, :optIn, :financiador, :finCnpj, :sacador, :sacCnpj,
                        'Fotografia legada', 'AGENDA_ATIVA', true, 'CONCLUIDO', 1,
                        :referencia, :referencia, :referencia, :referencia, :referencia, :referencia)
                    """).param("id", id).param("optIn", optIn.id()).param("financiador", optIn.dados().financiador().id())
                    .param("finCnpj", optIn.dados().financiador().documento().valor())
                    .param("sacador", sacador.id()).param("sacCnpj", sacador.cnpj().valor())
                    .param("referencia", referencia.atOffset(ZoneOffset.UTC)).update();
        }
        jdbc.sql("""
                INSERT INTO escrituradora.item_agenda
                    (processamento_id, duplicata_id, iud, sacado_cnpj, faturamento, vencimento, valor_face, escriturada_em,
                     evidencia_origem, evidencia_versao, evidencia_origem_escrituracao, evidencia_referencia_em,
                     evidencia_valida_ate, evidencia_pagamento, evidencia_comprometimento,
                     evidencia_bloqueio_sacador, evidencia_bloqueio_judicial)
                SELECT :agenda, id, iud, '12ABC34501DE35', DATE '2024-01-10', DATE '2024-02-10', 100, escriturada_em,
                    'CENARIO_V9', '1', 'SIGNATARIA_LOCAL', escriturada_em, :fim,
                    'EM_ABERTO', 'DESCONHECIDO', 'DESCONHECIDO', 'DESCONHECIDO'
                FROM escrituradora.duplicata WHERE id = :duplicata
                """).param("agenda", idComItem).param("duplicata", duplicata)
                .param("fim", referencia.plusSeconds(60).atOffset(ZoneOffset.UTC)).update();
    }

    private UUID inserirDuplicataHistorica(JdbcClient jdbc, Sacador sacador) {
        var json = new JsonMapper();
        jdbc.sql("""
                INSERT INTO escrituradora.sacador (id, cnpj, nome, domicilio, inicio_operacao, habilitado)
                VALUES (:id, :cnpj, :nome, CAST(:domicilio AS jsonb), :inicio, true)
                """).param("id", sacador.id()).param("cnpj", sacador.cnpj().valor()).param("nome", sacador.nome())
                .param("domicilio", json.writeValueAsString(sacador.domicilio())).param("inicio", sacador.inicioOperacao()).update();
        var id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO escrituradora.duplicata
                    (id, sacador_id, sacador_cnpj, numero_duplicata, numero_fatura, numero_parcela, dados, escriturada_em)
                VALUES (:id, :sacador, :cnpj, 'DUP-HISTORICA', 'FAT-HISTORICA', 1,
                    CAST(:dados AS jsonb) || '{"numeroDuplicata":"DUP-HISTORICA","numeroFatura":"FAT-HISTORICA"}'::jsonb,
                    TIMESTAMPTZ '2026-11-12 09:00:00.123456+00')
                """).param("id", id).param("sacador", sacador.id()).param("cnpj", sacador.cnpj().valor())
                .param("dados", json.writeValueAsString(ExemploEscrituracao.dados())).update();
        jdbc.sql("""
                INSERT INTO escrituradora.processamento_escrituracao
                    (id, sacador_id, operacao, chave_idempotencia, dados, sacador_no_recebimento, recebido_em,
                     estado, tentativas, id_duplicata, escriturada_em, finalizado_em)
                SELECT gen_random_uuid(), sacador_id, 'ESCRITURACAO_MANUAL', 'concluido-legado', dados,
                    CAST(:fotografia AS jsonb), escriturada_em, 'CONCLUIDO', 1, id, escriturada_em, escriturada_em
                FROM escrituradora.duplicata WHERE id = :id
                """).param("id", id).param("fotografia", json.writeValueAsString(sacador.fotografia())).update();
        return id;
    }

    private OptIn incluirOptInHistorico(JdbcClient jdbc, FinanciadorAutenticado financiador, Sacador sacador) {
        var beneficiario = new DadosOptIn.Financiador(financiador.id(), new Cnpj("12ABC34501DE35"));
        var emitente = new DadosOptIn.Sacador(sacador.id(), sacador.cnpj());
        var informado = Instant.parse("2026-11-12T09:00:00.123456Z");
        var data = LocalDate.of(2026, 11, 11);
        var parametros = new ParametrosOptIn(ParametrosOptIn.Abrangencia.AGENDA_ATIVA, informado, informado.plusSeconds(86400));
        var informe = new DadosOptIn(beneficiario, emitente, "anuencia-legada", data, parametros);
        var anuencia = new AnuenciaOptIn(beneficiario, emitente, "anuencia-legada", data, parametros);
        var optIn = OptIn.informar(UUID.randomUUID(), beneficiario, informe, Optional.of(anuencia),
                informado, informado.plusSeconds(86400));
        optIn.aprovar(emitente, informado, informado);
        // O schema histórico guarda autor e instante, sem o documento de impedimento da V6.
        var canceladoEm = informado.plusSeconds(1);
        jdbc.sql("""
                INSERT INTO escrituradora.opt_in_rde (
                    id, financiador_id, financiador_cnpj, sacador_id, sacador_cnpj,
                    codigo_autorizacao, data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia,
                    informado_em, limite_manifestacao, anuencia_financiador_id, anuencia_financiador_cnpj,
                    anuencia_sacador_id, anuencia_sacador_cnpj, anuencia_codigo_autorizacao, anuencia_data_autorizacao,
                    anuencia_abrangencia, anuencia_inicio_vigencia, anuencia_fim_vigencia,
                    resultado_manifestacao, manifestada_em, manifestacao_efetivada_em,
                    autor_cancelamento, cancelamento_efetivado_em)
                VALUES (:id, :financiador, :financiadorCnpj, :sacador, :sacadorCnpj,
                    :codigo, :data, 'AGENDA_ATIVA', :inicio, :fim, :inicio, :fim,
                    :financiador, :financiadorCnpj, :sacador, :sacadorCnpj, :codigo, :data, 'AGENDA_ATIVA', :inicio, :fim,
                    'APROVADO', :inicio, :inicio, 'SACADOR', :cancelado)
                """).param("id", optIn.id()).param("financiador", beneficiario.id())
                .param("financiadorCnpj", beneficiario.documento().valor()).param("sacador", emitente.id())
                .param("sacadorCnpj", emitente.cnpj().valor()).param("codigo", informe.codigoAutorizacao())
                .param("data", data).param("inicio", informado.atOffset(ZoneOffset.UTC))
                .param("fim", parametros.fimVigencia().atOffset(ZoneOffset.UTC))
                .param("cancelado", canceladoEm.atOffset(ZoneOffset.UTC)).update();
        return optIn;
    }

    private void verificarEscrituracaoHistorica(JdbcClient jdbc, List<String> pedidos, List<String> duplicatas) {
        assertThat(linhas(jdbc, "processamento_escrituracao")).isEqualTo(pedidos);
        assertThat(linhas(jdbc, "duplicata")).isEqualTo(duplicatas);
    }

    private List<String> linhas(JdbcClient jdbc, String tabela) {
        return jdbc.sql("SELECT to_jsonb(l)::text FROM escrituradora." + tabela + " l ORDER BY id")
                .query(String.class).list();
    }

    private Flyway migrar(DriverManagerDataSource fonte, int versao, List<Integer> anteriores) {
        var flyway = Flyway.configure().dataSource(fonte).schemas("escrituradora").target(Integer.toString(versao)).load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(versao - anteriores.size());
        verificarMigracoes(flyway, versao, anteriores);
        return flyway;
    }

    private void verificarMigracoes(Flyway flyway, int versao, List<Integer> anteriores) {
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo(Integer.toString(versao));
        assertThat(checksums(flyway)).hasSize(versao).startsWith(anteriores.toArray(Integer[]::new));
        flyway.validate();
    }

    private List<Integer> checksums(Flyway flyway) {
        return Arrays.stream(flyway.info().applied()).filter(migracao -> migracao.getVersion() != null)
                .map(migracao -> migracao.getChecksum()).toList();
    }

    private ConfigurableApplicationContext iniciar(UUID financiador) {
        return new SpringApplicationBuilder(SignatariaApplication.class, RelogioTeste.class).run(
                "--server.port=0", "--spring.profiles.active=local",
                "--spring.datasource.url=" + POSTGRESQL.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRESQL.getUsername(),
                "--spring.datasource.password=" + POSTGRESQL.getPassword(),
                "--signataria.escrituracao.processamento.habilitado=false",
                "--signataria.autenticacao-local.tokens[0].sha256=" + "a".repeat(64),
                "--signataria.autenticacao-local.tokens[0].financiador-id=" + financiador);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioTeste {
        @Bean
        @Primary
        Clock relogioFixo() {
            return Clock.fixed(AGORA, ZoneOffset.UTC);
        }

        @Bean
        @Primary
        FonteTempoOperacional tempoFixo(Clock relogio) {
            return relogio::instant;
        }
    }
}
