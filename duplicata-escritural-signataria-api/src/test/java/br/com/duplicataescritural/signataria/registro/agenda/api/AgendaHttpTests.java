package br.com.duplicataescritural.signataria.registro.agenda.api;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import br.com.duplicataescritural.worker.registro.agenda.infraestrutura.AgendadorAgenda;

import java.math.BigDecimal;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaCadastroSacador;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.DadosEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ServicoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura.CatalogoDisponibilidadeSimulado;
import br.com.duplicataescritural.signataria.registro.optin.api.RotasOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.signataria.registro.agenda.api.RotasAgenda.AGENDAS;
import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.UUID_PUBLICO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.*;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "signataria.agenda.processamento.habilitado=true", "signataria.agenda.processamento.polling=50ms",
        "signataria.opt-in.processamento.habilitado=false"
})
@Import({AgendaHttpTests.Configuracao.class, AgendadorAgenda.class})
@DirtiesContext
class AgendaHttpTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

    private static final Ator FIN = new Ator("F".repeat(48), UUID.randomUUID(), "11222333000181");
    private static final Ator OUTRO = new Ator("O".repeat(48), UUID.randomUUID(), "11444777000161");
    private static final Ator SAC = new Ator("S".repeat(48), UUID.randomUUID(), "12ABC34501DE35");
    private static final Ator FILIAL = new Ator("B".repeat(48), UUID.randomUUID(), "12ABC34501DF16");
    private static final List<String> DOCUMENTOS = List.of("11444777000161", "12ABC34501DF16", "12345678000195");
    private static final Instant AGORA = Instant.parse("2026-12-08T15:00:00.123456Z");
    private static final Instant FIM_VIGENCIA = Instant.parse("2026-12-11T03:00:00Z");
    private static final AtomicReference<Instant> RELOGIO = new AtomicReference<>(AGORA);
    private static final AtomicBoolean TEMPO_POSTGRESQL = new AtomicBoolean();
    private static final JsonMapper JSON = new JsonMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort int porta;
    @Autowired JdbcClient jdbc;
    @Autowired SacadorRepository sacadores;
    @Autowired DuplicataRepository duplicatas;
    @Autowired ServicoEscrituracao escrituracao;
    @Autowired ServicoProcessamentoOptIn optIn;
    @Autowired ServicoAgenda agendas;
    @Autowired RepositorioOptIn optIns;
    @Autowired PlatformTransactionManager transacoes;
    @MockitoSpyBean CatalogoDisponibilidadeSimulado catalogo;
    @MockitoSpyBean ConsultaCadastroSacador cadastro;
    @MockitoSpyBean RepositorioAgenda repositorioAgenda;
    @MockitoSpyBean RepositorioProcessamentoOptIn filaOptIn;

    @DynamicPropertySource
    static void provisionar(DynamicPropertyRegistry registro) {
        token(registro, 0, FIN, "financiador");
        token(registro, 1, OUTRO, "financiador");
        token(registro, 2, SAC, "sacador");
        anuencia(registro, 0, "AGENDA-HTTP");
        anuencia(registro, 1, "AGENDA-HTTP-OUTRA");
        anuencia(registro, 2, "AGENDA-HTTP-NOVA");
    }

    private static void anuencia(DynamicPropertyRegistry registro, int indice, String codigo) {
        var prefixo = "signataria.opt-in.anuencias[" + indice + "].";
        registro.add(prefixo + "financiador-id", FIN.id()::toString);
        registro.add(prefixo + "financiador-cnpj", FIN::cnpj);
        registro.add(prefixo + "sacador-id", SAC.id()::toString);
        registro.add(prefixo + "sacador-cnpj", SAC::cnpj);
        registro.add(prefixo + "codigo-autorizacao", () -> codigo);
        registro.add(prefixo + "data-autorizacao", () -> "2026-12-07");
        registro.add(prefixo + "abrangencia", () -> "AGENDA_ATIVA");
        registro.add(prefixo + "inicio-vigencia", () -> "2026-12-08T03:00:00Z");
        registro.add(prefixo + "fim-vigencia", FIM_VIGENCIA::toString);
    }

    @BeforeEach
    void preparar() {
        TEMPO_POSTGRESQL.set(false);
        RELOGIO.set(AGORA);
        jdbc.sql("TRUNCATE escrituradora.opt_in_rde, escrituradora.sacador CASCADE").update();
        for (var ator : List.of(SAC, FILIAL)) {
            sacadores.saveAndFlush(new Sacador(ator.id(), new Cnpj(ator.cnpj()), "Estabelecimento de teste",
                    ExemploEscrituracao.endereco(), LocalDate.of(2025, 1, 1), true));
        }
    }

    @Test
    void paginaAposFiltrarConcessoesOriginaisEOutraConcessaoNaoRestauraARevogada() throws Exception {
        var revogada = optInAprovado();
        var vigente = optInAprovado("AGENDA-HTTP-OUTRA");
        assertThat(vigente).isNotEqualTo(revogada);
        var primeiraRevogada = concluirAgenda(revogada);
        var primeiraVigente = concluirAgenda(vigente);
        var segundaRevogada = concluirAgenda(revogada);
        var segundaVigente = concluirAgenda(vigente);
        var listaAntes = get(AGENDAS, FIN, 200).path("data");
        var ordem = new ArrayList<String>();
        listaAntes.forEach(item -> ordem.add(item.path("idProcessamento").asString()));
        assertThat(ordem).containsExactly(segundaVigente.recibo().id(), segundaRevogada.recibo().id(),
                primeiraVigente.recibo().id(), primeiraRevogada.recibo().id());

        optInHttp("PATCH", RotasOptIn.OPT_OUT_FINANCIADOR.replace("{idOptIn}", revogada), FIN, null);
        var primeira = get(AGENDAS + "?tamanhoPagina=1", FIN, 200);
        var segunda = get(primeira.at("/links/next").asString(), FIN, 200);
        for (var pagina : List.of(primeira, segunda)) {
            assertThat(pagina.path("data").size()).isEqualTo(1);
            assertThat(pagina.at("/meta/totalRegistros").asInt()).isEqualTo(2);
            assertThat(pagina.at("/meta/totalPaginas").asInt()).isEqualTo(2);
        }
        assertThat(primeira.at("/data/0/idAgenda").asString()).isEqualTo(segundaVigente.id());
        assertThat(segunda.at("/data/0/idAgenda").asString()).isEqualTo(primeiraVigente.id());
        assertThat(segunda.at("/links/next").isMissingNode()).isTrue();
        assertThat(get(AGENDAS + "?pagina=3&tamanhoPagina=1", FIN, 200).path("data").size()).isZero();
        for (var autorizada : List.of(primeiraVigente, segundaVigente)) {
            get(autorizada.detalhe(), FIN, 200);
        }
        for (var antiga : List.of(primeiraRevogada, segundaRevogada)) {
            get(antiga.detalhe(), FIN, 404);
            assertThat(get(antiga.recibo().location(), FIN, 200).at("/data/status").asString()).isEqualTo("CONCLUIDO");
        }

        var nova = optInAprovado("AGENDA-HTTP-NOVA");
        assertThat(nova).isNotIn(revogada, vigente);
        var novaAgenda = concluirAgenda(nova);
        get(novaAgenda.detalhe(), FIN, 200);
        get(primeiraRevogada.detalhe(), FIN, 404);
        get(segundaRevogada.detalhe(), FIN, 404);
        assertThat(get(AGENDAS, FIN, 200).at("/meta/totalRegistros").asInt()).isEqualTo(3);
    }

    @Test
    void expiraConcessaoOriginalSemOcultarProcessamentoProprio() throws Exception {
        var agenda = concluirAgenda(optInAprovado());
        RELOGIO.set(FIM_VIGENCIA.minusNanos(1_000));
        assertThat(get(AGENDAS, FIN, 200).at("/data/0/idAgenda").asString()).isEqualTo(agenda.id());
        get(agenda.detalhe(), FIN, 200);

        RELOGIO.set(FIM_VIGENCIA);
        assertThat(get(AGENDAS, FIN, 200).at("/meta/totalRegistros").asInt()).isZero();
        get(agenda.detalhe(), FIN, 404);
        assertThat(get(agenda.recibo().location(), FIN, 200).at("/data/status").asString()).isEqualTo("CONCLUIDO");
    }

    @Test
    void postgresDecideVigenciaAposEsperaPorLockEProjetaOptInVencidoNoHttp() throws Exception {
        TEMPO_POSTGRESQL.set(true);
        RELOGIO.set(Instant.EPOCH);
        var concessao = optInVigenteNoBanco();
        var referencia = concessao.identificadorExterno().orElseThrow();
        var antesDaAgenda = agoraBanco().toInstant();
        var agenda = concluirAgenda(referencia);
        var tempoDaAgenda = jdbc.sql("""
                SELECT recebido_em, referencia_recebiveis_em FROM escrituradora.processamento_agenda
                WHERE referencia_agenda = :referencia
                """).param("referencia", agenda.id()).query((linha, numero) -> List.of(
                        linha.getObject("recebido_em", OffsetDateTime.class).toInstant(),
                        linha.getObject("referencia_recebiveis_em", OffsetDateTime.class).toInstant())).single();
        assertThat(tempoDaAgenda.getFirst()).isBetween(antesDaAgenda, tempoDaAgenda.getLast());
        assertThat(tempoDaAgenda.getLast()).isBeforeOrEqualTo(agoraBanco().toInstant());

        var detalheOptIn = RotasOptIn.DETALHE.replace("{idOptIn}", referencia);
        var listaOptIn = RotasOptIn.LISTA.replace("{numeroDocumento}", FIN.cnpj());
        assertThat(get(detalheOptIn, SAC, 200).at("/data/parametrosOptIn/descricaoStatus").asString())
                .isEqualTo("Aprovado pelo Sacador");
        assertThat(get(listaOptIn, FIN, 200).at("/data/0/parametrosOptIn/statusOptIn").asString())
                .isEqualTo("APROVADO_SACADOR");

        try (var concorrente = Executors.newSingleThreadExecutor()) {
            var leitura = new TransactionTemplate(transacoes).execute(status -> {
                jdbc.sql("SELECT id FROM escrituradora.opt_in_rde WHERE id = :id FOR UPDATE")
                        .param("id", concessao.id()).query(UUID.class).single();
                var bloqueador = jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
                var pendente = concorrente.submit(() -> get(agenda.detalhe(), FIN, 404));
                await().pollInSameThread().atMost(Duration.ofSeconds(5)).until(() -> jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity WHERE :pid = ANY(pg_blocking_pids(pid))
                        )
                        """).param("pid", bloqueador).query(Boolean.class).single());
                jdbc.sql("""
                        UPDATE escrituradora.opt_in_rde SET fim_vigencia = :fim, anuencia_fim_vigencia = :fim
                        WHERE id = :id
                        """).param("fim", agoraBanco()).param("id", concessao.id()).update();
                return pendente;
            });
            assertThat(leitura.get(5, TimeUnit.SECONDS)).isNotNull();
        }

        assertThat(get(detalheOptIn, SAC, 200).at("/data/parametrosOptIn/statusOptIn").asString())
                .isEqualTo("VENCIDO");
        assertThat(get(listaOptIn, FIN, 200).at("/data/0/parametrosOptIn/statusOptIn").asString())
                .isEqualTo("VENCIDO");
        assertThat(get(AGENDAS, FIN, 200).at("/meta/totalRegistros").asInt()).isZero();
    }

    @Test
    void postgresCarimbaRecebimentoEEfetivacaoDoOptOutERevogaAFotografia() throws Exception {
        TEMPO_POSTGRESQL.set(true);
        RELOGIO.set(Instant.EPOCH);
        var concessao = optInVigenteNoBanco();
        var referencia = concessao.identificadorExterno().orElseThrow();
        var agenda = concluirAgenda(referencia);
        var antes = agoraBanco().toInstant();

        optInHttp("PATCH", RotasOptIn.OPT_OUT_FINANCIADOR.replace("{idOptIn}", referencia), FIN, null);

        var carimbos = jdbc.sql("""
                SELECT p.recebido_em, p.efetivado_em, o.cancelamento_efetivado_em
                FROM escrituradora.processamento_opt_in p JOIN escrituradora.opt_in_rde o ON o.id = p.opt_in_alvo_id
                WHERE o.id = :id AND p.tipo = 'OPT_OUT_FINANCIADOR'
                """).param("id", concessao.id()).query((linha, numero) -> List.of(
                        linha.getObject("recebido_em", OffsetDateTime.class).toInstant(),
                        linha.getObject("efetivado_em", OffsetDateTime.class).toInstant(),
                        linha.getObject("cancelamento_efetivado_em", OffsetDateTime.class).toInstant())).single();
        assertThat(carimbos).isSorted();
        assertThat(carimbos.getFirst()).isAfterOrEqualTo(antes);
        assertThat(carimbos.get(1)).isEqualTo(carimbos.getLast()).isBeforeOrEqualTo(agoraBanco().toInstant());
        get(agenda.detalhe(), FIN, 404);
        assertThat(get(agenda.recibo().location(), FIN, 200).at("/data/status").asString()).isEqualTo("CONCLUIDO");
    }

    enum LeituraProtegida { LISTA, DETALHE, CARTEIRA_NOMINAL, CARTEIRA_FINANCEIRA, CARTEIRA_HTTP, DUPLICATAS_HTTP }

    @ParameterizedTest
    @EnumSource(LeituraProtegida.class)
    void optOutAguardaLeituraProtegidaEImpedeOProximoAcesso(LeituraProtegida consulta) throws Exception {
        var idOptIn = optInAprovado();
        var duplicata = escriturar(SAC, 0, "10.00");
        var evidencia = evidencia(duplicata);
        doReturn(Optional.of(evidencia)).when(catalogo).buscar(evidencia.duplicata());
        var agenda = concluirAgenda(idOptIn);
        var idCarteira = carteira(agenda.recibo()).path("idCarteira").asString();
        var caminhoCarteira = agenda.detalhe() + "/carteira/" + idCarteira;
        var caminhoDuplicata = caminhoDuplicata(caminhoCarteira, duplicata.iud());
        var financiador = new Financiador(FIN.id(), new Cnpj(FIN.cnpj()));
        var optOut = enviar("PATCH", RotasOptIn.OPT_OUT_FINANCIADOR.replace("{idOptIn}", idOptIn), FIN, null, 202);
        var pidLeitura = new CompletableFuture<Integer>();
        var liberarLeitura = new CountDownLatch(1);
        doAnswer(invocacao -> {
            if (!pidLeitura.isDone()) {
                pidLeitura.complete(jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single());
                assertThat(liberarLeitura.await(8, TimeUnit.SECONDS)).isTrue();
            }
            return invocacao.callRealMethod();
        }).when(AopTestUtils.<ConsultaCadastroSacador>getUltimateTargetObject(cadastro))
                .habilitado(SAC.id(), new Cnpj(SAC.cnpj()));

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var leitura = executor.submit(() -> {
                switch (consulta) {
                    case LISTA -> assertThat(get(AGENDAS, FIN, 200).at("/data/0/idAgenda").asString()).isEqualTo(agenda.id());
                    case DETALHE -> assertThat(get(agenda.detalhe(), FIN, 200).at("/data/carteiraRecebiveis").size()).isOne();
                    case CARTEIRA_NOMINAL -> {
                        var nominal = agendas.consultarCarteiraNominal(financiador, agenda.id(), idCarteira).orElseThrow();
                        assertThat(nominal.quantidadeDuplicatas()).isOne();
                        assertThat(nominal.valorNominalTotal()).isEqualTo(new BigDecimal("10.00"));
                    }
                    case CARTEIRA_FINANCEIRA -> {
                        var financeira = agendas.consultarCarteiraFinanceira(financiador, agenda.id(), idCarteira)
                                .orElseThrow();
                        assertThat(financeira.unidadesRepresentadas()).hasSize(1);
                        assertThat(financeira.totais().saldoRemanescente().itensDesconhecidos()).isOne();
                    }
                    case CARTEIRA_HTTP -> assertThat(get(caminhoCarteira, FIN, 200)
                            .at("/data/carteiraRecebiveis/detalhesCarteiraRecebiveis/quantidadeDuplicatas").asInt()).isOne();
                    case DUPLICATAS_HTTP -> assertThat(get(caminhoDuplicata, FIN, 200).path("data").size()).isOne();
                }
                return null;
            });
            try {
                int bloqueador = pidLeitura.get(5, TimeUnit.SECONDS);
                var revogacao = executor.submit(optIn::processarProximo);
                await().atMost(Duration.ofSeconds(4)).until(() -> jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                            WHERE datname = current_database() AND :pid = ANY(pg_blocking_pids(pid)))
                        """).param("pid", bloqueador).query(Boolean.class).single());
                assertThat(revogacao.isDone()).isFalse();
                liberarLeitura.countDown();
                leitura.get(5, TimeUnit.SECONDS);
                revogacao.get(5, TimeUnit.SECONDS);
            } finally {
                liberarLeitura.countDown();
            }
        }
        var processamentoOptOut = optOut.headers().firstValue("Location").orElseThrow();
        assertThat(get(processamentoOptOut, FIN, 200).at("/data/0/status").asString()).isEqualTo("4");
        assertThat(get(AGENDAS, FIN, 200).at("/meta/totalRegistros").asInt()).isZero();
        get(agenda.detalhe(), FIN, 404);
        get(caminhoCarteira, FIN, 404);
        get(caminhoDuplicata, FIN, 404);
        assertThat(get(agenda.recibo().location(), FIN, 200).at("/data/status").asString()).isEqualTo("CONCLUIDO");
        if (consulta == LeituraProtegida.CARTEIRA_NOMINAL) {
            assertThatThrownBy(() -> agendas.consultarCarteiraNominal(financiador, agenda.id(), idCarteira))
                    .isInstanceOfSatisfying(AcessoOptIn.class,
                            erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        }
        if (consulta == LeituraProtegida.CARTEIRA_FINANCEIRA) {
            assertThatThrownBy(() -> agendas.consultarCarteiraFinanceira(financiador, agenda.id(), idCarteira))
                    .isInstanceOfSatisfying(AcessoOptIn.class,
                            erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        }
    }

    @Test
    void leiturasHttpAguardamOptOutQueObteveOLockPrimeiro() throws Exception {
        var idOptIn = optInAprovado();
        var agenda = concluirAgenda(idOptIn);
        var caminho = caminhoCarteira(agenda);
        var detalhe = caminhoDuplicata(caminho, "00000000000000000001");
        enviar("PATCH", RotasOptIn.OPT_OUT_FINANCIADOR.replace("{idOptIn}", idOptIn), FIN, null, 202);
        var pidOptOut = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        RepositorioProcessamentoOptIn fila = AopTestUtils.getUltimateTargetObject(filaOptIn);
        doAnswer(chamada -> {
            var resultado = chamada.callRealMethod();
            pidOptOut.complete(jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single());
            assertThat(liberar.await(8, TimeUnit.SECONDS)).isTrue();
            return resultado;
        }).when(fila).concluir(any(), any(), any(), any());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var revogacao = executor.submit(optIn::processarProximo);
            try {
                var bloqueador = pidOptOut.get(5, TimeUnit.SECONDS);
                var resumo = executor.submit(() -> get(caminho, FIN, 404));
                var duplicatas = executor.submit(() -> get(detalhe, FIN, 404));
                await().atMost(Duration.ofSeconds(4)).until(() -> jdbc.sql("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE datname = current_database() AND :pid = ANY(pg_blocking_pids(pid))
                        """).param("pid", bloqueador).query(Long.class).single() == 2);
                liberar.countDown();
                assertThat(resumo.get(5, TimeUnit.SECONDS)).isEqualTo(duplicatas.get(5, TimeUnit.SECONDS));
                revogacao.get(5, TimeUnit.SECONDS);
            } finally {
                liberar.countDown();
            }
        }
        var nova = concluirAgenda(optInAprovado("AGENDA-HTTP-NOVA"));
        get(caminhoCarteira(nova), FIN, 200);
        get(caminho, FIN, 404);
        get(detalhe, FIN, 404);
    }

    @Test
    void consultaFotografiaFinanceiraComTotaisIntegraisEDadosCongelados() throws Exception {
        var a = escriturar(SAC, 0, "100.00");
        var b = escriturar(SAC, 1, "50.00", 0);
        var c = escriturar(SAC, 2, "25.00");
        var categoriaA = cadastrar(a, SituacaoPagamento.PARCIALMENTE_LIQUIDADA);
        var categoriaB = cadastrar(b, SituacaoPagamento.EM_ABERTO);
        cadastrar(c, SituacaoPagamento.EM_ABERTO);
        var efeitos = List.of(efeito(a, TipoEfeito.COMPROMETIMENTO, "20"), efeito(a, TipoEfeito.CONSTRICAO_JUDICIAL, "25"));
        cadastrarFinanceira(categoriaA, "70", "30", efeitos, "20", "35");
        cadastrarFinanceira(categoriaB, "50", "0", List.of(efeito(b, TipoEfeito.COMPROMETIMENTO, "10")), "10", "11");
        var agenda = concluirAgenda(optInAprovado());
        var caminho = caminhoCarteira(agenda);
        var resumo = get(caminho, FIN, 200);
        var totais = resumo.at("/data/carteiraRecebiveis/detalhesCarteiraRecebiveis");
        assertThat(totais.path("quantidadeDuplicatas").asInt()).isEqualTo(3);
        assertThat(totais.path("quantidadeUnidadesRepresentadas").asInt()).isEqualTo(2);
        assertThat(new BigDecimal(totais.path("valorNominalTotal").toString())).isEqualByComparingTo("175");
        conferirMedida(totais.path("medidasFinanceiras"), "saldoRemanescente", "DESCONHECIDO", null);
        conferirMedida(totais.path("medidasFinanceiras"), "principalComprometido", "DESCONHECIDO", null);
        conferirMedida(totais.path("medidasFinanceiras"), "principalSobEfeitos", "CONTRADITÓRIO", null);
        assertThat(totais.has("valorTotalDuplicatasLivres") || totais.has("quantidadeUDsemDuplicatas")).isFalse();
        assertThat(resumo.at("/meta/fotografiaFinanceira").asString()).isEqualTo("VERSIONADA");
        assertThat(resumo.at("/meta/referenciaRecebiveisEm").asString()).isEqualTo(RELOGIO.get().toString());
        assertThat(resumo.at("/meta/dataHoraConsulta").asString()).isEqualTo("2026-12-08T15:00:01Z");

        var caminhoItem = caminhoDuplicata(caminho, a.iud()) + "&dataVencimento=" + a.dados().dataVencimento();
        var detalhe = get(caminhoItem, FIN, 200);
        assertThat(detalhe.at("/meta/referenciaRecebiveisEm")).isEqualTo(resumo.at("/meta/referenciaRecebiveisEm"));
        assertThat(detalhe.at("/meta/totalRegistros").asInt()).isOne();
        assertThat(detalhe.at("/meta/totalPaginas").asInt()).isOne();
        assertThat(detalhe.at("/links/self").asString()).isEqualTo(uri(caminhoItem + "&pagina=1&tamanhoPagina=20").toString());
        assertThat(detalhe.at("/links/self")).isEqualTo(detalhe.at("/links/first")).isEqualTo(detalhe.at("/links/last"));
        assertThat(detalhe.path("links").has("prev") || detalhe.path("links").has("next")).isFalse();
        var item = detalhe.at("/data/0");
        assertThat(item.at("/duplicatas/informacoesEmissao/identificadorUnicoDuplicata").asString()).isEqualTo(a.iud())
                .matches("0[0-9]{19}");
        assertThat(new BigDecimal(item.at("/duplicatas/informacoesEmissao/valorFace").toString())).isEqualByComparingTo("100.00");
        assertThat(item.at("/identificacaoSacado/numeroDocumento").asString()).isEqualTo(DOCUMENTOS.getFirst());
        assertThat(item.at("/unidadeDuplicata/quantidadeDuplicatas").asInt()).isEqualTo(2);
        assertThat(new BigDecimal(item.at("/unidadeDuplicata/valorNominalTotal").toString())).isEqualByComparingTo("150");
        conferirMedida(item.at("/unidadeDuplicata/medidasFinanceiras"), "saldoRemanescente", "COMPROVADO", "120");
        conferirMedida(item.at("/unidadeDuplicata/medidasFinanceiras"), "principalComprometido", "COMPROVADO", "30");
        conferirMedida(item.at("/unidadeDuplicata/medidasFinanceiras"), "principalSobEfeitos", "CONTRADITÓRIO", null);
        conferirMedida(item.at("/duplicatas/medidasFinanceiras"), "principalPago", "COMPROVADO", "30");
        conferirMedida(item.at("/duplicatas/medidasFinanceiras"), "principalSobEfeitos", "COMPROVADO", "35");
        assertThat(item.path("duplicatas").has("informacoesLiquidacao")).isFalse();

        var alem = get(caminhoItem + "&pagina=2", FIN, 200);
        assertThat(alem.path("data").size()).isZero();
        assertThat(alem.at("/meta/totalRegistros").asInt()).isOne();
        assertThat(alem.at("/links/prev")).isEqualTo(detalhe.at("/links/self"));
        conferirSelecaoVazia(get(caminhoDuplicata(caminho, a.iud()) + "&dataVencimento=2026-12-31", FIN, 200));
        var iudAlheio = escriturar(FILIAL, 0, "20.00").iud();
        conferirSelecaoVazia(get(caminhoDuplicata(caminho, iudAlheio), FIN, 200));
        doReturn(Optional.empty()).when(catalogo).buscarFinanceira(categoriaA.duplicata());
        doReturn(Optional.empty()).when(catalogo).buscar(categoriaA.duplicata());
        assertThat(get(caminho, FIN, 200)).isEqualTo(resumo);
        assertThat(get(caminhoItem, FIN, 200)).isEqualTo(detalhe);
    }

    @Test
    void distingueLegadoInsuficienciaFinanceiraCorrupcaoEIndisponibilidade() throws Exception {
        var idOptIn = optInAprovado();
        var vazia = concluirAgenda(idOptIn);
        var caminhoVazio = caminhoCarteira(vazia);
        var medidaVazia = "/data/carteiraRecebiveis/detalhesCarteiraRecebiveis/medidasFinanceiras";
        conferirMedida(get(caminhoVazio, FIN, 200).at(medidaVazia), "saldoRemanescente", "COMPROVADO", "0");
        tornarLegada(vazia);
        var resumoLegado = get(caminhoVazio, FIN, 200);
        assertThat(resumoLegado.at("/meta/fotografiaFinanceira").asString()).isEqualTo("LEGADA");
        conferirMedida(resumoLegado.at(medidaVazia), "saldoRemanescente", "DESCONHECIDO", null);

        var a = escriturar(SAC, 0, "12.34");
        cadastrar(a, SituacaoPagamento.EM_ABERTO);
        var agenda = concluirAgenda(idOptIn);
        var caminho = caminhoCarteira(agenda);
        var detalhe = caminhoDuplicata(caminho, a.iud());
        assertThat(get(detalhe, FIN, 200).at("/meta/fotografiaFinanceira").asString()).isEqualTo("VERSIONADA");
        tornarLegada(agenda);
        var legado = get(detalhe, FIN, 200);
        assertThat(legado.at("/meta/fotografiaFinanceira").asString()).isEqualTo("LEGADA");
        conferirMedida(legado.at("/data/0/duplicatas/medidasFinanceiras"), "principalPago", "DESCONHECIDO", null);
        assertThat(new BigDecimal(legado.at("/data/0/duplicatas/informacoesEmissao/valorFace").toString()))
                .isEqualByComparingTo("12.34");

        atualizarAgenda(agenda, "versao_financeira = 1");
        assertThat(get(caminho, FIN, 500)).isEqualTo(get(detalhe, FIN, 500));
        atualizarAgenda(agenda, "versao_financeira = 99");
        assertThat(get(caminho, FIN, 500)).isEqualTo(get(detalhe, FIN, 500));
        RepositorioAgenda repositorio = AopTestUtils.getUltimateTargetObject(repositorioAgenda);
        doThrow(new TransientDataAccessResourceException("falha transitória controlada"))
                .when(repositorio).consultarRecorteFinanceiro(any());
        assertThat(get(caminho, FIN, 503)).isEqualTo(get(detalhe, FIN, 503));
    }

    @Test
    void validaFiltrosIdentidadesEAutorizacaoNasNovasRotas() throws Exception {
        var idOptIn = optInAprovado();
        var agenda = concluirAgenda(idOptIn);
        var caminho = caminhoCarteira(agenda);
        var detalhe = caminhoDuplicata(caminho, "00000000000000000001");
        for (var rota : List.of(caminho, detalhe)) {
            get(rota, null, 401);
            get(rota, SAC, 403);
            get(rota, OUTRO, 404);
        }
        get(caminho.replace(agenda.id(), "incorreto"), FIN, 400);
        get(caminho + "?pagina=1", FIN, 400);
        get(caminho + "/duplicatas", FIN, 400);
        get(caminhoDuplicata(caminho, "1"), FIN, 400);
        for (var filtro : List.of("pagina=0", "tamanhoPagina=101", "dataVencimento=2026-02-31",
                "documentoSacado=11444777000161", "manifestacaoSacado=ACEITE_SACADO", "statusDuplicata=LIVRE",
                "IdentificadorUnicoDuplicata=00000000000000000002", "pagina=1&pagina=2")) {
            get(detalhe + "&" + filtro, FIN, 400);
        }
        var outra = concluirAgenda(idOptIn);
        var outroCaminho = caminhoCarteira(outra);
        var incongruente = outroCaminho.replace(outra.id(), agenda.id());
        var erro = get(incongruente, FIN, 404);
        assertThat(get(caminhoDuplicata(incongruente, "00000000000000000001"), FIN, 404)).isEqualTo(erro);
        atualizarAgenda(agenda, "financiador_cnpj = '" + OUTRO.cnpj() + "'");
        assertThat(get(caminho, FIN, 404)).isEqualTo(erro);
        atualizarAgenda(agenda, "financiador_cnpj = '" + FIN.cnpj() + "', financiador_id = '" + OUTRO.id() + "'");
        assertThat(get(detalhe, FIN, 404)).isEqualTo(erro);
        RELOGIO.set(FIM_VIGENCIA);
        assertThat(get(outroCaminho, FIN, 404)).isEqualTo(erro);
        assertThat(get(caminhoDuplicata(outroCaminho, "00000000000000000001"), FIN, 404)).isEqualTo(erro);
    }

    @Test
    void revalidaVigenciaAntesDeEntregarAComposicao() throws Exception {
        var agenda = concluirAgenda(optInAprovado());
        var caminho = caminhoCarteira(agenda);
        var antesDoFim = FIM_VIGENCIA.minusNanos(1_000);
        RELOGIO.set(antesDoFim);
        RepositorioAgenda repositorio = AopTestUtils.getUltimateTargetObject(repositorioAgenda);
        doAnswer(chamada -> {
            var resultado = chamada.callRealMethod();
            RELOGIO.set(FIM_VIGENCIA);
            return resultado;
        }).when(repositorio).consultarRecorteFinanceiro(any());
        var erro = get(caminho, FIN, 404);
        RELOGIO.set(antesDoFim);
        assertThat(get(caminhoDuplicata(caminho, "00000000000000000001"), FIN, 404)).isEqualTo(erro);
        verify(repositorio, times(2)).consultarRecorteFinanceiro(any());
    }

    @Test
    void linksAbsolutosUsamOrigemLocalMesmoComCabecalhosExternos() throws Exception {
        var agenda = concluirAgenda(optInAprovado());
        var carteira = caminhoCarteira(agenda);
        for (var caminho : List.of(AGENDAS, agenda.detalhe(), carteira,
                caminhoDuplicata(carteira, "00000000000000000001"))) {
            try (var conexao = new Socket("localhost", porta)) {
                conexao.setSoTimeout(10_000);
                var pedido = String.join("\r\n",
                        "GET " + caminho + " HTTP/1.1",
                        "Host: host-do-cliente.invalid:9876",
                        "Forwarded: host=origem-forwarded.invalid;proto=https",
                        "X-Forwarded-Host: origem-x-forwarded.invalid",
                        "X-Forwarded-Proto: https",
                        "X-Forwarded-Port: 443",
                        "Authorization: Bearer " + FIN.token(),
                        "Connection: close", "", "");
                conexao.getOutputStream().write(pedido.getBytes(StandardCharsets.US_ASCII));
                var resposta = new String(conexao.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                var self = caminho.equals(carteira) ? caminho
                        : caminho + (caminho.contains("?") ? "&" : "?") + "pagina=1&tamanhoPagina=20";
                assertThat(resposta).startsWith("HTTP/1.1 200")
                        .contains("\"self\":\"" + uri(self) + "\"")
                        .doesNotContain(".invalid");
            }
        }
    }

    @Test
    void percorreOptInAgendaAutomaticaPaginacaoERevogacao() throws Exception {
        var idOptIn = optInAprovado();
        assertThat(idOptIn).matches(UUID_PUBLICO);
        var duplicata = escriturar(SAC, 0, "10.00");
        escriturar(FILIAL, 1, "20.00");
        var entradaNoCatalogo = new CountDownLatch(1);
        var liberarCatalogo = new CountDownLatch(1);
        var evidencia = evidencia(duplicata);
        doAnswer(chamada -> {
            entradaNoCatalogo.countDown();
            if (!liberarCatalogo.await(8, TimeUnit.SECONDS)) throw new IllegalStateException("Prazo do teste");
            return Optional.of(evidencia);
        }).when(catalogo).buscar(evidencia.duplicata());

        var recibo = solicitar(idOptIn, "");
        String idAgenda;
        try {
            assertThat(entradaNoCatalogo.await(8, TimeUnit.SECONDS)).isTrue();
            assertThat(get(recibo.location(), FIN, 200).at("/data/status").asString()).isEqualTo("PROCESSANDO");
            assertThat(get(recibo.location(), FIN, 200).path("data").has("idAgenda")).isFalse();
            var emProcessamento = item(recibo, FIN);
            assertThat(emProcessamento.path("status").asString()).isEqualTo("EM_PROCESSAMENTO");
            idAgenda = emProcessamento.path("idAgenda").asString();
            assertThat(get(AGENDAS + "/" + idAgenda, FIN, 404).path("status").asInt()).isEqualTo(404);
        } finally {
            liberarCatalogo.countDown();
        }
        aguardar(recibo, "CONCLUIDO");
        var disponivel = item(recibo, FIN);
        assertThat(disponivel.path("idAgenda").asString()).isEqualTo(idAgenda);
        assertThat(disponivel.path("status").asString()).isEqualTo("DISPONIVEL");
        assertThat(disponivel.path("registradoraOrigem").asString()).isEqualTo("B3");
        var caminhoDetalhe = AGENDAS + "/" + idAgenda;
        var detalhe = get(caminhoDetalhe, FIN, 200);
        var carteira = detalhe.at("/data/carteiraRecebiveis/0");
        assertThat(carteira.path("idCarteira").asString()).matches("[A-Za-z0-9_-]{20}");
        assertThat(carteira.path("qtdDuplicatas").asString()).isEqualTo("1");
        assertThat(carteira.at("/documentoSacador/numeroDocumento").asString()).isEqualTo(SAC.cnpj());
        assertThat(documentos(carteira)).containsExactly(DOCUMENTOS.getFirst());
        assertThat(carteira.has("valorTotalDuplicatas")).isFalse();
        assertThat(jdbc.sql("SELECT iud FROM escrituradora.item_agenda").query(String.class).single()).isEqualTo(duplicata.iud());
        assertThat(get(caminhoDetalhe + "?pagina=2", FIN, 200).at("/data/carteiraRecebiveis").size()).isZero();

        var segundo = solicitar(idOptIn, "");
        aguardar(segundo, "CONCLUIDO");
        assertThat(item(segundo, FIN).path("idAgenda").asString()).isNotEqualTo(idAgenda);
        var primeira = get(AGENDAS + "?tamanhoPagina=1", FIN, 200);
        var proxima = primeira.at("/links/next").asString();
        assertThat(proxima).isEqualTo(uri(AGENDAS + "?pagina=2&tamanhoPagina=1").toString());
        var segunda = get(proxima, FIN, 200);
        assertThat(primeira.at("/meta/totalRegistros").asInt()).isEqualTo(2);
        assertThat(primeira.at("/meta/totalPaginas").asInt()).isEqualTo(2);
        assertThat(primeira.at("/data/0/idAgenda").asString()).isNotEqualTo(segunda.at("/data/0/idAgenda").asString());
        assertThat(get(AGENDAS + "?pagina=3&tamanhoPagina=1", FIN, 200).path("data").size()).isZero();

        var ausente = get(AGENDAS + "/aaaaaaaaaaaaaaaaaaaa", FIN, 404);
        assertThat(get(caminhoDetalhe, OUTRO, 404)).isEqualTo(ausente);
        assertThat(get(recibo.location(), OUTRO, 404)).isEqualTo(get(AGENDAS + "/processamento/aaaaaaaaaaaaaaaaaaaa", FIN, 404));
        assertThat(get(AGENDAS, OUTRO, 200).at("/meta/totalRegistros").asInt()).isZero();
        optInHttp("PATCH", RotasOptIn.OPT_OUT_FINANCIADOR.replace("{idOptIn}", idOptIn), FIN, null);
        assertThat(get(recibo.location(), FIN, 200).at("/data/status").asString()).isEqualTo("CONCLUIDO");
        assertThat(get(caminhoDetalhe, FIN, 404)).isEqualTo(ausente);
        var aposRevogacao = get(proxima, FIN, 200);
        assertThat(aposRevogacao.path("data").size()).isZero();
        assertThat(aposRevogacao.at("/meta/totalRegistros").asInt()).isZero();
        assertThat(post(FIN, pedido(idOptIn, SAC.cnpj(), ""), 403).path("status").asInt()).isEqualTo(403);
    }

    @Test
    void distingueFotografiaVaziaRejeicaoEFalhaDefinitiva() throws Exception {
        var id = optInAprovado();
        var vazia = solicitar(id, "");
        aguardar(vazia, "CONCLUIDO");
        var carteira = carteira(vazia);
        assertThat(carteira.path("qtdDuplicatas").asString()).isEqualTo("0");
        assertThat(documentos(carteira)).isEmpty();
        assertThat(carteira.at("/documentoSacador/numeroDocumento").asString()).isEqualTo(SAC.cnpj());

        var semEvidencia = escriturar(SAC, 0, "10.00");
        var rejeitada = solicitar(id, "");
        aguardar(rejeitada, "ERRO");
        assertThat(estadoPersistido(rejeitada)).isEqualTo("REJEITADO");
        var referencia = evidencia(semEvidencia).duplicata();
        doThrow(new IllegalStateException("Falha de teste")).when(catalogo).buscar(referencia);
        var falhaDefinitiva = solicitar(id, "");
        aguardar(falhaDefinitiva, "ERRO");
        assertThat(estadoPersistido(falhaDefinitiva)).isEqualTo("FALHA_DEFINITIVA");
        assertThat(get(AGENDAS, FIN, 200).at("/meta/totalRegistros").asInt()).isEqualTo(1);
    }

    @Test
    void protegeAsQuatroRotasEValidaTitularidadeDoOptIn() throws Exception {
        var id = optInAprovado();
        var corpo = pedido(id, SAC.cnpj(), "");
        post(null, corpo, 401);
        for (var caminho : List.of(AGENDAS, AGENDAS + "/aaaaaaaaaaaaaaaaaaaa", AGENDAS + "/processamento/aaaaaaaaaaaaaaaaaaaa")) {
            get(caminho, null, 401);
            get(caminho, SAC, 403);
        }
        post(SAC, corpo, 403);
        var inexistente = post(FIN, pedido(UUID.randomUUID().toString(), SAC.cnpj(), ""), 404);
        assertThat(post(OUTRO, corpo, 404)).isEqualTo(inexistente);
        assertThat(post(FIN, pedido(id, FILIAL.cnpj(), ""), 404)).isEqualTo(inexistente);
        post(FIN, corpo.replace("\"idOptin\":\"" + id + "\",", ""), 400);
        post(FIN, pedido("x" + id, SAC.cnpj(), ""), 400);
        get(AGENDAS + "?pagina=0", FIN, 400);
        get(AGENDAS + "?pagina=1&pagina=2", FIN, 400);
        get(AGENDAS + "/processamento/curto", FIN, 400);
        assertThat(HTTP.send(HttpRequest.newBuilder(uri(AGENDAS)).header("Authorization", "Bearer " + FIN.token())
                .header("Accept", "text/plain").GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(406);
        assertThat(HTTP.send(HttpRequest.newBuilder(uri(AGENDAS)).header("Authorization", "Bearer " + FIN.token())
                .header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(415);
        assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.processamento_agenda").query(Long.class).single()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "vencimento,2026-12-16,,12", "vencimento,,2026-12-16,01", "vencimento,2026-12-15,2026-12-16,01",
        "vencimento,,,012", "vencimento,2026-12-16,2026-12-16,1", "vencimento,2026-12-17,2026-12-16,INV",
        "valor,20.00,,12", "valor,,20.00,01", "valor,10.00,20.00,01", "valor,,,012",
        "valor,20.00,20.00,1", "valor,30.00,20.00,INV"
    })
    void aplicaLimitesOpcionaisInclusivosNaFotografia(String filtro, String inicio, String fim, String esperados) throws Exception {
        var id = optInAprovado();
        var parametros = filtro(filtro, inicio, fim);
        if ("INV".equals(esperados)) {
            post(FIN, pedido(id, SAC.cnpj(), parametros), 400);
            return;
        }
        for (int indice = 0; indice < DOCUMENTOS.size(); indice++) {
            var evidencia = evidencia(escriturar(SAC, indice, Integer.toString((indice + 1) * 10)));
            doReturn(Optional.of(evidencia)).when(catalogo).buscar(evidencia.duplicata());
        }
        var recibo = solicitar(id, parametros);
        aguardar(recibo, "CONCLUIDO");
        var carteira = carteira(recibo);
        assertThat(carteira.path("qtdDuplicatas").asString()).isEqualTo(Integer.toString(esperados.length()));
        assertThat(documentos(carteira)).containsExactlyInAnyOrderElementsOf(
                esperados.chars().mapToObj(indice -> DOCUMENTOS.get(indice - '0')).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"faixaValorDuplicatas\":{\"valorMinimoDuplicata\":\"10.00\"}",
        "\"faixaValorDuplicatas\":{\"valorMaximoDuplicata\":10.000000000000000001}",
        "\"faixaValorDuplicatas\":{\"valorMaximoDuplicata\":-0.01}",
        "\"periodoVencimentoDuplicatas\":{\"dataInicialVencimento\":\"2026-02-31\"}",
        "\"periodoVencimentoDuplicatas\":{\"dataInicialVencimento\":null}",
        "\"periodoEmissaoDuplicatas\":{}"
    })
    void rejeitaValoresInvalidosOuFiltrosForaDoSubconjunto(String parametro) throws Exception {
        post(FIN, pedido(UUID.randomUUID().toString(), SAC.cnpj(), ",\"parametrosConsulta\":{" + parametro + "}"), 400);
    }

    @Test
    void publicaOpenApiComAsRotasOUuidEOsLimitesIndependentes() throws Exception {
        var api = JSON.readTree(HTTP.send(HttpRequest.newBuilder(uri("/v3/api-docs")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body());
        var paths = api.path("paths");
        var post = paths.path(AGENDAS).path("post");
        assertThat(post.at("/security/0").has("BearerLocal")).isTrue();
        assertThat(post.at("/responses/202/headers").has("Location")).isTrue();
        assertThat(post.at("/responses/415").isObject()).isTrue();
        for (var caminho : List.of(AGENDAS, RotasAgenda.ACOMPANHAMENTO, RotasAgenda.DETALHE,
                RotasAgenda.CARTEIRA, RotasAgenda.DUPLICATAS_CARTEIRA)) {
            var get = paths.path(caminho).path("get");
            assertThat(get.at("/security/0").has("BearerLocal")).isTrue();
            assertThat(get.at("/responses/200/content/application~1json/schema").isObject()).isTrue();
        }
        var schemas = api.at("/components/schemas");
        var entrada = schemas.path("EntradaAgenda");
        assertThat(entrada.path("required").toString()).contains("\"idOptin\"");
        assertThat(entrada.at("/properties/idOptin/format").asString()).isEqualTo("uuid");
        assertThat(entrada.at("/properties/idOptin/pattern").asString()).isEqualTo(UUID_PUBLICO);
        assertThat(entrada.at("/properties/idOptin/maxLength").asInt()).isEqualTo(36);
        assertThat(schemas.path("PeriodoVencimentoAgenda").path("required").size()).isZero();
        assertThat(schemas.path("FaixaValorAgenda").path("required").size()).isZero();
        assertThat(schemas.at("/FaixaValorAgenda/description").asString()).startsWith("Valor de face em reais, com precisão de centavos.");
        assertThat(schemas.at("/FaixaValorAgenda/properties/valorMinimoDuplicata/type").asString()).isEqualTo("number");
        assertThat(schemas.at("/DadosProcessamentoAgenda/properties/status/enum").toString()).contains(
                "\"PROCESSANDO\"", "\"CONCLUIDO\"", "\"ERRO\"");
        var consulta = paths.path(RotasAgenda.DUPLICATAS_CARTEIRA).path("get");
        var parametroIud = consulta.path("parameters").values().stream()
                .filter(parametro -> "IdentificadorUnicoDuplicata".equals(parametro.path("name").asString()))
                .findFirst().orElseThrow();
        assertThat(parametroIud.path("required").asBoolean()).isTrue();
        assertThat(parametroIud.at("/schema/pattern").asString()).isEqualTo("[0-9]{20}");
        assertThat(schemas.at("/ConsultaDuplicatasCarteira/properties/data/maxItems").asInt()).isOne();
        for (var meta : List.of("MetaCarteira", "MetaDuplicatasCarteira")) {
            assertThat(schemas.path(meta).path("required").toString())
                    .contains("\"referenciaRecebiveisEm\"", "\"dataHoraConsulta\"", "\"fotografiaFinanceira\"");
        }
        var variantes = schemas.at("/MedidaCarteira/oneOf");
        assertThat(variantes.size()).isEqualTo(3);
        assertThat(variantes.toString()).contains("/MedidaComprovada", "/MedidaDesconhecida", "/MedidaContraditoria");
        assertThat(schemas.at("/MedidaComprovada/required").toString()).contains("\"estado\"", "\"valor\"");
        assertThat(schemas.at("/MedidaComprovada/properties/valor/type").asString()).isEqualTo("number");
        for (var semValor : List.of("MedidaDesconhecida", "MedidaContraditoria")) {
            var adicionais = schemas.path(semValor).path("additionalProperties");
            assertThat(adicionais.isBoolean()).isTrue();
            assertThat(adicionais.asBoolean()).isFalse();
            assertThat(schemas.path(semValor).path("properties").has("valor")).isFalse();
        }
        assertThat(schemas.at("/MedidaComprovada/properties/estado/enum").toString()).isEqualTo("[\"COMPROVADO\"]");
        assertThat(schemas.at("/MedidaDesconhecida/properties/estado/enum").toString()).isEqualTo("[\"DESCONHECIDO\"]");
        assertThat(schemas.at("/MedidaContraditoria/properties/estado/enum").toString()).isEqualTo("[\"CONTRADITÓRIO\"]");
    }

    private String optInAprovado() throws Exception {
        return optInAprovado("AGENDA-HTTP");
    }

    private OptIn optInVigenteNoBanco() {
        var agora = agoraBanco().toInstant();
        var informado = agora.minusSeconds(120);
        var financiador = new Financiador(FIN.id(), new Cnpj(FIN.cnpj()));
        var sacador = new DadosOptIn.Sacador(SAC.id(), new Cnpj(SAC.cnpj()));
        var parametros = new ParametrosOptIn(ParametrosOptIn.Abrangencia.AGENDA_ATIVA,
                informado, agora.plus(Duration.ofDays(1)));
        var dataAutorizacao = LocalDate.ofInstant(informado, ZoneOffset.UTC);
        var dados = new DadosOptIn(financiador, sacador, "AGENDA-TEMPO-POSTGRESQL", dataAutorizacao, parametros);
        var anuencia = new AnuenciaOptIn(financiador, sacador, dados.codigoAutorizacao(), dataAutorizacao, parametros);
        var concessao = OptIn.informar(UUID.randomUUID(), financiador, dados, Optional.of(anuencia),
                informado, informado.plus(Duration.ofHours(24)));
        concessao.vincularIdentificadorExterno(UUID.randomUUID().toString());
        var manifestacao = informado.plusSeconds(1);
        concessao.aprovar(sacador, manifestacao, manifestacao);
        optIns.incluir(concessao);
        return concessao;
    }

    private OffsetDateTime agoraBanco() {
        return jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single();
    }

    private String optInAprovado(String codigo) throws Exception {
        var id = optInHttp("POST", RotasOptIn.INFORME, FIN, """
                {"data":{"dadosInteressado":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},
                    "codigoAutorizacao":"%s","dataAutorizacao":"2026-12-07","parametrosOptIn":{
                        "dadosSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s","indicadorCnpjBase":"N"},
                        "abrangenciaAgenda":"ATIVA","frequenciaAgenda":"SEM_RECORRENCIA",
                        "vigenciaOptin":{"dataInicioVigencia":"2026-12-08","dataFimVigencia":"2026-12-10"}}}}
                """.formatted(FIN.cnpj(), codigo, SAC.cnpj())).path("idUnicosolicitacao").asString();
        optInHttp("PATCH", RotasOptIn.ACEITE.replace("{idOptIn}", id), SAC, "{\"data\":{\"aceiteRecusaOptin\":\"ACEITAR\"}}");
        return id;
    }

    private JsonNode optInHttp(String metodo, String caminho, Ator ator, String corpo) throws Exception {
        var resposta = enviar(metodo, caminho, ator, corpo, 202);
        optIn.processarProximo();
        var resultado = get(resposta.headers().firstValue("Location").orElseThrow(), ator, 200).at("/data/0");
        assertThat(resultado.path("status").asString()).isEqualTo("4");
        return resultado;
    }

    private Duplicata escriturar(Ator ator, int indice, String valor) {
        return escriturar(ator, indice, valor, indice);
    }

    private Duplicata escriturar(Ator ator, int indice, String valor, int unidade) {
        var modelo = ExemploEscrituracao.dados();
        var sacado = new DadosEscrituracao.Sacado(DOCUMENTOS.get(unidade), "Sacado de teste", modelo.sacado().domicilio());
        var numero = "AGENDA-HTTP-" + indice;
        var face = new BigDecimal(valor).setScale(2);
        var dados = new DadosEscrituracao(sacado, modelo.tipoDuplicata(), numero, numero, 1, LocalDate.of(2026, 12, 7),
                LocalDate.of(2026, 12, 15).plusDays(unidade), face, face, modelo.documentoFiscal());
        var sacador = sacadores.findById(ator.id()).orElseThrow();
        var pedido = escrituracao.receber(sacador.fotografia(), new ChaveIdempotencia(numero), dados);
        return duplicatas.saveAndFlush(Duplicata.escriturar(pedido, AGORA.minusSeconds(1)));
    }

    private EvidenciaDisponibilidade evidencia(Duplicata duplicata) {
        var referencia = new ReferenciaDuplicata("SIGNATARIA_LOCAL", duplicata.id(), duplicata.sacadorId(), duplicata.sacadorCnpj());
        return new EvidenciaDisponibilidade(referencia, catalogo.fonte(), duplicata.escrituradaEm(), AGORA.plusSeconds(60),
                SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO, Comprometimento.DESCONHECIDO,
                Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO);
    }

    private EvidenciaDisponibilidade cadastrar(Duplicata duplicata, SituacaoPagamento pagamento) {
        var base = evidencia(duplicata);
        var fato = new EvidenciaDisponibilidade(base.duplicata(), base.fonte(), base.referenciaEm(), base.validaAte(),
                base.situacao(), pagamento, base.comprometimento(), base.bloqueioSacador(), base.bloqueioJudicial());
        doReturn(Optional.of(fato)).when(catalogo).buscar(fato.duplicata());
        return fato;
    }

    private void cadastrarFinanceira(EvidenciaDisponibilidade categoria, String saldo, String pago, List<Efeito> efeitos,
            String comprometido, String conjunto) {
        var declaracao = new Declaracao("evidencia-http", categoria.referenciaEm(), categoria.validaAte(), categoria.situacao(),
                categoria.pagamento(), principal(saldo), new Valor("BRL", Base.PRINCIPAL_PAGO, new BigDecimal(pago)),
                efeitos, new Consolidado(Cobertura.COMPLETA, principal(comprometido)),
                new Consolidado(Cobertura.COMPLETA, principal(conjunto)));
        doReturn(Optional.of(new EvidenciaFinanceira(categoria.duplicata(), categoria.fonte(), declaracao)))
                .when(catalogo).buscarFinanceira(categoria.duplicata());
    }

    private static Efeito efeito(Duplicata duplicata, TipoEfeito tipo, String valor) {
        var alvo = new Alvo(Escopo.DUPLICATA, duplicata.id(), duplicata.sacadorCnpj().valor(), null, null);
        var alocacao = new Alocacao(duplicata.id(), duplicata.escrituradaEm(), AGORA.plusSeconds(60), principal(valor));
        return new Efeito(duplicata.iud() + "-" + tipo.name(), tipo, alvo, duplicata.escrituradaEm(),
                AGORA.plusSeconds(60), principal(valor), alocacao);
    }

    private static Valor principal(String quantia) {
        return new Valor("BRL", Base.PRINCIPAL_REMANESCENTE, new BigDecimal(quantia));
    }

    private static void conferirMedida(JsonNode medidas, String campo, String estado, String valor) {
        var medida = medidas.path(campo);
        assertThat(medida.path("estado").asString()).isEqualTo(estado);
        if (valor == null) {
            assertThat(medida.has("valor")).isFalse();
        } else {
            assertThat(medida.path("valor").isNumber()).isTrue();
            assertThat(new BigDecimal(medida.path("valor").toString())).isEqualByComparingTo(valor);
        }
    }

    private static void conferirSelecaoVazia(JsonNode resposta) {
        assertThat(resposta.path("data").size()).isZero();
        assertThat(resposta.at("/meta/totalRegistros").asInt()).isZero();
        assertThat(resposta.at("/meta/totalPaginas").asInt()).isZero();
        assertThat(resposta.path("links").size()).isOne();
        assertThat(resposta.path("links").has("self")).isTrue();
    }

    private String caminhoCarteira(AgendaCapturada agenda) throws Exception {
        return agenda.detalhe() + "/carteira/" + carteira(agenda.recibo()).path("idCarteira").asString();
    }

    private static String caminhoDuplicata(String carteira, String iud) {
        return carteira + "/duplicatas?IdentificadorUnicoDuplicata=" + iud;
    }

    private void atualizarAgenda(AgendaCapturada agenda, String alteracao) {
        assertThat(jdbc.sql("UPDATE escrituradora.processamento_agenda SET " + alteracao + " WHERE referencia_agenda = :id")
                .param("id", agenda.id()).update()).isOne();
    }

    private void tornarLegada(AgendaCapturada agenda) {
        jdbc.sql("""
                UPDATE escrituradora.item_agenda SET evidencia_financeira = NULL
                WHERE processamento_id = (SELECT id FROM escrituradora.processamento_agenda WHERE referencia_agenda = :id)
                """).param("id", agenda.id()).update();
        atualizarAgenda(agenda, "versao_financeira = NULL");
    }

    private static String filtro(String filtro, String inicio, String fim) {
        var vencimento = "vencimento".equals(filtro);
        var propriedades = new ArrayList<String>();
        if (inicio != null) propriedades.add(vencimento ? "\"dataInicialVencimento\":\"" + inicio + "\"" : "\"valorMinimoDuplicata\":" + inicio);
        if (fim != null) propriedades.add(vencimento ? "\"dataFinalVencimento\":\"" + fim + "\"" : "\"valorMaximoDuplicata\":" + fim);
        var nome = vencimento ? "periodoVencimentoDuplicatas" : "faixaValorDuplicatas";
        return ",\"parametrosConsulta\":{\"" + nome + "\":{" + String.join(",", propriedades) + "}}";
    }

    private static String pedido(String id, String sacador, String parametros) {
        return """
                {"data":{"idOptin":"%s","aceiteTermosCondicoes":"S","nomeAgenda":"Agenda de teste",
                    "abrangenciaAgenda":"DUPLICATAS_ATIVAS","identificacaoSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"}%s}}
                """.formatted(id, sacador, parametros);
    }

    private JsonNode carteira(Recibo recibo) throws Exception {
        var idAgenda = item(recibo, FIN).path("idAgenda").asString();
        return get(AGENDAS + "/" + idAgenda, FIN, 200).at("/data/carteiraRecebiveis/0");
    }

    private AgendaCapturada concluirAgenda(String idOptIn) throws Exception {
        RELOGIO.updateAndGet(agora -> agora.plusSeconds(1));
        var recibo = solicitar(idOptIn, "");
        aguardar(recibo, "CONCLUIDO");
        return new AgendaCapturada(recibo, item(recibo, FIN).path("idAgenda").asString());
    }

    private static List<String> documentos(JsonNode carteira) {
        var documentos = new ArrayList<String>();
        carteira.path("documentosSacado").forEach(documento -> documentos.add(documento.path("numeroDocumento").asString()));
        return documentos;
    }

    private JsonNode item(Recibo recibo, Ator ator) throws Exception {
        for (var item : get(AGENDAS, ator, 200).path("data")) {
            if (recibo.id().equals(item.path("idProcessamento").asString())) return item;
        }
        throw new AssertionError("Agenda ausente na lista");
    }

    private String estadoPersistido(Recibo recibo) {
        return jdbc.sql("SELECT estado FROM escrituradora.processamento_agenda WHERE referencia_processamento = :referencia")
                .param("referencia", recibo.id()).query(String.class).single();
    }

    private Recibo solicitar(String id, String parametros) throws Exception {
        var resposta = enviar("POST", AGENDAS, FIN, pedido(id, SAC.cnpj(), parametros), 202);
        var idProcesso = JSON.readTree(resposta.body()).at("/data/idProcessamento").asString();
        assertThat(idProcesso).matches("[A-Za-z0-9_-]{20}");
        var location = resposta.headers().firstValue("Location").orElseThrow();
        assertThat(location).isEqualTo(AGENDAS + "/processamento/" + idProcesso);
        return new Recibo(idProcesso, location);
    }

    private void aguardar(Recibo recibo, String esperado) throws Exception {
        var prazo = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        do {
            var dados = get(recibo.location(), FIN, 200).path("data");
            assertThat(dados.path("idProcessamento").asString()).isEqualTo(recibo.id());
            assertThat(dados.has("diagnostico") || dados.has("idAgenda")).isFalse();
            var estado = dados.path("status").asString();
            if (!"PROCESSANDO".equals(estado)) {
                assertThat(estado).isEqualTo(esperado);
                return;
            }
            Thread.sleep(Duration.ofMillis(40));
        } while (System.nanoTime() < prazo);
        throw new AssertionError("Processamento não chegou ao estado " + esperado);
    }

    private JsonNode get(String caminho, Ator ator, int status) throws Exception {
        return JSON.readTree(enviar("GET", caminho, ator, null, status).body());
    }

    private JsonNode post(Ator ator, String corpo, int status) throws Exception {
        return JSON.readTree(enviar("POST", AGENDAS, ator, corpo, status).body());
    }

    private HttpResponse<String> enviar(String metodo, String caminho, Ator ator, String corpo, int status) throws Exception {
        var pedido = HttpRequest.newBuilder(uri(caminho)).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/problem+json, application/json;q=0.5")
                .method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(corpo));
        if (ator != null) pedido.header("Authorization", "Bearer " + ator.token());
        if (corpo != null) pedido.header("Content-Type", "application/json");
        var resposta = HTTP.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(resposta.statusCode()).as("%s %s: %s", metodo, caminho, resposta.body()).isEqualTo(status);
        assertThat(resposta.headers().firstValue("Content-Type").orElseThrow())
                .startsWith(status < 400 ? "application/json" : "application/problem+json");
        assertThat(resposta.headers().firstValue("Cache-Control")).contains("no-store");
        return resposta;
    }

    private URI uri(String caminho) {
        return URI.create("http://localhost:" + porta).resolve(caminho);
    }

    private static void token(DynamicPropertyRegistry registro, int indice, Ator ator, String papel) {
        var prefixo = "signataria.autenticacao-local.tokens[" + indice + "].";
        registro.add(prefixo + "sha256", () -> {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ator.token().getBytes(StandardCharsets.US_ASCII)));
            } catch (NoSuchAlgorithmException falha) {
                throw new AssertionError(falha);
            }
        });
        registro.add(prefixo + papel + "-id", ator.id()::toString);
        if ("financiador".equals(papel)) registro.add(prefixo + "financiador-cnpj", ator::cnpj);
    }

    private record Ator(String token, UUID id, String cnpj) { }
    private record Recibo(String id, String location) { }
    private record AgendaCapturada(Recibo recibo, String id) {
        String detalhe() { return AGENDAS + "/" + id; }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Configuracao {
        @Bean
        @Primary
        FonteTempoOperacional tempoControlavel(Clock relogio,
                @Qualifier("fonteTempoPostgresql") FonteTempoOperacional postgresql) {
            return () -> TEMPO_POSTGRESQL.get() ? postgresql.agora() : relogio.instant();
        }

        @Bean
        @Primary
        Clock relogioAgenda() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instant(), zona); }
                @Override public Instant instant() { return RELOGIO.get(); }
            };
        }
    }
}
