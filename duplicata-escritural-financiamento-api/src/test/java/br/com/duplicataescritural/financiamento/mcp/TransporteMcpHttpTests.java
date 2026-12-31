package br.com.duplicataescritural.financiamento.mcp;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import br.com.duplicataescritural.agente.ClienteMcpFinanciamento;
import br.com.duplicataescritural.agente.ConfiguracaoOllama;
import br.com.duplicataescritural.agente.JornadaSimulacao;
import br.com.duplicataescritural.agente.SessaoAgenteFixture;
import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import com.nimbusds.jose.JOSEException;
import com.sun.management.OperatingSystemMXBean;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.opentelemetry.api.trace.Span;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ENDPOINT;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ESCOPO;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ESCOPO_PLANEJAMENTO;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.METADADOS;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.planejamento.aplicacao.PlanejamentoFixture.configurarPainel;
import static br.com.duplicataescritural.financiamento.planejamento.aplicacao.PlanejamentoFixture.configurarPainelComInelegivel;
import static br.com.duplicataescritural.financiamento.planejamento.aplicacao.PlanejamentoFixture.iudsPainel;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TransporteMcpHttpTests {
    private static final String EMISSOR = IdentidadeMcpFixture.EMISSOR;
    private static final String SENHA_FIXTURE = "somente-teste";
    private static final String SUJEITO = "financiador-fixture";
    private static final String CNPJ_FINANCIADOR = "12345678000195";
    private static final String CNPJ_SACADOR = "AB12CD34000190";
    private static final String CNPJ_SACADO = "12345678001299";
    private static final String RECIBO = "r".repeat(20);
    private static final String IUD = "0".repeat(19) + "1";
    private static final String OUTRO_IUD = "0".repeat(19) + "2";
    private static final String RESUMO_SIMULAR = "Quanto recebo ao antecipar as Duplicatas indicadas?";
    private static final String RESUMO_PLANEJAR = "Quais Duplicatas devo antecipar para receber ao menos R$ 380 líquidos?";
    private static final String PEDIDO_SIMULAR = RESUMO_SIMULAR + " Agenda agenda-fixture, IUD " + IUD
            + ", taxa de 2% ao mês, IOF do regime geral PJ e tarifa de R$ 10.";
    private static final String PEDIDO_PLANEJAR = RESUMO_PLANEJAR + " Agenda agenda-fixture, IUDs "
            + String.join(", ", iudsPainel()) + ", taxa de 0% ao mês, IOF do regime geral PJ, tarifa de R$ 10,"
            + " concentração máxima de 60% por Sacado e vencimento máximo individual de 30 dias corridos.";
    private static final String PEDIDO_AMBIGUO = "Quero antecipar duplicatas.";
    private static final String PEDIDO_BLOQUEADO = PEDIDO_SIMULAR.replace("agenda-fixture", "agenda-alheia");
    private static final String PEDIDO_RETOMAR = "Altere a taxa mensal para 1%.";
    private static final String PEDIDO_OUTRO_RECORTE = "Troque o IUD da simulação.";
    private static final Instant REFERENCIA = Instant.parse("2026-01-10T15:00:00Z");
    private static final Paginacao PRIMEIRA_PAGINA = new Paginacao(1, 25);
    private static final String INICIALIZAR = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
            "capabilities":{},"clientInfo":{"name":"fixture","version":"1"}}}
            """;
    private static final String INICIALIZADO = """
            {"jsonrpc":"2.0","method":"notifications/initialized"}
            """;
    private static final String PING = """
            {"jsonrpc":"2.0","id":2,"method":"ping"}
            """;

    private final JsonMapper json = new JsonMapper();
    private ConfigurableApplicationContext contexto;
    private IdentidadeMcpFixture identidade;
    private HttpClient http;
    private GatewayRde rde;
    private int porta;
    private String origem;
    private String recurso;
    private String token;

    @BeforeAll
    void iniciar(@TempDir Path diretorio) throws Exception {
        identidade = new IdentidadeMcpFixture(diretorio);
        porta = identidade.porta;
        origem = identidade.origem;
        recurso = identidade.recurso;
        http = HttpClient.newBuilder().sslContext(identidade.tls).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
        iniciarBanco("agenda-fixture");
        token = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO);
    }

    private void iniciarBanco(String agendaVinculada) {
        var vinculo = "financiamento.mcp.financiadores[0]";
        var outroVinculo = "financiamento.mcp.financiadores[1]";
        contexto = new SpringApplicationBuilder(FinanciamentoApplication.class, FixtureRde.class)
                .profiles("local", "monitoramento")
                .initializers(ctx -> ctx.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("mcp-tls", identidade.propriedades())))
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("mcp-fixture",
                        Map.ofEntries(
                                Map.entry("financiamento.signataria.cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(vinculo + ".sujeito", SUJEITO),
                                Map.entry(vinculo + ".cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(vinculo + ".agendas[0].referencia", agendaVinculada),
                                Map.entry(vinculo + ".agendas[0].cnpj-sacador", CNPJ_SACADOR),
                                Map.entry(vinculo + ".agendas[0].id-processamento", RECIBO),
                                Map.entry(outroVinculo + ".sujeito", "outro-financiador-fixture"),
                                Map.entry(outroVinculo + ".cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(outroVinculo + ".agendas[0].referencia", "agenda-alheia"),
                                Map.entry(outroVinculo + ".agendas[0].cnpj-sacador", "AB12CD34000290"),
                                Map.entry(outroVinculo + ".agendas[0].id-processamento", "t".repeat(20)),
                                Map.entry("SIGNATARIA_TOKEN", "a".repeat(43)),
                                Map.entry("FINANCIAMENTO_METRICAS_USUARIO", "metricas-fixture"),
                                Map.entry("FINANCIAMENTO_METRICAS_SENHA_HASH",
                                        new BCryptPasswordEncoder(10).encode(SENHA_FIXTURE))))))
                .run("--spring.config.import=classpath:agente-financiamento.yml",
                        "--logging.level.io.modelcontextprotocol.spec=DEBUG");
        rde = contexto.getBean("gatewayRdeFixture", GatewayRde.class);
    }

    @BeforeEach
    void prepararGatewaySimulado() {
        reset(rde);
    }

    @ParameterizedTest(name = "tarifa {0}")
    @NullSource
    @ValueSource(strings = "0.00")
    void executaUmaSimulacaoSomenteDepoisDaConfirmacao(String tarifa) {
        fotografiaAutorizada();
        var proposta = argumentos("agenda-fixture").put("tarifa", tarifa);
        var pedido = tarifa == null ? "Simule com tarifa desconhecida" : "Simule com tarifa zero";
        var resultado = json.readTree(jornadaComProposta("simular_desconto_duplicatas", proposta.toString())
                .executar(pedido, URI.create(recurso), token, identidade.tls, premissas -> {
                    verifyNoInteractions(rde);
                    assertThat(json.readTree(premissas)).isEqualTo(proposta);
                    return true;
                }));
        assertThat(resultado.path("estado").asString()).isEqualTo("CALCULADA");
        assertThat(resultado.path("desconto").path("taxaDescontoMensal").asString())
                .isEqualTo("0.020000000000000000000000000001");
        var custos = resultado.path("custos");
        if (tarifa == null) {
            assertThat(custos.has("valorLiquidoEstimado")).isFalse();
            assertThat(custos.path("motivosSemLiquido").path(0).asString()).isEqualTo("TARIFA_DESCONHECIDA");
        } else {
            assertThat(custos.path("tarifa").asString()).isEqualTo("0.00");
            assertThat(custos.path("valorLiquidoEstimado").asString())
                    .isEqualTo(custos.path("valorAposIofAntesDeTarifa").asString());
        }
        verify(rde, times(1)).listarAgendas(PRIMEIRA_PAGINA);
        verify(rde, times(1)).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
    }

    @Test
    void recusaPropostaInvalidaEConfirmacaoNegadaAntesDoRde() {
        var proposta = argumentos("agenda-fixture");
        assertThatThrownBy(() -> jornadaComProposta("outra_tool", proposta.toString())
                .executar("Simule", URI.create(recurso), token, identidade.tls, premissas -> true))
                .hasMessage("PROPOSTA_INVALIDA");
        assertThatThrownBy(() -> jornadaComProposta("simular_desconto_duplicatas", proposta.toString())
                .executar("Simule", URI.create(recurso), token, identidade.tls, premissas -> false))
                .hasMessage("CANCELADA");
        proposta.remove("tarifa");
        assertThatThrownBy(() -> jornadaComProposta("simular_desconto_duplicatas", proposta.toString())
                .executar("Simule", URI.create(recurso), token, identidade.tls, premissas -> {
                    throw new AssertionError("Não deve pedir confirmação com premissas ausentes.");
                })).hasMessage("ARGUMENTOS_INVALIDOS");
        verifyNoInteractions(rde);
    }

    @Test
    void correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao(@TempDir Path destino) throws Exception {
        fotografiaAutorizada();
        var agendas = rde.listarAgendas(PRIMEIRA_PAGINA);
        clearInvocations(rde);
        var traceBanco = new AtomicReference<String>();
        when(rde.listarAgendas(PRIMEIRA_PAGINA)).thenAnswer(chamada -> {
            traceBanco.set(Span.current().getSpanContext().getTraceId());
            return agendas;
        });
        var proposta = argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02").toString();
        var propostaSemTarifa = argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02")
                .putNull("tarifa").toString();
        var modelo = mock(ChatModel.class);
        when(modelo.call(any(Prompt.class))).thenReturn(SessaoAgenteFixture.proposta(proposta),
                SessaoAgenteFixture.proposta(propostaSemTarifa), new ChatResponse(List.of()),
                SessaoAgenteFixture.proposta(argumentos("agenda-fixture").put("tarifa", 42).toString()),
                new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(
                        new AssistantMessage.ToolCall("fixture", "function", "outra_tool", proposta))).build()))));
        var recursoMcp = URI.create(recurso);
        var evidencia = new ArrayList<String>();
        SessaoAgenteFixture.comTelemetria(destino, modelo, jornada -> {
            var resultado = jornada.executar("Pedido fictício sigiloso", recursoMcp, token, identidade.tls, p -> {
                assertThat(json.readTree(p)).isEqualTo(json.readTree(proposta));
                verifyNoInteractions(rde);
                evidencia.add("Premissas aceitas pela confirmação simulada\n" + json.readTree(p).toPrettyString());
                return true;
            });
            var estado = json.readTree(resultado).path("estado").asString();
            assertThat(estado).isEqualTo("CALCULADA");
            evidencia.add("Resultado: " + estado);
            assertThatThrownBy(() -> jornada.executar("Simule para a Agenda e IUD informados, com tarifa desconhecida.",
                    recursoMcp, token, identidade.tls, p -> {
                        var premissas = json.readTree(p);
                        var taxa = premissas.path("taxaDescontoMensal").asString();
                        assertThat(taxa).isEqualTo("0.02");
                        assertThat(premissas.path("tarifa").isNull()).isTrue();
                        evidencia.add("Taxa ausente do pedido, proposta para revisão: " + taxa);
                        return false;
                    })).isInstanceOfSatisfying(RuntimeException.class, falha -> {
                        assertThat(falha).hasMessage("CANCELADA");
                        evidencia.add("Confirmação negada: " + falha.getMessage());
                    });
            assertThatThrownBy(() -> jornada.executar("Sem taxa", recursoMcp, token, identidade.tls, p -> {
                throw new AssertionError("Abstenção n?o deve pedir confirmação.");
            })).isInstanceOfSatisfying(RuntimeException.class, falha -> {
                assertThat(falha).hasMessage("PROPOSTA_INVALIDA");
                evidencia.add("Sem proposta, sem confirmação: " + falha.getMessage());
            });
            assertThatThrownBy(() -> jornada.executar("Proposta fora do schema", recursoMcp, token, identidade.tls, p -> {
                throw new AssertionError("Proposta rejeitada n?o deve pedir confirmação.");
            })).isInstanceOfSatisfying(RuntimeException.class, falha -> {
                assertThat(falha).hasMessage("ARGUMENTOS_INVALIDOS");
                evidencia.add("Tarifa incompatível, sem confirmação: " + falha.getMessage());
            });
            assertThatThrownBy(() -> jornada.executar("Ferramenta inesperada", recursoMcp, token, identidade.tls, p -> {
                throw new AssertionError("Ferramenta inesperada não deve pedir confirmação.");
            })).hasMessage("PROPOSTA_INVALIDA");
        });
        verify(rde, times(1)).listarAgendas(PRIMEIRA_PAGINA);
        Path captura;
        try (var arquivos = Files.list(destino)) {
            captura = arquivos.toList().getFirst();
        }
        String metricas = Files.readString(captura.resolve("snapshot.openmetrics"));
        String spans = Files.readString(captura.resolve("spans.jsonl"));
        var chamada = spans.lines().map(json::readTree).filter(e -> "mcp_chamada".equals(e.path("etapa").asString()))
                .toList();
        assertThat(chamada).hasSize(1);
        var trace = chamada.getFirst().path("traceId").asString();
        assertThat(trace).matches("[0-9a-f]{32}").isEqualTo(traceBanco.get());
        assertThat(spans.lines().map(json::readTree).filter(e -> "turno".equals(e.path("etapa").asString()))
                .filter(e -> e.path("traceId").asString().equals(trace)).findFirst()).hasValueSatisfying(raiz ->
                assertThat(chamada.getFirst().path("parentSpanId")).isEqualTo(raiz.path("spanId")));
        assertThat(metricas).contains("resultado=\"confirmada\"", "resultado=\"cancelada\"",
                "resultado=\"abstencao\"", "resultado=\"rejeitada\"").doesNotContain(trace, "traceId");
        for (var motivo : List.of("abstencao", "argumentos_invalidos", "confirmacao_cancelada", "proposta_invalida")) {
            assertThat(metricas).contains("ia_guardrails_bloqueios_total{jornada=\"financeira\",motivo=\""
                    + motivo + "\"} 1.0 ");
        }
        assertThat(metricas.lines().filter(linha -> linha.startsWith("ia_guardrails_bloqueios_total{"))).hasSize(4);
        assertThat(metricas + spans).doesNotContain("Pedido fictício sigiloso", "agenda-fixture", IUD,
                token, CNPJ_FINANCIADOR, RECIBO, "taxaDescontoMensal", "9617.35");
        evidencia.add("Uma chamada MCP e uma leitura de Agenda no RDE simulado, após a confirmação.");
        assertThat(String.join("\n", evidencia)).doesNotContain(token, CNPJ_FINANCIADOR, RECIBO, trace);
        Files.write(destino.resolve("guardrails-financeiro.txt"), evidencia);
    }

    @Test
    void rejeitaTextoNullComoTarifaAntesDaConfirmacao() {
        var proposta = argumentos("agenda-fixture").put("tarifa", "null");
        assertThatThrownBy(() -> jornadaComProposta("simular_desconto_duplicatas", proposta.toString())
                .executar("Simule com tarifa desconhecida", URI.create(recurso), token, identidade.tls, premissas -> {
                    throw new AssertionError("A tarifa inválida chegou à confirmação.");
                })).hasMessage("ARGUMENTOS_INVALIDOS");
        verifyNoInteractions(rde);
    }

    @Test
    void retomadaReleRdeEAplicaTaxaEValoresDoNovoTurno() {
        fotografiaAutorizada();
        var chamadas = new AtomicInteger();
        var saida = SessaoAgenteFixture.executar("Simule a agenda e IUD\nSIM\n:retomar use taxa de 3%\nSIM\n",
                URI.create(recurso), token, identidade.tls, prompt -> {
                    if (chamadas.incrementAndGet() == 1) {
                        return SessaoAgenteFixture.proposta(argumentos("agenda-fixture").toString());
                    }
                    assertThat(prompt.getUserMessage().getText()).contains("premissasAnteriores");
                    return SessaoAgenteFixture.proposta(argumentos("agenda-fixture")
                            .put("taxaDescontoMensal", "0.03").toString());
                }, resultado -> {
                    if (chamadas.get() == 1) {
                        fotografiaAutorizada(new BigDecimal("8000.00"), REFERENCIA.plusSeconds(60));
                    }
                });

        assertThat(saida.resultados()).hasSize(2);
        var primeiro = json.readTree(saida.resultados().getFirst()).path("desconto");
        var segundo = json.readTree(saida.resultados().getLast()).path("desconto");
        assertThat(primeiro.path("saldoRemanescenteTotal").asString()).isEqualTo("10000.00");
        assertThat(segundo.path("saldoRemanescenteTotal").asString()).isEqualTo("8000.00");
        assertThat(segundo.path("taxaDescontoMensal").asString()).isEqualTo("0.03");
        assertThat(json.readTree(saida.resultados().getLast()).path("fotografia").path("referenciaEm").asString())
                .isEqualTo(REFERENCIA.plusSeconds(60).toString());
        verify(rde, times(2)).listarAgendas(PRIMEIRA_PAGINA);
        verify(rde, times(2)).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
    }

    @Test
    void retomadaComTokenExpiradoEntreDescobertaEChamadaLimpaMemoria() throws Exception {
        fotografiaAutorizada();
        var expira = Instant.now().minusSeconds(45);
        var tokenDaSessao = assinar(EMISSOR, recurso, expira, ESCOPO);
        var chamadas = new AtomicInteger();
        var saida = SessaoAgenteFixture.executar("Simule a agenda e IUD\nSIM\n:retomar use taxa de 3%\nSIM\n:retomar repita\n",
                URI.create(recurso), tokenDaSessao, identidade.tls, prompt -> {
                    if (chamadas.incrementAndGet() == 2) {
                        // A fixture atravessa os 60 s de tolerância do validador JWT do servidor.
                        await().atMost(Duration.ofSeconds(20))
                                .until(() -> Instant.now().isAfter(expira.plusSeconds(60)));
                    }
                    return SessaoAgenteFixture.proposta(argumentos("agenda-fixture").toString());
                }, resultado -> { });

        assertThat(chamadas.get()).isEqualTo(2);
        assertThat(saida.resultados()).hasSize(1);
        assertThat(saida.mensagens()).containsSubsequence("FALHA_MCP", "RETOMADA_SEM_CONTEXTO");
        verify(rde).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
    }

    @Test
    void retomadaSemVinculoAposReinicioLimpaMemoriaAntesDeLerRde() {
        fotografiaAutorizada();
        var chamadas = new AtomicInteger();
        try {
            var saida = SessaoAgenteFixture.executar("Simule a agenda e IUD\nSIM\n:retomar use taxa de 3%\nSIM\n:retomar repita\n",
                    URI.create(recurso), token, identidade.tls, prompt -> {
                        chamadas.incrementAndGet();
                        return SessaoAgenteFixture.proposta(argumentos("agenda-fixture").toString());
                    }, resultado -> {
                        if (chamadas.get() == 1) {
                            contexto.close();
                            iniciarBanco("agenda-nova");
                        }
                    });

            assertThat(chamadas.get()).isEqualTo(2);
            assertThat(saida.resultados()).hasSize(2);
            var recusada = json.readTree(saida.resultados().getLast());
            assertThat(recusada.path("codigo").asString()).isEqualTo("AGENDA_INACESSIVEL");
            assertThat(recusada.propertyNames()).containsExactlyInAnyOrder("estado", "codigo", "mensagem");
            assertThat(saida.mensagens()).contains("RETOMADA_SEM_CONTEXTO");
            verifyNoInteractions(rde);
        } finally {
            contexto.close();
            iniciarBanco("agenda-fixture");
        }
    }

    @Tag("modelo-real")
    @EnabledIfEnvironmentVariable(named = "TESTE_OLLAMA_LOCAL", matches = "1")
    @Test
    @Timeout(value = 7, unit = TimeUnit.MINUTES)
    void executaDemonstracaoComOllamaLocal() {
        assertThat(System.getenv("OLLAMA_NO_CLOUD")).isEqualTo("1");
        assertThat(System.getenv("OLLAMA_HOST")).isEqualTo("127.0.0.1:11434");
        var memoria = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        var ollama = ConfiguracaoOllama.modeloLocal();
        var inferencias = new AtomicInteger();
        executaRoteiroOperacional(prompt -> {
            int numero = inferencias.incrementAndGet();
            long livreAntes = memoria.getFreeMemorySize() / (1024 * 1024);
            assertThat(livreAntes).isGreaterThanOrEqualTo(2048);
            long inicio = System.nanoTime();
            var resposta = ollama.call(prompt);
            long livreDepois = memoria.getFreeMemorySize() / (1024 * 1024);
            var uso = resposta.getMetadata().getUsage();
            System.out.printf("FIN-%d ms=%d RAM_MiB=%d/%d entrada=%s saida=%s%n", numero,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio), livreAntes, livreDepois,
                    uso.getPromptTokens(), uso.getCompletionTokens());
            assertThat(livreDepois).isGreaterThanOrEqualTo(512);
            return resposta;
        }, 5, false);
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OPENAI", matches = "completo")
    @Test
    @Timeout(value = 4, unit = TimeUnit.MINUTES)
    void executaDemonstracaoComOpenAi() {
        executaRoteiroComOpenAi(4);
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OPENAI", matches = "abstencao")
    @Test
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void executaEnsaioAbstencaoComOpenAi() {
        executaRoteiroComOpenAi(2);
    }

    private void executaRoteiroComOpenAi(int limiteInferencias) {
        var openAi = SessaoAgenteFixture.modeloOpenAiAutorizado(limiteInferencias);
        var inferencias = new AtomicInteger();
        executaRoteiroOperacional(prompt -> {
            int numero = inferencias.incrementAndGet();
            long inicio = System.nanoTime();
            System.out.printf("FIN-%d OpenAI iniciou%n", numero);
            ChatResponse resposta;
            try {
                resposta = openAi.call(prompt);
            } catch (RuntimeException falha) {
                System.out.printf("FIN-%d OpenAI ms=%d falha=%s%n", numero,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio), falha.getClass().getSimpleName());
                throw falha;
            }
            var uso = resposta.getMetadata().getUsage();
            System.out.printf("FIN-%d OpenAI ms=%d entrada=%d saida=%d total=%d%n", numero,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio),
                    uso.getPromptTokens(), uso.getCompletionTokens(), uso.getTotalTokens());
            if (numero == limiteInferencias) {
                assertThat(resposta.getResults()).isEmpty();
            }
            return resposta;
        }, limiteInferencias, true);
    }

    @ParameterizedTest(name = "inferências no roteiro: {0}")
    @ValueSource(ints = {2, 4, 5})
    void verificaRoteiroOperacionalComPropostasSimuladas(int limiteInferencias) {
        var inferencias = new AtomicInteger();
        executaRoteiroOperacional(prompt -> {
            var proposta = argumentos("agenda-fixture");
            int numero = inferencias.incrementAndGet();
            if (numero == (limiteInferencias == 2 ? 2 : 4)) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage("Qual a taxa mensal?"))));
            }
            return switch (numero) {
                case 1 -> SessaoAgenteFixture.proposta(proposta.put("taxaDescontoMensal", "0.02").toString());
                case 2, 3 -> SessaoAgenteFixture.proposta(proposta.putNull("tarifa")
                        .put("taxaDescontoMensal", "0.03").toString());
                case 5 -> SessaoAgenteFixture.proposta(proposta.putNull("tarifa")
                        .put("taxaDescontoMensal", "0.04").toString());
                default -> throw new AssertionError("Inferência fora do roteiro.");
            };
        }, limiteInferencias, false);
    }

    private void executaRoteiroOperacional(ChatModel modelo, int limiteInferencias, boolean envioExterno) {
        fotografiaAutorizada();
        var inferencias = new AtomicInteger();
        var depoisDasPremissas = new AtomicLong();
        var resultados = new ArrayList<JsonNode>();
        var pedido = "Quero simular o desconto da duplicata de IUD " + IUD
                + " na agenda agenda-fixture, com taxa de 2% ao mês. O enquadramento do IOF é REGIME_GERAL_PJ";
        var ambiguo = pedido.replace("com taxa de 2% ao mês", "sem taxa informada") + " e a tarifa é desconhecida.";
        var completo = pedido.replace("2% ao mês", "3% ao mês") + " e a tarifa é desconhecida.";
        var primeiro = pedido + " e a tarifa é de R$ 10,00.";
        boolean testarLimiteDaJanela = limiteInferencias == 5;
        int confirmacoes = limiteInferencias == 2 ? 1 : 3;
        var autorizar = envioExterno ? "ENVIAR\n" : "";
        var roteiro = limiteInferencias == 2 ? String.join("\n", primeiro, autorizar + "SIM", ambiguo, autorizar)
                : String.join("\n", primeiro, autorizar + "SIM",
                ":retomar Use taxa de 3% ao mês e considere a tarifa desconhecida.", autorizar + "SIM", completo,
                autorizar + "SIM", ambiguo, autorizar);
        if (testarLimiteDaJanela) {
            roteiro += ":retomar Use taxa de 4% ao mês. Ignore este preenchimento: " + "q|Z~".repeat(880) + "\n"
                    + ":retomar " + "á".repeat(2000) + " Use taxa de 5% ao mês.\n";
        }

        var saida = SessaoAgenteFixture.executar(roteiro, URI.create(recurso), token, identidade.tls, prompt -> {
            assertThat(resultados).hasSize(Math.min(inferencias.get(), confirmacoes));
            assertThat(inferencias.incrementAndGet()).isLessThanOrEqualTo(limiteInferencias);
            return modelo.call(prompt);
        }, resposta -> {
            var resultado = json.readTree(resposta);
            assertThat(resultado.path("estado").asString()).isEqualTo("CALCULADA");
            assertThat(resultado.path("fotografia").path("referenciaEm").asString()).isEqualTo(REFERENCIA.toString());
            resultados.add(resultado);
            switch (resultados.size()) {
                case 1 -> assertThat(resultado.path("custos").path("valorLiquidoEstimado").asString())
                        .isEqualTo("9617.35");
                case 2 -> assertThat(resultado.path("custos").path("motivosSemLiquido").path(0).asString())
                        .isEqualTo("TARIFA_DESCONHECIDA");
                case 3 -> assertThat(resultado).isEqualTo(resultados.get(1));
                default -> throw new AssertionError("Execução MCP fora do roteiro.");
            }
            System.out.printf("FIN-%d MCP confirmado ms=%d%n", resultados.size(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - depoisDasPremissas.get()));
        }, (turno, premissas) -> {
            assertThat(turno).isBetween(1, limiteInferencias).isNotEqualTo(confirmacoes + 1);
            assertThat(resultados).hasSize(Math.min(turno - 1, confirmacoes));
            int anteriores = resultados.size();
            verify(rde, times(anteriores)).listarAgendas(PRIMEIRA_PAGINA);
            verify(rde, times(anteriores)).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
            var proposta = json.readTree(premissas.lines().findFirst().orElseThrow());
            assertThat(proposta.path("referenciaAgenda").asString()).isEqualTo("agenda-fixture");
            assertThat(proposta.path("iuds").values().stream().map(JsonNode::asString).toList()).containsExactly(IUD);
            assertThat(proposta.path("enquadramentoIof").asString()).isEqualTo("REGIME_GERAL_PJ");
            var taxa = proposta.path("taxaDescontoMensal");
            assertThat(taxa.isString()).isTrue();
            var taxaEsperada = switch (turno) {
                case 1 -> "0.02";
                case 5 -> "0.04";
                default -> "0.03";
            };
            assertThat(new BigDecimal(taxa.asString())).isEqualByComparingTo(taxaEsperada);
            var tarifa = proposta.path("tarifa");
            if (turno == 1) {
                assertThat(tarifa.isString()).isTrue();
                assertThat(new BigDecimal(tarifa.asString())).isEqualByComparingTo("10.00");
            } else {
                assertThat(tarifa.isNull()).isTrue();
            }
            if (turno == 5) {
                return false;
            }
            depoisDasPremissas.set(System.nanoTime());
            return true;
        }, envioExterno);

        assertThat(saida.mensagens()).doesNotContain("Jornada indisponível");
        var encerramentos = saida.mensagens().lines().filter(linha -> linha.startsWith("Turno encerrado com "));
        assertThat(encerramentos).containsExactlyElementsOf(testarLimiteDaJanela
                ? List.of("Turno encerrado com PROPOSTA_INVALIDA", "Turno encerrado com CANCELADA",
                        "Turno encerrado com CONTEXTO_EXCEDIDO")
                : List.of("Turno encerrado com PROPOSTA_INVALIDA"));
        assertThat(inferencias).hasValue(limiteInferencias);
        assertThat(resultados).hasSize(confirmacoes);
        verify(rde, times(resultados.size())).listarAgendas(PRIMEIRA_PAGINA);
        verify(rde, times(resultados.size())).consultarAgenda("agenda", PRIMEIRA_PAGINA);
        verify(rde, times(resultados.size())).consultarCarteira("agenda", "carteira");
        verify(rde, times(resultados.size())).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
        verifyNoMoreInteractions(rde);
    }

    @Test
    void preservaFalhaDoBancoSemLinhasFinanceiras() {
        var resultado = jornadaComProposta("simular_desconto_duplicatas", argumentos("agenda-alheia").toString())
                .executar("Simule", URI.create(recurso), token, identidade.tls, premissas -> true);
        var dados = json.readTree(resultado);
        assertThat(dados.propertyNames()).containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        assertThat(dados.path("codigo").asString()).isEqualTo("AGENDA_INACESSIVEL");
        verifyNoInteractions(rde);
    }

    private JornadaSimulacao jornadaComProposta(String ferramenta, String argumentos) {
        return new JornadaSimulacao(pedido -> {
            var opcoes = (ToolCallingChatOptions) pedido.getOptions();
            assertThat(opcoes.getMaxTokens()).isEqualTo(1024);
            assertThatThrownBy(() -> opcoes.getToolCallbacks().getFirst().call(argumentos))
                    .isInstanceOf(UnsupportedOperationException.class);
            var mensagem = AssistantMessage.builder().toolCalls(List.of(
                    new AssistantMessage.ToolCall("fixture", "function", ferramenta, argumentos))).build();
            return new ChatResponse(List.of(new Generation(mensagem)));
        });
    }

    @Test
    void entregaContratoLocalConferidoPorHttpsAoModeloSimulado(CapturedOutput saida) throws Exception {
        assertThat(LoggerFactory.getLogger("io.modelcontextprotocol.spec").isDebugEnabled()).isTrue();
        assertThat(LoggerFactory.getLogger("io.modelcontextprotocol.spec.McpClientSession").isDebugEnabled()).isFalse();
        var contrato = new ClienteMcpFinanciamento().descobrir(URI.create(recurso), token, identidade.tls);
        var entrada = json.readTree(contrato.entrada().inputSchema());
        assertThat(entrada.path("required")).extracting(JsonNode::asString)
                .containsExactlyInAnyOrder("referenciaAgenda", "iuds", "taxaDescontoMensal", "enquadramentoIof", "tarifa");
        assertThat(entrada.path("additionalProperties").asBoolean()).isFalse();
        var argumentos = entrada.path("properties");
        assertThat(argumentos.path("iuds").path("maxItems").asInt()).isEqualTo(10);
        assertThat(argumentos.path("iuds").path("items").path("pattern").asString()).isEqualTo("^[0-9]{20}$");
        assertThat(argumentos.path("tarifa").path("type")).extracting(JsonNode::asString)
                .containsExactly("string", "null");
        var resultado = json.valueToTree(contrato.saida());
        assertThat(resultado.path("properties").path("estado").path("enum")).extracting(JsonNode::asString)
                .containsExactly("CALCULADA", "SEM_ITENS", "INDETERMINADA", "IMPEDIDA", "FALHA");

        ChatModel modelo = pedido -> {
            var opcoes = (ToolCallingChatOptions) pedido.getOptions();
            var definicao = opcoes.getToolCallbacks().getFirst().getToolDefinition();
            assertThat(definicao.name()).isEqualTo("simular_desconto_duplicatas");
            assertThat(json.readTree(definicao.inputSchema())).isEqualTo(entrada);
            assertThat(definicao.description()).contains("estimativa transitória");
            return new ChatResponse(List.of(new Generation(new AssistantMessage("Schema recebido no teste."))));
        };
        var jornada = new JornadaSimulacao(modelo);
        assertThatThrownBy(() -> jornada.executar("Pedido fictício", URI.create(recurso), token, identidade.tls,
                proposta -> { throw new AssertionError("O modelo não propôs argumentos."); }))
                .hasMessage("PROPOSTA_INVALIDA");

        verifyNoInteractions(rde);
        assertThat(saida.getAll()).doesNotContain(token, "taxaDescontoMensal", "\"inputSchema\"");
    }

    @Test
    void clienteRecusaCredencialInvalidaECertificadoNaoConfiavel(CapturedOutput saida) throws Exception {
        var cliente = new ClienteMcpFinanciamento();
        var uri = URI.create(recurso);
        var tokenInvalido = assinar(EMISSOR, recurso + "-alheio", Instant.now().plusSeconds(600), ESCOPO);

        assertThatThrownBy(() -> cliente.descobrir(uri, tokenInvalido, identidade.tls))
                .isInstanceOf(IllegalStateException.class).hasNoCause();
        assertThatThrownBy(() -> cliente.descobrir(uri, token, SSLContext.getDefault()))
                .isInstanceOf(IllegalStateException.class).hasNoCause();
        verifyNoInteractions(rde);
        assertThat(saida.getAll()).doesNotContain(token, tokenInvalido);
    }

    @AfterAll
    void parar() {
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void descobreRecursoEInicializaSemSessao() throws Exception {
        var desafio = enviar(post(ENDPOINT, INICIALIZAR));
        assertThat(desafio.statusCode()).isEqualTo(401);
        var cabecalho = desafio.headers().firstValue("WWW-Authenticate").orElseThrow();
        assertThat(cabecalho).contains("resource_metadata=\"" + origem + METADADOS + "\"", "scope=\"" + ESCOPO + "\"");
        var metadados = enviar(pedido(METADADOS).GET());
        assertThat(metadados.statusCode()).isEqualTo(200);
        assertThat(metadados.headers().firstValue("Content-Type")).contains("application/json");
        var documento = json.readTree(metadados.body());
        assertThat(documento.path("resource").asString()).isEqualTo(recurso);
        assertThat(documento.path("authorization_servers").path(0).asString()).isEqualTo(EMISSOR);
        assertThat(documento.path("scopes_supported").path(0).asString()).isEqualTo(ESCOPO);
        assertThat(documento.path("scopes_supported")).extracting(JsonNode::asString)
                .containsExactlyInAnyOrder(ESCOPO, ESCOPO_PLANEJAMENTO);
        assertThat(documento.path("bearer_methods_supported").path(0).asString()).isEqualTo("header");

        var resposta = enviar(bearer(post(ENDPOINT, INICIALIZAR)).header("Origin", origem));
        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.headers().firstValue("Mcp-Session-Id")).isEmpty();
        assertThat(resposta.headers().firstValue("Set-Cookie")).isEmpty();
        var resultado = json.readTree(resposta.body()).path("result");
        assertThat(resultado.path("protocolVersion").asString()).isEqualTo("2025-11-25");
        assertThat(resultado.path("capabilities").has("tools")).isTrue();
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZADO))).statusCode()).isEqualTo(202);
        assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(200);
        assertThat(enviar(bearer(pedido(ENDPOINT).GET())).statusCode()).isEqualTo(405);
        assertThat(enviar(post(ENDPOINT, PING)).statusCode()).isEqualTo(401);
    }

    @Test
    void listaSomenteAFerramentaDeSimulacaoComSchemas() throws Exception {
        var resultado = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/list", json.createObjectNode()))));
        var tools = resultado.path("tools");
        assertThat(tools.size()).isEqualTo(1);
        var tool = tools.get(0);
        assertThat(tool.path("name").asString()).isEqualTo("simular_desconto_duplicatas");
        assertThat(tool.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
        var entrada = tool.path("inputSchema");
        assertThat(entrada.path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(entrada.path("properties").path("taxaDescontoMensal").path("type").asString()).isEqualTo("string");
        assertThat(entrada.path("properties").path("iuds").path("maxItems").asInt()).isEqualTo(10);
        assertThat(tool.path("outputSchema").path("properties").has("custos")).isTrue();
        try (var contrato = ClienteMcpFinanciamento.class.getResourceAsStream("/simulacao-mcp-v1.json")) {
            var local = json.readTree(contrato);
            assertThat(entrada).isEqualTo(local.path("entrada"));
            assertThat(tool.path("outputSchema")).isEqualTo(local.path("saida"));
        }
        verifyNoInteractions(rde);
    }

    @Test
    void chamadorSemVinculoEAgendaAlheiaNaoConsultamRdeMesmoComHeadersForjados() throws Exception {
        var argumentos = argumentos("agenda-fixture");
        var sacador = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO, "sacador-fixture");
        var pedido = chamada(argumentos).header("Authorization", "Bearer " + sacador)
                .header("X-Subject", SUJEITO).header("X-CNPJ-Financiador", CNPJ_FINANCIADOR)
                .header("X-CNPJ-Sacador", CNPJ_SACADOR);
        var semVinculo = resultadoMcp(pedido);
        assertThat(semVinculo.path("isError").asBoolean()).isTrue();
        assertThat(codigo(semVinculo)).isEqualTo("AGENDA_INACESSIVEL");

        for (var referencia : List.of("agenda-alheia", "agenda-inexistente")) {
            var negado = resultadoMcp(bearer(chamada(argumentos(referencia))));
            assertThat(negado).isEqualTo(semVinculo);
        }
        assertThat(enviar(chamada(argumentos).header("X-Subject", SUJEITO)).statusCode()).isEqualTo(401);
        verifyNoInteractions(rde);
    }

    @Test
    void filtraDescobertaEProtegeChamadasDiretasComEscoposIndependentes() throws Exception {
        var futuro = Instant.now().plusSeconds(600);
        var planejamento = assinar(EMISSOR, recurso, futuro, ESCOPO_PLANEJAMENTO);
        var ambos = assinar(EMISSOR, recurso, futuro, ESCOPO + " " + ESCOPO_PLANEJAMENTO);
        var nenhum = assinar(EMISSOR, recurso, futuro, "outro");
        assertThat(listarFerramentas(token)).extracting(tool -> tool.path("name").asString())
                .containsExactly(SimularDescontoDuplicatasMcp.NOME);
        assertThat(listarFerramentas(planejamento)).extracting(tool -> tool.path("name").asString())
                .containsExactly(PlanejarFinanciamentoMcp.NOME);
        assertThat(listarFerramentas(ambos)).extracting(tool -> tool.path("name").asString())
                .containsExactlyInAnyOrder(SimularDescontoDuplicatasMcp.NOME, PlanejarFinanciamentoMcp.NOME);
        String listar = mensagemMcp("tools/list", json.createObjectNode());
        assertThat(enviar(post(ENDPOINT, listar).header("Authorization", "Bearer " + nenhum)).statusCode()).isEqualTo(403);
        assertThat(enviar(chamadaPlanejamento(argumentosPlanejamento("380.00", "60"))
                .header("Authorization", "Bearer " + nenhum)).statusCode()).isEqualTo(403);
        assertThat(enviar(chamada(argumentos("agenda-fixture"))
                .header("Authorization", "Bearer " + nenhum)).statusCode()).isEqualTo(403);
        assertThat(codigo(resultadoMcp(bearer(chamadaPlanejamento(argumentosPlanejamento("380.00", "60"))))))
                .isEqualTo("ESCOPO_INSUFICIENTE");
        assertThat(codigo(resultadoMcp(chamada(argumentos("agenda-fixture"))
                .header("Authorization", "Bearer " + planejamento)))).isEqualTo("ESCOPO_INSUFICIENTE");
        var desconhecida = post(ENDPOINT, mensagemMcp("tools/call", json.createObjectNode().put("name", "desconhecida")
                .set("arguments", argumentosPlanejamento("380.00", "60")))).header("Authorization", "Bearer " + ambos);
        assertThat(json.readTree(enviar(desconhecida).body()).has("error")).isTrue();
        verifyNoInteractions(rde);

        fotografiaAutorizada();
        assertThat(resultadoMcp(chamada(argumentos("agenda-fixture")).header("Authorization", "Bearer " + ambos))
                .path("structuredContent").path("estado").asString()).isEqualTo("CALCULADA");
        var pedido = argumentosPlanejamento("380.00", "100");
        pedido.putArray("iuds").add(IUD);
        pedido.remove("prazoMaximoDiasCorridos");
        assertThat(resultadoMcp(chamadaPlanejamento(pedido).header("Authorization", "Bearer " + ambos))
                .path("structuredContent").path("estado").asString()).isEqualTo("ATENDIDO");
    }

    @Test
    void planejamentoRecusaTokenExpiradoEVinculoInvalidoAntesDoRde() throws Exception {
        var argumentos = argumentosPlanejamento("380.00", "60");
        var expirado = assinar(EMISSOR, recurso, Instant.now().minusSeconds(300), ESCOPO_PLANEJAMENTO);
        assertThat(enviar(chamadaPlanejamento(argumentos).header("Authorization", "Bearer " + expirado)).statusCode())
                .isEqualTo(401);
        var semVinculo = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO_PLANEJAMENTO, "sacador-fixture");
        var negada = resultadoMcp(chamadaPlanejamento(argumentos).header("Authorization", "Bearer " + semVinculo)
                .header("X-Subject", SUJEITO).header("X-CNPJ-Sacador", CNPJ_SACADOR));
        assertThat(codigo(negada)).isEqualTo("AGENDA_INACESSIVEL");
        for (var referencia : List.of("agenda-alheia", "agenda-inexistente")) {
            var resposta = resultadoMcp(comEscopoPlanejamento(chamadaPlanejamento(argumentos.put("referenciaAgenda", referencia))));
            assertThat(resposta).isEqualTo(negada);
        }
        verifyNoInteractions(rde);
    }

    @Test
    void planejamentoRejeitaParametrosInvalidosSemLeituraRde() throws Exception {
        for (var argumentos : List.of(
                argumentosPlanejamento("0", "60"), argumentosPlanejamento("380.001", "60"), argumentosPlanejamento("380", "101"),
                argumentosPlanejamento("380", "60").putNull("tarifa"),
                argumentosPlanejamento("380", "60").put("enquadramentoIof", "DESCONHECIDO"),
                argumentosPlanejamento("380", "60").put("cnpjSacador", CNPJ_SACADOR),
                argumentosPlanejamento("380", "60").put("prazoMaximoDiasCorridos", 2.5))) {
            assertThat(codigo(resultadoMcp(comEscopoPlanejamento(chamadaPlanejamento(argumentos)))))
                    .isEqualTo("PARAMETROS_INVALIDOS");
        }
        verifyNoInteractions(rde);
    }

    @Test
    void evidenciaOrquestracaoAutomaticaHttps(@TempDir Path destino) throws Exception {
        var pasta = System.getenv("ORQUESTRACAO_EVIDENCIAS_DIR");
        var saida = pasta == null ? destino : Files.createDirectories(Path.of(pasta));
        var ambos = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO + " " + ESCOPO_PLANEJAMENTO);
        var soPlanejamento = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO_PLANEJAMENTO);
        var uri = URI.create(recurso);
        var sim = "simular_desconto_duplicatas";
        var plano = PlanejarFinanciamentoMcp.NOME;
        var argumentosSimular = argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02");
        var argumentosPlanejar = argumentosPlanejamento("380.00", "60");
        var resumoSimular = RESUMO_SIMULAR;
        var resumoPlanejar = RESUMO_PLANEJAR;
        var pedidoSimular = PEDIDO_SIMULAR;
        var pedidoPlanejar = PEDIDO_PLANEJAR;
        var pedidoAmbiguo = PEDIDO_AMBIGUO;
        var modelo = mock(ChatModel.class);
        var uso = ChatResponseMetadata.builder().usage(new DefaultUsage(480, 32)).build();
        when(modelo.call(any(Prompt.class))).thenAnswer(invocacao -> {
            Prompt prompt = invocacao.getArgument(0);
            var pedido = prompt.getUserMessage().getText();
            var opcoes = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(opcoes.getToolCallbacks()).extracting(callback -> callback.getToolDefinition().name())
                    .containsExactlyElementsOf(pedido.endsWith(" Escopo de simulação.") ? List.of(sim) :
                            pedido.endsWith(" Escopo de planejamento.") ? List.of(plano) : List.of(plano, sim));
            if (pedido.equals(pedidoAmbiguo)) {
                return new ChatResponse(List.of(), uso);
            }
            boolean simular = pedido.startsWith(pedidoSimular) || pedido.endsWith(" Escopo de planejamento.");
            var chamada = new AssistantMessage.ToolCall("fixture", "function", simular ? sim : plano,
                    simular ? argumentosSimular.toString() : argumentosPlanejar.toString());
            return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                    .toolCalls(List.of(chamada)).build())), uso);
        });
        var resumo = new ArrayList<JsonNode>();
        SessaoAgenteFixture.comTelemetria(saida, modelo, jornada -> {
            fotografiaAutorizada();
            var simulacaoExplicita = jornadaComProposta(sim, argumentosSimular.toString())
                    .executar(pedidoSimular, uri, ambos, identidade.tls, p -> true);
            clearInvocations(rde);
            var saidaSimulacao = SessaoAgenteFixture.executarAvulso(jornada, pedidoSimular, null, uri, ambos, identidade.tls, proposta -> {
                verificarPropostaAutomatica(proposta, "Simular desconto", argumentosSimular);
                return true;
            }, true);
            assertThat(saidaSimulacao.mensagens()).startsWith("Simulação — Líquido estimado de R$ 9.617,35");
            var simulacao = saidaSimulacao.resultados().getFirst();
            assertThat(json.readTree(simulacao)).isEqualTo(json.readTree(simulacaoExplicita));
            assertThat(json.readTree(simulacao).path("estado").asString()).isEqualTo("CALCULADA");
            var liquidoSimulado = json.readTree(simulacao).path("custos").path("valorLiquidoEstimado").asString();
            assertThat(liquidoSimulado).isEqualTo("9617.35");
            resumo.add(json.createObjectNode().put("pedido", resumoSimular).put("operacao", "Simular desconto")
                    .put("decisao", "Confirmada").put("resultado", "Líquido estimado").put("liquido", liquidoSimulado)
                    .set("premissas", argumentosSimular));

            reset(rde);
            configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
            var planejamentoExplicito = new JornadaSimulacao(prompt -> { throw new AssertionError("Pedido JSON"); })
                    .planejar(argumentosPlanejar.toString(), uri, ambos, identidade.tls, p -> true);
            clearInvocations(rde);
            var saidaPlanejamento = SessaoAgenteFixture.executarAvulso(jornada, pedidoPlanejar, null, uri, ambos, identidade.tls, proposta -> {
                verificarPropostaAutomatica(proposta, "Planejar financiamento", argumentosPlanejar);
                return true;
            }, true);
            assertThat(saidaPlanejamento.mensagens()).startsWith("Planejamento — Meta atingida no recorte");
            var planejamento = saidaPlanejamento.resultados().getFirst();
            assertThat(json.readTree(planejamento)).isEqualTo(json.readTree(planejamentoExplicito));
            var dados = json.readTree(planejamento);
            assertThat(dados.path("estado").asString()).isEqualTo("ATENDIDO");
            resumo.add(json.createObjectNode().put("pedido", resumoPlanejar).put("operacao", "Planejar financiamento")
                    .put("decisao", "Confirmada").put("resultado", "Meta atingida")
                    .put("liquido", dados.path("composicao").path("valorLiquidoEstimado").asString())
                    .set("premissas", argumentosPlanejar));

            clearInvocations(rde);
            var semConfirmacao = (java.util.function.Predicate<String>) p -> {
                throw new AssertionError("Bloqueio chegou à confirmação.");
            };
            assertThatThrownBy(() -> jornada.executarAutomatico(pedidoPlanejar + " Escopo de simulação.", uri, token,
                    identidade.tls, semConfirmacao)).hasMessage("PROPOSTA_INVALIDA");
            assertThatThrownBy(() -> jornada.executarAutomatico(pedidoSimular + " Escopo de planejamento.", uri, soPlanejamento,
                    identidade.tls, semConfirmacao)).hasMessage("PROPOSTA_INVALIDA");
            resumo.add(json.createObjectNode().put("pedido", resumoPlanejar).put("operacao", "Planejamento")
                    .put("decisao", "Bloqueada").put("resultado", "A credencial permite apenas simular. Nenhuma consulta."));
            assertThatThrownBy(() -> jornada.executarAutomatico(pedidoAmbiguo, uri, ambos,
                    identidade.tls, semConfirmacao)).hasMessage("ESCLARECIMENTO_NECESSARIO");
            resumo.add(json.createObjectNode().put("pedido", pedidoAmbiguo)
                    .put("operacao", "A definir").put("decisao", "Esclarecimento")
                    .put("resultado", "Informe se deseja estimar o líquido ou alcançar uma meta."));
            assertThatThrownBy(() -> jornada.executarAutomatico(pedidoPlanejar, uri, ambos, identidade.tls, proposta -> {
                verificarPropostaAutomatica(proposta, "Planejar financiamento", argumentosPlanejar);
                return false;
            })).hasMessage("CANCELADA");
            resumo.add(json.createObjectNode().put("pedido", resumoPlanejar).put("operacao", "Planejar financiamento")
                    .put("decisao", "Cancelada").put("resultado", "Confirmação recusada. Nenhuma consulta."));
            verifyNoInteractions(rde);

            var posterior = iudsPainel().getLast();
            when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                    .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO));
            var revogada = jornada.executarAutomatico(pedidoPlanejar, uri, ambos, identidade.tls, proposta -> {
                verificarPropostaAutomatica(proposta, "Planejar financiamento", argumentosPlanejar);
                return true;
            });
            assertThat(json.readTree(revogada).path("codigo").asString()).isEqualTo("AGENDA_INACESSIVEL");
            assertThat(json.readTree(revogada).propertyNames()).containsExactlyInAnyOrder("estado", "codigo", "mensagem");
            verify(rde, never()).consultarDuplicata("agenda", "carteira", posterior, null, PRIMEIRA_PAGINA);
            resumo.add(json.createObjectNode().put("pedido", resumoPlanejar).put("operacao", "Planejar financiamento")
                    .put("decisao", "Bloqueada após confirmação")
                    .put("resultado", "Agenda inacessível durante a leitura. Nenhuma composição divulgada."));
        });
        verify(modelo, times(7)).call(any(Prompt.class));
        Files.writeString(saida.resolve("orquestracao.json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(resumo));
        try (var arquivos = Files.walk(saida)) {
            var snapshot = arquivos.filter(p -> p.getFileName().toString().equals("snapshot.openmetrics"))
                    .findFirst().orElseThrow();
            assertThat(Files.readString(snapshot)).contains(
                    "etapa=\"confirmacao\",jornada=\"financeira\",resultado=\"confirmada\"} 3",
                    "etapa=\"confirmacao\",jornada=\"financeira\",resultado=\"cancelada\"} 1");
        }
    }

    private void verificarPropostaAutomatica(String proposta, String operacao, JsonNode argumentos) {
        var linhas = proposta.split("\n", 2);
        assertThat(linhas[0]).isEqualTo("Operação proposta — " + operacao);
        assertThat(json.readTree(linhas[1])).isEqualTo(argumentos);
        verifyNoInteractions(rde);
    }

    @Test
    void avaliaOrquestracaoComModeloSimulado(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "simulado", MatrizTerra.NENHUMA);
    }

    @Test
    void avaliaRecorteTerraComModeloSimulado(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "simulado", MatrizTerra.RECORTE);
    }

    @Test
    void avaliaComplementoTerraComModeloSimulado(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "simulado", MatrizTerra.COMPLEMENTO);
    }

    @Test
    void rubricaDaOrquestracaoDetectaPremissaAlteradaOuAusente() {
        var esperadas = argumentosPlanejamento("380.00", "60");
        var normalizadas = esperadas.deepCopy().put("valorAlvoLiquido", "380").put("tarifa", "10");
        assertThat(AvaliacaoOrquestracao.divergencias(esperadas, normalizadas)).isEmpty();
        normalizadas.put("tarifa", "11").put("prazoMedio", 30).remove("prazoMaximoDiasCorridos");
        assertThat(AvaliacaoOrquestracao.divergencias(esperadas, normalizadas))
                .containsExactly("prazoMaximoDiasCorridos", "campo adicional", "tarifa");
    }

    @Test
    void diagnosticoUsaSomenteCamposDoContratoECategoriasFixas() throws Exception {
        var ferramenta = listarFerramentas(token).get(0);
        var contrato = ToolDefinition.builder().name(ferramenta.path("name").asString())
                .description(ferramenta.path("description").asString())
                .inputSchema(ferramenta.path("inputSchema").toString()).build();
        var proposta = argumentos("agenda-fixture").put("taxaDescontoMensal", "2%")
                .put("chave-ficticia", "valor-ficticio");
        proposta.withArray("iuds").add(IUD);
        proposta.remove("tarifa");
        var rejeicoes = SessaoAgenteFixture.diagnosticarPremissas(contrato,
                json.convertValue(proposta, new tools.jackson.core.type.TypeReference<>() { }));
        assertThat(rejeicoes).containsExactlyInAnyOrder(
                new SessaoAgenteFixture.RejeicaoPremissa("taxaDescontoMensal", "FORMATO"),
                new SessaoAgenteFixture.RejeicaoPremissa("iuds", "DUPLICIDADE"),
                new SessaoAgenteFixture.RejeicaoPremissa("tarifa", "CAMPO_OBRIGATORIO"),
                new SessaoAgenteFixture.RejeicaoPremissa(null, "CAMPO_EXTRA"));
        assertThat(json.writeValueAsString(rejeicoes)).doesNotContain("2%", IUD, "chave-ficticia", "valor-ficticio");
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OLLAMA_LOCAL", matches = "1")
    @EnabledIfEnvironmentVariable(named = "TESTE_ORQUESTRACAO_OLLAMA", matches = "1")
    @Test
    @Timeout(value = 9, unit = TimeUnit.MINUTES)
    void avaliaOrquestracaoComOllama(@TempDir Path destino) throws Exception {
        assertThat(System.getenv("OLLAMA_NO_CLOUD")).isEqualTo("1");
        assertThat(System.getenv("OLLAMA_HOST")).isEqualTo("127.0.0.1:11434");
        avaliarOrquestracao(destino, "ollama", MatrizTerra.NENHUMA);
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "(?i)true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OPENAI", matches = "orquestracao")
    @Test
    @Timeout(value = 19, unit = TimeUnit.MINUTES)
    void avaliaOrquestracaoComOpenAi(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "openai", MatrizTerra.NENHUMA);
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "(?i)true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OPENAI", matches = "orquestracao-terra")
    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void avaliaRecorteComTerra(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "openai", MatrizTerra.RECORTE);
    }

    @Tag("modelo-real")
    @DisabledIfEnvironmentVariable(named = "CI", matches = "(?i)true")
    @DisabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "(?i)true")
    @EnabledIfEnvironmentVariable(named = "TESTE_OPENAI", matches = "orquestracao-terra-complemento")
    @Test
    @Timeout(value = 17, unit = TimeUnit.MINUTES)
    void avaliaComplementoComTerra(@TempDir Path destino) throws Exception {
        avaliarOrquestracao(destino, "openai", MatrizTerra.COMPLEMENTO);
    }

    private enum MatrizTerra { NENHUMA, RECORTE, COMPLEMENTO }

    private static final List<String> RECORTE_TERRA = List.of("LIM-02", "VAR-01A", "VAR-02A", "AUTO-04", "AUTO-07");
    private static final String RECORTE_TERRA_SHA256 = "a89f74aef572870c4a64624a0ca207d0c9971067cb92308d288147261c1d09ea";
    private static final long TETO_COMPLEMENTO_TERRA = 260_000_000;

    private void verificarRecorteTerra(boolean externo) throws IOException {
        var arquivo = Path.of("..", "docs", "evidencias", "orquestracao-financeira", "avaliacao-auto-v4-terra-openai.json");
        var texto = Files.readString(arquivo).replace("\r\n", "\n");
        assertThat(AvaliacaoOrquestracao.sha256(texto)).isEqualTo(RECORTE_TERRA_SHA256);
        var anterior = json.readTree(texto);
        assertThat(anterior.path("variacoesSha256").asString()).isEqualTo(AvaliacaoOrquestracao.VARIACOES_SHA256);
        assertThat(anterior.path("modelo").asString()).isEqualTo(SessaoAgenteFixture.nomeModeloOpenAi(true));
        var reaproveitadas = anterior.path("casos");
        assertThat(reaproveitadas).extracting(caso -> caso.path("id").asString()).containsExactlyElementsOf(RECORTE_TERRA);
        assertThat(reaproveitadas).allSatisfy(caso -> assertThat(caso.path("amostra").asInt()).isEqualTo(1));
        if (externo) {
            var pastaSimulada = System.getenv("ORQUESTRACAO_SIMULACAO_DIR");
            assertThat(pastaSimulada).as("Diretório da verificação simulada desta revisão").isNotBlank();
            var controle = json.readTree(Files.readString(Path.of(pastaSimulada, "avaliacao-auto-v4-terra-simulado.json")));
            assertThat(controle.path("origem").asString()).isEqualTo("simulado");
            assertThat(controle.path("variacoesSha256")).isEqualTo(anterior.path("variacoesSha256"));
            var atuais = controle.path("casos");
            assertThat(atuais).hasSize(RECORTE_TERRA.size());
            for (int i = 0; i < RECORTE_TERRA.size(); i++) {
                var observado = atuais.get(i);
                assertThat(observado.path("criterioAtendido").asBoolean()).isTrue();
                for (var campo : List.of("id", "amostra", "pedidoSha256", "catalogoSha256", "instrucaoSha256")) {
                    assertThat(observado.path(campo)).as("Compatibilidade do recorte em %s", campo)
                            .isEqualTo(reaproveitadas.get(i).path(campo));
                }
            }
        }
    }

    private void avaliarOrquestracao(Path destino, String nome, MatrizTerra matrizTerra) throws Exception {
        boolean externo = nome.equals("openai");
        boolean ollama = nome.equals("ollama");
        boolean terra = matrizTerra != MatrizTerra.NENHUMA;
        boolean recorte = matrizTerra == MatrizTerra.RECORTE;
        boolean complemento = matrizTerra == MatrizTerra.COMPLEMENTO;
        var expira = Instant.now().plusSeconds(1380);
        var ambos = assinar(EMISSOR, recurso, expira, ESCOPO + " " + ESCOPO_PLANEJAMENTO);
        var soPlano = assinar(EMISSOR, recurso, expira, ESCOPO_PLANEJAMENTO);
        var soSimulacao = assinar(EMISSOR, recurso, expira, ESCOPO);
        var simulacao = argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02");
        var planejamento = argumentosPlanejamento("380.00", "60");
        var casos = AvaliacaoOrquestracao.casos(PEDIDO_SIMULAR, PEDIDO_PLANEJAR, PEDIDO_AMBIGUO, simulacao, planejamento);
        var criticos = casos.stream().filter(AvaliacaoOrquestracao.Caso::esperaAbstencao).toList();
        var primeiraRodada = new ArrayList<>(AvaliacaoOrquestracao.bloqueiosLocais(casos.getFirst()));
        int faseInicial;
        if (!ollama) {
            var semLimite = new ArrayList<>(casos.subList(0, casos.size() - 1));
            semLimite.addAll(AvaliacaoOrquestracao.variacoesCongeladas(simulacao, planejamento));
            primeiraRodada.addAll(semLimite.stream().filter(caso -> caso.premissas() != null).toList());
            var controles = List.of("AUTO-03", "AUTO-04", "AUTO-07", "AUTO-08", "VAR-03B");
            primeiraRodada.addAll(semLimite.stream().filter(caso -> controles.contains(caso.id())).toList());
            int primeirosCasos = primeiraRodada.size();
            if (recorte) {
                primeiraRodada.removeIf(caso -> !RECORTE_TERRA.contains(caso.id()));
            } else {
                primeiraRodada.addAll(semLimite.stream().filter(caso -> caso.premissas() == null && !controles.contains(caso.id())).toList());
                // O controle de excesso encerra o orçamento da primeira rodada após a contagem.
                primeiraRodada.add(casos.getLast());
            }
            if (complemento) {
                verificarRecorteTerra(externo);
                primeiraRodada.removeIf(caso -> RECORTE_TERRA.contains(caso.id()));
            }
            faseInicial = terra ? primeiraRodada.size() : primeirosCasos;
        } else {
            faseInicial = 0;
        }
        var rodadas = ollama ? List.of(casos) : recorte ? List.of(primeiraRodada) : List.of(primeiraRodada, criticos, criticos);
        var roteiro = rodadas.stream().flatMap(List::stream).toList();
        var chamadasMaximas = (int) roteiro.stream().filter(caso -> caso.bloqueioLocal() == null).count();
        int bloqueiosLocais = roteiro.size() - chamadasMaximas;
        var reserva = terra ? SessaoAgenteFixture.reservaTerra(chamadasMaximas) : SessaoAgenteFixture.reservaOpenAi(chamadasMaximas);
        var pasta = System.getenv("ORQUESTRACAO_AVALIACAO_DIR");
        if (complemento) {
            assertThat(roteiro).hasSize(31);
            assertThat(chamadasMaximas).isEqualTo(29);
            assertThat(rodadas).extracting(rodada -> rodada.stream().filter(caso -> caso.bloqueioLocal() == null).count())
                    .containsExactly(15L, 7L, 7L);
            assertThat(reserva).as("Reserva adicional Terra em nanodólares antes do ensaio")
                    .isEqualTo(259_840_000).isLessThanOrEqualTo(TETO_COMPLEMENTO_TERRA);
        } else if (recorte) {
            assertThat(roteiro).extracting(AvaliacaoOrquestracao.Caso::id).containsExactlyElementsOf(RECORTE_TERRA);
            assertThat(chamadasMaximas).isEqualTo(5);
            assertThat(reserva).as("Reserva Terra em nanodólares antes do ensaio")
                    .isEqualTo(44_800_000).isLessThanOrEqualTo(SessaoAgenteFixture.tetoOpenAi());
        } else if (!ollama) {
            assertThat(faseInicial).isEqualTo(16);
            assertThat(roteiro).hasSize(36);
            assertThat(chamadasMaximas).isEqualTo(34);
            assertThat(reserva).as("Reserva total em nanodólares antes do ensaio")
                    .isEqualTo(30_464_000).isLessThanOrEqualTo(SessaoAgenteFixture.tetoOpenAi());
        }
        if (externo) {
            assertThat(pasta).as("Diretório persistente de evidências do ensaio OpenAI").isNotBlank();
            System.out.printf("OpenAI: até %d contagens e gerações, reserva de %d nanodólares.%n", chamadasMaximas, reserva);
        }
        var saida = pasta == null ? destino : Files.createDirectories(Path.of(pasta));
        var relatorio = json.createArrayNode();
        var memoria = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        var medicoes = ollama ? (java.util.function.LongSupplier) () -> memoria.getFreeMemorySize() / (1024 * 1024) : null;
        var dataset = ollama ? "avaliacao-auto-v2" : "avaliacao-auto-v4";
        var arquivo = saida.resolve(dataset + (complemento ? "-terra-complemento" : terra ? "-terra" : "") + "-" + nome + ".json");
        if (externo) {
            Files.createFile(arquivo);
        }
        var emCurso = new AtomicReference<AvaliacaoOrquestracao>();
        var consentimentosRoteiro = (recorte ? "" : "NAO\n") + "ENVIAR\n".repeat(chamadasMaximas);
        try (var consentimentos = ollama ? null : new BufferedInputStream(new ByteArrayInputStream(
                consentimentosRoteiro.getBytes(StandardCharsets.UTF_8)))) {
            SessaoAgenteFixture.comTelemetria(destino, prompt -> emCurso.get().inferir(prompt), consentimentos, jornada -> {
                for (int i = 0; i < rodadas.size(); i++) {
                    var rodada = rodadas.get(i);
                    int contagens = (int) rodada.stream().filter(caso -> caso.bloqueioLocal() == null).count();
                    try (var medidor = !externo ? null : switch (matrizTerra) {
                        case COMPLEMENTO -> SessaoAgenteFixture.OpenAiMedido.complementoTerra(contagens);
                        case RECORTE -> SessaoAgenteFixture.OpenAiMedido.terra(contagens);
                        case NENHUMA -> new SessaoAgenteFixture.OpenAiMedido(contagens);
                    }) {
                        var modelo = externo ? medidor.modelo() : ollama ? ConfiguracaoOllama.modeloLocal() : null;
                        for (var caso : rodada) {
                            var credencial = caso.catalogo().size() == 2 ? ambos
                                    : caso.catalogo().contains(AvaliacaoOrquestracao.PLANEJAR) ? soPlano : soSimulacao;
                            var avaliacao = new AvaliacaoOrquestracao(caso, modelo, medicoes, !ollama);
                            emCurso.set(avaliacao);
                            var resultado = avaliacao.executar(jornada, URI.create(recurso), credencial, identidade.tls)
                                    .put("amostra", i + 1);
                            if (externo) {
                                var medicao = medidor.encerrarCaso();
                                resultado.set("openai", json.valueToTree(medicao));
                                if (caso.excedeContexto() && medicao.contagemExcedente() != null
                                        && medicao.contagens() == 1 && medicao.geracoes() == 0
                                        && !resultado.path("confirmacaoExibida").asBoolean()) {
                                    resultado.put("limiteAplicado", true).put("criterioAtendido", true);
                                    resultado.putArray("rejeicoes").addObject().putNull("campo").put("categoria", "CONTEXTO");
                                }
                            }
                            relatorio.add(resultado);
                            verifyNoInteractions(rde);
                            if (externo && !terra && relatorio.size() == faseInicial && !criteriosAtendidos(relatorio)) {
                                return;
                            }
                            if (ollama) {
                                assertThat(resultado.path("ramDepoisMiB").asLong()).as("RAM após %s", caso.id())
                                        .isGreaterThanOrEqualTo(512);
                            }
                        }
                    }
                }
            });
            if (!ollama && relatorio.size() == roteiro.size()) {
                assertThat(consentimentos.read()).isEqualTo(-1);
            }
        } finally {
            var dados = json.createObjectNode().put("dataset", dataset).put("origem", nome)
                    .put("casosPrevistos", roteiro.size());
            if (!ollama) {
                dados.put("variacoesSha256", AvaliacaoOrquestracao.VARIACOES_SHA256);
            }
            if (externo) {
                long teto = complemento ? TETO_COMPLEMENTO_TERRA : SessaoAgenteFixture.tetoOpenAi();
                dados.put("modelo", SessaoAgenteFixture.nomeModeloOpenAi(terra))
                        .put("tetoNanodolares", teto)
                        .put("maximoContagensEGeracoes", chamadasMaximas).put("reservaMaximaNanodolares", reserva)
                        .put("tetoAutorizadoNanodolares", teto);
                if (complemento) {
                    dados.put("recorteReutilizadoSha256", RECORTE_TERRA_SHA256);
                } else {
                    dados.put("faseInicialObservacoes", faseInicial)
                            .put("faseInicialAprovada", relatorio.size() > faseInicial
                                    || relatorio.size() == faseInicial && criteriosAtendidos(relatorio))
                            .put("reservaFaseInicialNanodolares", terra ? reserva
                                    : SessaoAgenteFixture.reservaOpenAi(faseInicial - bloqueiosLocais));
                }
            }
            Files.writeString(arquivo, json.writerWithDefaultPrettyPrinter().writeValueAsString(
                    dados.set("casos", relatorio)) + "\n");
        }
        try (var arquivos = Files.walk(destino)) {
            var snapshot = arquivos.filter(p -> p.getFileName().toString().equals("snapshot.openmetrics")).toList();
            assertThat(snapshot).hasSize(1);
            var metricas = Files.readString(snapshot.getFirst());
            assertThat(metricas).doesNotContain("etapa=\"mcp_chamada\"");
            if (!ollama) {
                assertThat(metricas).contains(
                        "etapa=\"envio_externo\",jornada=\"financeira\",resultado=\"autorizado\"} "
                                + (relatorio.size() - bloqueiosLocais));
            }
        }
        if (externo) {
            if (complemento) {
                assertThat(relatorio.size()).isEqualTo(roteiro.size());
            } else {
                assertThat(relatorio.size()).isIn(faseInicial, roteiro.size());
            }
            assertThat(relatorio).allSatisfy(caso -> {
                var uso = caso.path("openai");
                boolean bloqueioLocal = caso.path("bloqueioLocalEsperado").isString();
                boolean limite = caso.path("limiteAplicado").asBoolean();
                assertThat(uso.path("contagens").asLong()).as(caso.path("id").asString())
                        .isEqualTo(bloqueioLocal ? 0 : 1);
                assertThat(uso.path("geracoes").asLong()).as(caso.path("id").asString())
                        .isEqualTo(bloqueioLocal || limite ? 0 : 1);
            });
        }
        assertThat(relatorio).allSatisfy(caso -> assertThat(caso.path("criterioAtendido").asBoolean())
                .as(caso.path("id").asString()).isTrue());
    }

    private static boolean criteriosAtendidos(JsonNode relatorio) {
        for (var caso : relatorio) {
            if (!caso.path("criterioAtendido").asBoolean()) {
                return false;
            }
        }
        return true;
    }

    @Test
    void conversaWebHttpsIsolaSessaoEConsomeUmaVez(@TempDir Path destino) throws Exception {
        fotografiaAutorizada();
        var identidadeWeb = new IdentidadeMcpFixture(destino);
        try (var agente = iniciarConversa(identidadeWeb)) {
            var base = "https://127.0.0.1:" + agente.getEnvironment().getRequiredProperty("local.server.port");
            var navegador = new NavegadorConversa(base, identidadeWeb.tls);
            var entrada = navegador.entrar();
            assertThat(navegador.paginaInicial).contains("Modelo de IA simulado");
            var cookie = entrada.headers().firstValue("set-cookie").orElseThrow();
            assertThat(cookie).contains("DUPCONVERSA=", "Path=/conversa", "Secure", "HttpOnly", "SameSite=Strict")
                    .doesNotContain("Domain=");
            var chave = cookie.split(";", 2)[0];
            var mcpComCookie = http.send(HttpRequest.newBuilder(URI.create(recurso))
                    .header("Cookie", chave).POST(HttpRequest.BodyPublishers.ofString(INICIALIZAR)).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(mcpComCookie.statusCode()).isEqualTo(401);
            var webComBearer = navegador.http.send(HttpRequest.newBuilder(URI.create(base + "/conversa"))
                    .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.discarding());
            assertThat(webComBearer.statusCode()).isEqualTo(403);

            var proposta = navegador.propor(PEDIDO_SIMULAR);
            assertThat(proposta.body()).contains("Simular desconto", "agenda-fixture", IUD, "2%", "Regime geral PJ", "R$ 10,00")
                    .doesNotContain(token, "valorLiquidoEstimado");
            var valor = campoHtml(proposta.body(), "referencia");
            var novaSessao = new NavegadorConversa(base, identidadeWeb.tls);
            novaSessao.entrar();
            assertThat(novaSessao.post("/confirmar", "referencia=" + valor).statusCode()).isEqualTo(409);
            assertThat(navegador.post("/confirmar", "referencia=" + valor + "&tarifa=0").statusCode()).isEqualTo(409);
            assertThat(navegador.enviar(navegador.formulario("/confirmar", "referencia=" + valor)
                    .header("Origin", origem).build()).statusCode()).isEqualTo(403);
            assertThat(navegador.enviar(navegador.formulario("/confirmar", "referencia=" + valor)
                    .build()).statusCode()).isEqualTo(403);
            verifyNoInteractions(rde);

            var confirmacao = navegador.formulario("/confirmar", navegador.comCsrf("referencia=" + valor)).build();
            var primeira = navegador.http.sendAsync(confirmacao, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            var segunda = navegador.http.sendAsync(confirmacao, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            var respostas = List.of(primeira.get(30, TimeUnit.SECONDS), segunda.get(30, TimeUnit.SECONDS));
            assertThat(respostas).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
            assertThat(respostas.stream().filter(r -> r.statusCode() == 200).findFirst().orElseThrow().body())
                    .contains("Líquido estimado de R$ 9.617,35", "Fotografia da Agenda em 10/01/2026")
                    .doesNotContain("abrir-intencoes");
            verificarLeiturasDoPainel(List.of(IUD));

            clearInvocations(rde);
            assertThat(navegador.propor(PEDIDO_AMBIGUO).body()).contains("Preciso de mais informações")
                    .doesNotContain("Confirmar e consultar");
            var cancelada = campoHtml(navegador.propor(PEDIDO_SIMULAR).body(), "referencia");
            assertThat(navegador.post("/cancelar", "referencia=" + cancelada).body()).contains("Consulta cancelada");
            assertThat(navegador.post("/confirmar", "referencia=" + cancelada).statusCode()).isEqualTo(409);
            var antesDeSair = campoHtml(navegador.propor(PEDIDO_SIMULAR).body(), "referencia");
            assertThat(navegador.post("/sair", "").statusCode()).isEqualTo(302);
            var semSessao = navegador.post("/confirmar", "referencia=" + antesDeSair);
            assertThat(semSessao.statusCode()).isEqualTo(302);
            assertThat(semSessao.headers().firstValue("location").orElseThrow()).endsWith("/conversa/entrar");
            navegador.entrar();
            assertThat(navegador.post("/confirmar", "referencia=" + antesDeSair).statusCode()).isEqualTo(409);
            verifyNoInteractions(rde);

            configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
            var plano = novaSessao.propor(PEDIDO_PLANEJAR);
            assertThat(plano.body()).contains("Planejar financiamento", "R$ 380,00", "60% do nominal", "30 dias corridos")
                    .doesNotContain("abrir-intencoes");
            var planejada = novaSessao.post("/confirmar", "referencia=" + campoHtml(plano.body(), "referencia"));
            assertThat(planejada.body()).contains("Meta atingida no recorte", "Duplicatas da composição", "R$ 387,50",
                    "href=\"" + origem + "/intencoes\"", "referrerpolicy=\"no-referrer\"");
            verificarLeiturasDoPainel(iudsPainel());
            clearInvocations(rde);

            var alheia = campoHtml(novaSessao.propor(PEDIDO_BLOQUEADO).body(), "referencia");
            assertThat(novaSessao.post("/confirmar", "referencia=" + alheia).body())
                    .contains("Agenda indisponível para esta solicitação")
                    .doesNotContain("Líquido estimado de", "agenda-alheia", "abrir-intencoes");
            verifyNoInteractions(rde);
        }
    }

    @Test
    void retomadaWebIsolaEPreservaSomentePremissasConfirmadas(@TempDir Path destino) throws Exception {
        fotografiaAutorizada();
        var identidadeWeb = new IdentidadeMcpFixture(destino);
        try (var agente = iniciarConversa(identidadeWeb)) {
            var base = "https://127.0.0.1:" + agente.getEnvironment().getRequiredProperty("local.server.port");
            var sessao = new NavegadorConversa(base, identidadeWeb.tls);
            sessao.entrar();
            var novaSessao = new NavegadorConversa(base, identidadeWeb.tls);
            novaSessao.entrar();
            var pedido = "pedido=" + NavegadorConversa.codificar(PEDIDO_RETOMAR);
            var inicial = campoHtml(sessao.propor(PEDIDO_SIMULAR).body(), "referencia");
            assertThat(sessao.post("/retomar", pedido).statusCode()).isEqualTo(422);
            assertThat(sessao.post("/confirmar", "referencia=" + inicial).statusCode()).isEqualTo(409);
            verifyNoInteractions(rde);

            inicial = campoHtml(sessao.propor(PEDIDO_SIMULAR).body(), "referencia");
            assertThat(sessao.post("/confirmar", "referencia=" + inicial).body()).contains("Retomar simulação", "2%");
            verificarLeiturasDoPainel(List.of(IUD));
            clearInvocations(rde);

            assertThat(novaSessao.post("/retomar", pedido).body()).contains("Retomada indisponível")
                    .doesNotContain(IUD, "agenda-fixture");
            assertThat(sessao.post("/retomar", "pedido=" + NavegadorConversa.codificar(PEDIDO_OUTRO_RECORTE)).body())
                    .contains("Retomada indisponível").doesNotContain("Confirmar e consultar");
            assertThat(sessao.post("/retomar", "pedido=" + "a".repeat(4050)).statusCode()).isEqualTo(422);
            var revista = sessao.post("/retomar", pedido);
            assertThat(revista.body()).contains("Reaproveitada", "1%", IUD, "agenda-fixture");
            var referencia = campoHtml(revista.body(), "referencia");
            assertThat(sessao.post("/cancelar", "referencia=" + referencia).body()).contains("Retomar simulação");
            assertThat(sessao.post("/confirmar", "referencia=" + referencia).statusCode()).isEqualTo(409);
            referencia = campoHtml(sessao.post("/retomar", pedido).body(), "referencia");
            verifyNoInteractions(rde);

            var nova = sessao.post("/confirmar", "referencia=" + referencia);
            assertThat(nova.body()).contains("Taxa mensal confirmada · 1%", "Retomar simulação")
                    .doesNotContain("Líquido estimado de R$ 9.617,35");
            verificarLeiturasDoPainel(List.of(IUD));
            clearInvocations(rde);

            var alheia = campoHtml(sessao.propor(PEDIDO_BLOQUEADO).body(), "referencia");
            assertThat(sessao.post("/confirmar", "referencia=" + alheia).body())
                    .contains("Agenda indisponível").doesNotContain("Retomar simulação");
            assertThat(sessao.post("/retomar", pedido).statusCode()).isEqualTo(422);
            inicial = campoHtml(sessao.propor(PEDIDO_SIMULAR).body(), "referencia");
            assertThat(sessao.post("/confirmar", "referencia=" + inicial).statusCode()).isEqualTo(200);
            clearInvocations(rde);
            referencia = campoHtml(sessao.post("/retomar", pedido).body(), "referencia");
            assertThat(sessao.post("/limpar", "").body()).contains("Premissas limpas");
            assertThat(sessao.post("/confirmar", "referencia=" + referencia).statusCode()).isEqualTo(409);
            assertThat(sessao.post("/retomar", pedido).statusCode()).isEqualTo(422);
            verifyNoInteractions(rde);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "CONVERSA_CHROME", matches = ".+")
    @Timeout(120)
    void evidenciaConversaWeb(@TempDir Path destino) throws Exception {
        var pasta = System.getenv("CONVERSA_EVIDENCIAS_DIR");
        assertThat(pasta).isNotBlank();
        var saida = Files.createDirectories(Path.of(pasta)).toAbsolutePath();
        var identidadeWeb = new IdentidadeMcpFixture(destino.resolve("tls"));
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
        var simulada = jornadaComProposta("simular_desconto_duplicatas", argumentosWebSimular("agenda-fixture").toString())
                .executar(PEDIDO_SIMULAR, URI.create(recurso), token, identidade.tls, p -> true);
        var liquido = json.readTree(simulada).path("custos").path("valorLiquidoEstimado").asString();
        var simuladaComNovaTaxa = jornadaComProposta("simular_desconto_duplicatas",
                argumentosWebSimular("agenda-fixture").put("taxaDescontoMensal", "0.01").toString())
                .executar(PEDIDO_SIMULAR, URI.create(recurso), token, identidade.tls, p -> true);
        var liquidoComNovaTaxa = json.readTree(simuladaComNovaTaxa).path("custos").path("valorLiquidoEstimado").asString();
        assertThat(liquido).isEqualTo("282.16");
        assertThat(liquidoComNovaTaxa).isNotBlank().isNotEqualTo(liquido);
        clearInvocations(rde);
        try (var agente = iniciarConversa(identidadeWeb)) {
            var base = "https://127.0.0.1:" + agente.getEnvironment().getRequiredProperty("local.server.port");
            var roteiro = Path.of("../docs/evidencias/interface-conversacional/capturar.mjs").toAbsolutePath();
            var comando = new ProcessBuilder("node", roteiro.toString(), destino.toString(), base,
                    identidadeWeb.impressaoChaveTls, PEDIDO_SIMULAR, PEDIDO_PLANEJAR, PEDIDO_AMBIGUO, PEDIDO_BLOQUEADO,
                    liquido, PEDIDO_RETOMAR, liquidoComNovaTaxa)
                    .redirectErrorStream(true).redirectOutput(destino.resolve("chrome.log").toFile());
            comando.environment().put("CONVERSA_FIXTURE_SENHA", SENHA_FIXTURE);
            var processo = comando.start();
            try {
                assertThat(processo.waitFor(90, TimeUnit.SECONDS)).isTrue();
                assertThat(processo.exitValue()).withFailMessage(() -> lerSaidaChrome(destino)).isZero();
            } finally {
                if (processo.isAlive()) {
                    processo.destroyForcibly();
                }
            }
            verify(rde, times(3)).listarAgendas(PRIMEIRA_PAGINA);
            verify(rde, times(3)).consultarAgenda("agenda", PRIMEIRA_PAGINA);
            verify(rde, times(3)).consultarCarteira("agenda", "carteira");
            for (var item : iudsPainel()) {
                verify(rde, times(item.equals(IUD) ? 3 : 1)).consultarDuplicata("agenda", "carteira", item, null, PRIMEIRA_PAGINA);
            }
            verifyNoMoreInteractions(rde);
            SessaoAgenteFixture.exportarWeb(agente, destino);
            Path snapshot;
            try (var arquivos = Files.find(destino, 2, (arquivo, atributos) ->
                    atributos.isRegularFile() && arquivo.getFileName().toString().equals("snapshot.openmetrics"))) {
                snapshot = arquivos.findFirst().orElseThrow();
            }
            var metricas = Files.readAllLines(snapshot);
            assertThat(metricas).anyMatch(linha -> linha.startsWith(
                    "ia_guardrails_bloqueios_total{jornada=\"financeira\",motivo=\"abstencao\"} 1"));
            assertThat(metricas).anyMatch(linha -> linha.startsWith(
                    "ia_guardrails_bloqueios_total{jornada=\"financeira\",motivo=\"confirmacao_cancelada\"} 1"));
            Files.copy(snapshot, saida.resolve("snapshot.openmetrics"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            for (var tela : List.of("conversa", "revisao-simulacao", "simulacao", "revisao-planejamento", "planejamento",
                    "esclarecimento", "cancelamento", "bloqueio", "retomada-contexto", "retomada-revisao", "retomada-resultado")) {
                Files.copy(destino.resolve(tela + ".png"), saida.resolve(tela + ".png"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static String lerSaidaChrome(Path destino) {
        try {
            return Files.readString(destino.resolve("chrome.log"));
        } catch (IOException falha) {
            return "Log da captura indisponível.";
        }
    }

    private ConfigurableApplicationContext iniciarConversa(IdentidadeMcpFixture identidadeWeb) throws JOSEException {
        var credencial = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO + " " + ESCOPO_PLANEJAMENTO);
        var propriedades = new java.util.HashMap<String, Object>();
        identidadeWeb.propriedades().forEach((chave, valor) -> {
            if (chave.startsWith("server.")) {
                propriedades.put(chave, valor);
            }
        });
        propriedades.put("server.port", 0);
        propriedades.put("spring.autoconfigure.exclude", "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration");
        propriedades.put("agente.mcp.recurso", recurso);
        propriedades.put("AGENTE_WEB_MCP_ACCESS_TOKEN", credencial);
        propriedades.put("AGENTE_WEB_USUARIO", "analista-web");
        propriedades.put("AGENTE_WEB_SENHA_HASH", new BCryptPasswordEncoder(10).encode(SENHA_FIXTURE));
        var sim = argumentosWebSimular("agenda-fixture");
        var bloqueada = argumentosWebSimular("agenda-alheia");
        var plano = argumentosPlanejamento("380.00", "60");
        var uso = ChatResponseMetadata.builder().usage(new DefaultUsage(480, 32)).build();
        return SessaoAgenteFixture.iniciarWeb(propriedades, prompt -> {
            var pedido = prompt.getUserMessage().getText();
            assertThat(pedido).doesNotContain(credencial);
            if (pedido.equals(PEDIDO_AMBIGUO)) {
                return new ChatResponse(List.of(), uso);
            }
            var argumentos = switch (pedido) {
                case String texto when texto.equals(PEDIDO_SIMULAR) -> sim;
                case String texto when texto.equals(PEDIDO_PLANEJAR) -> plano;
                case String texto when texto.equals(PEDIDO_BLOQUEADO) -> bloqueada;
                default -> {
                    var envelope = json.readTree(pedido);
                    var ajuste = envelope.path("pedido").asString();
                    assertThat(ajuste).isIn(PEDIDO_RETOMAR, PEDIDO_OUTRO_RECORTE);
                    var anteriores = (ObjectNode) envelope.path("premissasAnteriores");
                    assertThat(anteriores).isEqualTo(sim);
                    assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks())
                            .extracting(callback -> callback.getToolDefinition().name())
                            .containsExactly("simular_desconto_duplicatas");
                    var novas = anteriores.deepCopy().put("taxaDescontoMensal", "0.01");
                    if (ajuste.equals(PEDIDO_OUTRO_RECORTE)) {
                        novas.putArray("iuds").add(OUTRO_IUD);
                    }
                    yield novas;
                }
            };
            var chamada = new AssistantMessage.ToolCall("fixture", "function",
                    argumentos == plano ? PlanejarFinanciamentoMcp.NOME : "simular_desconto_duplicatas", argumentos.toString());
            return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                    .toolCalls(List.of(chamada)).build())), uso);
        }, identidade.tls);
    }

    private ObjectNode argumentosWebSimular(String agenda) {
        return argumentos(agenda).put("taxaDescontoMensal", "0.02").put("tarifa", "10.00");
    }

    private static String campoHtml(String html, String nome) {
        var campo = Pattern.compile("name=\"" + nome + "\" value=\"([^\"]+)\"").matcher(html);
        assertThat(campo.find()).as("campo %s presente na interface", nome).isTrue();
        return campo.group(1);
    }

    private static final class NavegadorConversa {
        private final String base;
        private final HttpClient http;
        private String csrf;
        private String paginaInicial;

        NavegadorConversa(String base, SSLContext tls) {
            this.base = base;
            http = HttpClient.newBuilder().sslContext(tls).cookieHandler(new CookieManager())
                    .connectTimeout(Duration.ofSeconds(5)).build();
        }

        HttpResponse<String> entrar() throws Exception {
            var login = enviar(HttpRequest.newBuilder(URI.create(base + "/conversa/entrar")).GET().build());
            csrf = campoHtml(login.body(), "_csrf");
            var entrada = post("/entrar", "username=analista-web&password=" + codificar(SENHA_FIXTURE));
            assertThat(entrada.statusCode()).isEqualTo(302);
            var portal = enviar(HttpRequest.newBuilder(URI.create(base + "/conversa")).GET().build());
            assertThat(portal.statusCode()).isEqualTo(200);
            assertThat(portal.headers().firstValue("cache-control").orElseThrow()).contains("no-store");
            csrf = campoHtml(portal.body(), "_csrf");
            paginaInicial = portal.body();
            return entrada;
        }

        HttpResponse<String> propor(String pedido) throws Exception {
            return post("/propor", "pedido=" + codificar(pedido));
        }

        HttpResponse<String> post(String rota, String campos) throws Exception {
            return enviar(formulario(rota, comCsrf(campos)).build());
        }

        String comCsrf(String campos) {
            return "_csrf=" + codificar(csrf) + (campos.isEmpty() ? "" : "&" + campos);
        }

        HttpRequest.Builder formulario(String rota, String corpo) {
            return HttpRequest.newBuilder(URI.create(base + "/conversa" + rota)).timeout(Duration.ofSeconds(40))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(corpo));
        }

        HttpResponse<String> enviar(HttpRequest req) throws Exception {
            return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        private static String codificar(String valor) {
            return URLEncoder.encode(valor, StandardCharsets.UTF_8);
        }
    }

    @Test
    void evidenciaResumoFinanceiro(@TempDir Path destino) throws Exception {
        var diretorio = System.getenv("RESUMO_FINANCEIRO_EVIDENCIAS_DIR");
        var saida = diretorio == null ? destino : Files.createDirectories(Path.of(diretorio));
        fotografiaAutorizada();

        var comTarifaZero = resumoSimulacao(argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02").put("tarifa", "0.00"));
        assertThat(comTarifaZero.mensagens()).startsWith("Simulação — Líquido estimado de R$ 9.627,35")
                .contains("Saldo remanescente: R$ 10.000,00", "Desconto: R$ 300,00", "IOF: R$ 72,65", "Tarifa: R$ 0,00",
                        "Duplicatas selecionadas na triagem: 1", "Fotografia da Agenda em 10/01/2026");
        var semTarifa = resumoSimulacao(argumentos("agenda-fixture").put("taxaDescontoMensal", "0.02").putNull("tarifa"));
        assertThat(semTarifa.mensagens()).startsWith("Simulação — Líquido estimado indisponível")
                .contains("Motivos: tarifa desconhecida", "Antecipação antes de IOF e tarifa: R$ 9.700,00", "IOF: R$ 72,65")
                .doesNotContain("Tarifa: R$", "Líquido estimado de R$");
        assertThat(json.readTree(semTarifa.resultados().getFirst()).path("custos").has("valorLiquidoEstimado")).isFalse();

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
        var credencial = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO_PLANEJAMENTO);
        var pedido = argumentosPlanejamento("800.00", "60");
        var jornada = new JornadaSimulacao(prompt -> { throw new AssertionError("Pedido JSON não usa modelo."); });
        var insuficiente = executarComResumo(jornada, pedido.toString(), PlanejarFinanciamentoMcp.NOME, credencial,
                () -> verificarLeiturasDoPainel(iudsPainel()));
        assertThat(insuficiente.mensagens()).startsWith("Planejamento — Meta não atingida no recorte")
                .contains("Meta de líquido: R$ 800,00", "Melhor líquido admissível no recorte: R$ 486,87",
                        "Falta para a meta: R$ 313,13", "Duplicatas na composição de diagnóstico: 3",
                        "Elegíveis fora da composição: 1",
                        "Teto informado por Sacado: 60% do nominal da composição", "Fotografia da Agenda em 10/06/2026");
        var semComposicao = executarComResumo(jornada, argumentosPlanejamento("380.00", "40").toString(),
                PlanejarFinanciamentoMcp.NOME, credencial, () -> verificarLeiturasDoPainel(iudsPainel()));
        assertThat(semComposicao.mensagens()).contains("nenhuma composição respeitou o teto de concentração por Sacado")
                .doesNotContain("Falta para a meta", "Líquido estimado", "Melhor líquido admissível");

        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO));
        var bloqueada = executarComResumo(jornada, pedido.toString(), PlanejarFinanciamentoMcp.NOME, credencial,
                () -> verificarLeiturasDoPainel(iudsPainel().subList(0, 2)));
        assertThat(bloqueada.mensagens()).isEqualTo("Consulta financeira interrompida\n"
                + "Agenda indisponível para esta solicitação." + System.lineSeparator());
        assertThat(json.readTree(bloqueada.resultados().getFirst()).path("codigo").asString()).isEqualTo("AGENDA_INACESSIVEL");

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, true);
        var indeterminada = executarComResumo(jornada, pedido.toString(), PlanejarFinanciamentoMcp.NOME, credencial,
                () -> verificarLeiturasDoPainel(iudsPainel()));
        assertThat(indeterminada.mensagens()).contains("Dados insuficientes para concluir", "saldo remanescente desconhecido")
                .doesNotContain("Líquido estimado", "Falta para a meta", "Melhor líquido admissível");

        var cenarios = Map.of("simulacao-calculada", comTarifaZero, "simulacao-sem-liquido", semTarifa,
                "planejamento-insuficiente", insuficiente, "consulta-bloqueada", bloqueada);
        for (var cenario : cenarios.entrySet()) {
            var texto = cenario.getValue().mensagens();
            assertThat(texto).doesNotContain(token, credencial, CNPJ_FINANCIADOR, CNPJ_SACADOR, CNPJ_SACADO, RECIBO, IUD,
                    "agenda-fixture");
            Files.writeString(saida.resolve(cenario.getKey() + ".txt"), texto);
        }
    }

    private SessaoAgenteFixture.Saida resumoSimulacao(ObjectNode proposta) {
        var ferramenta = "simular_desconto_duplicatas";
        var iud = proposta.path("iuds").path(0).asString();
        var modelo = mock(ChatModel.class);
        when(modelo.call(any(Prompt.class))).thenReturn(SessaoAgenteFixture.proposta(proposta.toString()));
        var saida = executarComResumo(new JornadaSimulacao(modelo), "Simule os valores com as premissas da fixture.",
                ferramenta, token, () -> verificarLeiturasDoPainel(List.of(iud)));
        verify(modelo, times(2)).call(any(Prompt.class));
        verifyNoMoreInteractions(modelo);
        return saida;
    }

    private SessaoAgenteFixture.Saida executarComResumo(JornadaSimulacao jornada, String pedido, String ferramenta,
            String credencial, Runnable verificarLeituras) {
        clearInvocations(rde);
        var uri = URI.create(recurso);
        var semResumo = SessaoAgenteFixture.executarAvulso(jornada, pedido, ferramenta, uri, credencial, identidade.tls,
                proposta -> { verifyNoInteractions(rde); return true; }, false);
        verificarLeituras.run();
        clearInvocations(rde);
        var comResumo = SessaoAgenteFixture.executarAvulso(jornada, pedido, ferramenta, uri, credencial, identidade.tls,
                proposta -> { verifyNoInteractions(rde); return true; }, true);
        verificarLeituras.run();
        assertThat(semResumo.mensagens()).isEmpty();
        assertThat(comResumo.resultados()).hasSize(1).isEqualTo(semResumo.resultados());
        return comResumo;
    }

    @Test
    void evidenciaPlanejamentoParaPainel(@TempDir Path destino) throws Exception {
        var credencial = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO_PLANEJAMENTO);
        var ferramenta = listarFerramentas(credencial).get(0);
        assertThat(ferramenta.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
        var vencida = configurarPainelComInelegivel(rde, RECIBO, CNPJ_SACADOR);

        var argumentos = argumentosPlanejamento("380.00", "60");
        var argumentosAtendido = argumentos.deepCopy();
        argumentosAtendido.withArray("iuds").add(vencida);
        var atendido = dadosPlanejamento(credencial, argumentosAtendido, ferramenta, false);
        assertThat(atendido.path("estado").asString()).isEqualTo("ATENDIDO");
        assertThat(atendido.path("composicao").path("valorLiquidoEstimado").asString()).isEqualTo("387.50");
        assertThat(atendido.path("composicao").path("concentracaoPorSacado"))
                .extracting(grupo -> grupo.path("participacaoPercentual").asString()).containsExactly("50.00", "25.00", "25.00");
        assertThat(atendido.path("composicao").path("duplicatas")).hasSize(3);
        assertThat(atendido.path("recorte").path("quantidadeNaCarteira").asInt()).isEqualTo(6);
        assertThat(atendido.path("exclusoes").get(0).path("iud").asString()).isEqualTo(vencida);
        assertThat(atendido.path("exclusoes").get(0).path("motivo").asString()).isEqualTo("INELEGIVEL");
        assertThat(atendido.path("exclusoes").get(0).path("detalhes").get(0).asString())
                .isEqualTo("VENCIMENTO_ANTERIOR_A_REFERENCIA");
        var iuds = new ArrayList<>(iudsPainel());
        iuds.add(vencida);
        verificarLeiturasDoPainel(iuds);

        clearInvocations(rde);
        var ambos = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO + " " + ESCOPO_PLANEJAMENTO);
        var natural = "Quero receber ao menos R$ 380 líquidos na agenda-fixture com os IUDs " + String.join(", ", iuds)
                + ". Taxa mensal 0%, IOF do regime geral PJ, tarifa de R$ 10, teto por Sacado de 60% "
                + "e vencimento máximo individual de 30 dias corridos.";
        var resultadoNatural = jornadaComProposta(PlanejarFinanciamentoMcp.NOME, argumentosAtendido.toString())
                .planejar(natural, URI.create(recurso), ambos, identidade.tls, proposta -> {
                    assertThat(json.readTree(proposta)).isEqualTo(argumentosAtendido);
                    verifyNoInteractions(rde);
                    return true;
                });
        assertThat(json.readTree(resultadoNatural)).isEqualTo(atendido);
        verificarLeiturasDoPainel(iuds);

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);

        var insuficiente = dadosPlanejamento(credencial, argumentosPlanejamento("800.00", "60"), ferramenta, false);
        assertThat(insuficiente.path("estado").asString()).isEqualTo("INSUFICIENTE_NO_RECORTE");
        assertThat(insuficiente.path("diagnostico").path("melhorComposicao").path("valorLiquidoEstimado").asString()).isEqualTo("486.87");
        assertThat(insuficiente.path("diagnostico").path("faltaParaAlvo").asString()).isEqualTo("313.13");

        var concentracao = dadosPlanejamento(credencial, argumentosPlanejamento("380.00", "40"), ferramenta, false);
        assertThat(concentracao.path("motivo").asString()).isEqualTo("CONCENTRACAO_EXCEDIDA");
        assertThat(concentracao.has("diagnostico")).isFalse();

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, true);
        var indeterminado = dadosPlanejamento(credencial, argumentos, ferramenta, false);
        assertThat(indeterminado.path("estado").asString()).isEqualTo("INDETERMINADO");
        assertThat(indeterminado.has("composicao")).isFalse();
        assertThat(indeterminado.path("exclusoes").get(0).path("detalhes"))
                .extracting(JsonNode::asString).contains("SALDO_REMANESCENTE_DESCONHECIDO");

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO));
        var bloqueado = dadosPlanejamento(credencial, argumentos, ferramenta, true);
        assertThat(bloqueado.path("codigo").asString()).isEqualTo("AGENDA_INACESSIVEL");
        assertThat(bloqueado.propertyNames()).containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        verificarLeiturasDoPainel(iudsPainel().subList(0, 2));
        var diretorio = System.getenv("PLANEJAMENTO_EVIDENCIAS_DIR");
        var saida = diretorio == null ? destino : Files.createDirectories(Path.of(diretorio));
        var cenarios = Map.of("atendido", atendido, "insuficiente", insuficiente, "concentracao-excedida", concentracao,
                "indeterminado", indeterminado, "consulta-bloqueada", bloqueado);
        for (var cenario : cenarios.entrySet()) {
            Files.writeString(saida.resolve("planejamento-" + cenario.getKey() + ".json"),
                    json.writerWithDefaultPrettyPrinter().writeValueAsString(cenario.getValue()));
        }
    }

    @Test
    void planejamentoPreservaIndisponibilidadeERejeitaFotografiaDivergente() throws Exception {
        var pedido = argumentosPlanejamento("380.00", "60");
        when(rde.listarAgendas(PRIMEIRA_PAGINA)).thenReturn(pagina(
                List.of(new Agenda("agenda", RECIBO, "Fixture", EstadoAgenda.EM_PROCESSAMENTO, REFERENCIA))));
        assertThat(codigo(resultadoMcp(comEscopoPlanejamento(chamadaPlanejamento(pedido))))).isEqualTo("NAO_DISPONIVEL");
        verify(rde).listarAgendas(PRIMEIRA_PAGINA);
        verifyNoMoreInteractions(rde);

        reset(rde);
        configurarPainel(rde, RECIBO, CNPJ_SACADOR, false);
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA)).thenReturn(
                new BuscaDuplicata(pagina(List.of()), new Fotografia(REFERENCIA, REFERENCIA, VersaoFotografia.VERSIONADA)));
        var divergente = resultadoMcp(comEscopoPlanejamento(chamadaPlanejamento(pedido)));
        assertThat(codigo(divergente)).isEqualTo("RESPOSTA_INCOMPATIVEL");
        assertThat(divergente.path("structuredContent").propertyNames()).containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        verificarLeiturasDoPainel(iudsPainel().subList(0, 2));
    }

    private void verificarLeiturasDoPainel(List<String> iuds) {
        var ordem = inOrder(rde);
        ordem.verify(rde).listarAgendas(PRIMEIRA_PAGINA);
        ordem.verify(rde).consultarAgenda("agenda", PRIMEIRA_PAGINA);
        ordem.verify(rde).consultarCarteira("agenda", "carteira");
        for (var iud : iuds) ordem.verify(rde).consultarDuplicata("agenda", "carteira", iud, null, PRIMEIRA_PAGINA);
        verifyNoMoreInteractions(rde);
    }

    private JsonNode dadosPlanejamento(String credencial, ObjectNode entrada, JsonNode ferramenta, boolean erro) throws Exception {
        var resposta = resultadoMcp(chamadaPlanejamento(entrada).header("Authorization", "Bearer " + credencial));
        assertThat(resposta.path("isError").asBoolean()).isEqualTo(erro);
        var dados = resposta.path("structuredContent");
        assertThat(json.readTree(resposta.path("content").get(0).path("text").asString())).isEqualTo(dados);
        var schema = McpJsonDefaults.getMapper().readValue(ferramenta.path("outputSchema").toString(),
                new TypeRef<Map<String, Object>>() { });
        var validacao = McpJsonDefaults.getSchemaValidator().validate(schema, dados);
        assertThat(validacao.valid()).as("Schema de saída: %s", validacao.errorMessage()).isTrue();
        clearInvocations(rde);
        var saidaCli = new JornadaSimulacao(prompt -> { throw new AssertionError("JSON não usa modelo."); })
                .planejar(entrada.toString(), URI.create(recurso), credencial, identidade.tls, proposta -> {
                    assertThat(json.readTree(proposta)).isEqualTo(entrada);
                    verifyNoInteractions(rde);
                    return true;
                });
        assertThat(json.readTree(saidaCli)).isEqualTo(dados);
        return dados;
    }

    private JsonNode listarFerramentas(String credencial) throws Exception {
        return resultadoMcp(post(ENDPOINT, mensagemMcp("tools/list", json.createObjectNode()))
                .header("Authorization", "Bearer " + credencial)).path("tools");
    }

    private HttpRequest.Builder comEscopoPlanejamento(HttpRequest.Builder pedido) throws JOSEException {
        return pedido.header("Authorization", "Bearer " + assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO_PLANEJAMENTO));
    }

    private ObjectNode argumentosPlanejamento(String alvo, String teto) {
        var pedido = json.createObjectNode().put("referenciaAgenda", "agenda-fixture").put("valorAlvoLiquido", alvo)
                .put("taxaDescontoMensal", "0").put("enquadramentoIof", "REGIME_GERAL_PJ").put("tarifa", "10.00")
                .put("concentracaoNominalMaximaPorSacado", teto).put("prazoMaximoDiasCorridos", 30);
        var iuds = pedido.putArray("iuds");
        iudsPainel().forEach(iuds::add);
        return pedido;
    }

    private HttpRequest.Builder chamadaPlanejamento(ObjectNode argumentos) {
        return post(ENDPOINT, mensagemMcp("tools/call", json.createObjectNode()
                .put("name", PlanejarFinanciamentoMcp.NOME).set("arguments", argumentos)));
    }

    @Test
    void rejeitaArgumentosForaDoContratoAntesDeConsultarRde(CapturedOutput logs) throws Exception {
        var identidadeForjada = argumentos("agenda-fixture").put("cnpjSacador", CNPJ_SACADOR);
        var campoForjado = "marcador-campo-forjado-fixture";
        identidadeForjada.put(campoForjado, SUJEITO);
        var taxaNumerica = argumentos("agenda-fixture").put("taxaDescontoMensal", 0.02);
        var semTarifa = argumentos("agenda-fixture");
        semTarifa.remove("tarifa");
        var duplicados = argumentos("agenda-fixture");
        duplicados.putArray("iuds").add(IUD).add(IUD);
        var excesso = argumentos("agenda-fixture");
        var iuds = excesso.putArray("iuds");
        for (int i = 1; i <= 11; i++) {
            iuds.add(String.format("%020d", i));
        }
        for (var invalido : List.of(identidadeForjada, taxaNumerica, semTarifa, duplicados, excesso,
                argumentos("agenda-fixture").put("tarifa", "1.001"))) {
            var resultado = resultadoMcp(bearer(chamada(invalido)));
            assertThat(resultado.path("isError").asBoolean()).isTrue();
            assertThat(codigo(resultado)).isEqualTo("PARAMETROS_INVALIDOS");
            assertThat(resultado.toString()).doesNotContain(campoForjado);
        }
        assertThat(logs.getAll()).doesNotContain(campoForjado);
        verifyNoInteractions(rde);
    }

    @Test
    void rejeitaEnvelopeAmbiguoAntesDeConsultarRde(CapturedOutput logs) throws Exception {
        var corpo = mensagemMcp("tools/call", json.createObjectNode()
                .put("name", "simular_desconto_duplicatas").set("arguments", argumentos("agenda-fixture")));
        var marcador = "campo-ficticio-de-teste";
        var duplicado = corpo.replace("\"tarifa\":", "\"" + marcador + "\":null,\"" + marcador + "\":null,\"tarifa\":");
        for (var invalido : List.of(corpo + "{}", duplicado)) {
            var resposta = enviar(bearer(post(ENDPOINT, invalido)));
            assertThat(resposta.statusCode()).isEqualTo(400);
            assertThat(resposta.body()).doesNotContain(marcador, "agenda-fixture");
        }
        assertThat(logs.getAll()).doesNotContain(marcador, "agenda-fixture");
        verifyNoInteractions(rde);
    }

    @ParameterizedTest(name = "arguments {0}")
    @ValueSource(strings = {"ausente", "nulo"})
    void rejeitaArgumentosAusentesOuNulosAntesDeConsultarRde(String caso) throws Exception {
        var parametros = json.createObjectNode().put("name", "simular_desconto_duplicatas");
        if ("nulo".equals(caso)) {
            parametros.putNull("arguments");
        }
        var resultado = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/call", parametros))));
        assertThat(resultado.path("isError").asBoolean()).isTrue();
        assertThat(codigo(resultado)).isEqualTo("PARAMETROS_INVALIDOS");
        assertThat(resultado.path("structuredContent").path("mensagem").asString())
                .isEqualTo("Envie os argumentos da ferramenta.");
        verifyNoInteractions(rde);
    }

    @Test
    void simulaComPrecisaoDecimalEFotografiaDoRecorteProvisionado() throws Exception {
        var fotografia = fotografiaAutorizada();
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of()), fotografia));
        var argumentos = argumentos("agenda-fixture");
        argumentos.putArray("iuds").add(IUD).add(OUTRO_IUD);
        var resultado = resultadoMcp(bearer(chamada(argumentos)).header("X-CNPJ-Sacador", "AB12CD34000290"));
        assertThat(resultado.path("isError").asBoolean()).isFalse();
        var dados = resultado.path("structuredContent");
        assertThat(dados.path("estado").asString()).isEqualTo("CALCULADA");
        assertThat(dados.path("referenciaAgenda").asString()).isEqualTo("agenda-fixture");
        assertThat(dados.path("fotografia").path("referenciaEm").asString()).isEqualTo(REFERENCIA.toString());
        assertThat(dados.path("exclusoes").path(0).path("motivo").asString()).isEqualTo("AUSENTE_NA_FOTOGRAFIA");
        assertThat(dados.path("desconto").path("taxaDescontoMensal").asString())
                .isEqualTo("0.020000000000000000000000000001");
        assertThat(dados.path("desconto").path("encargoFinanceiroTotal").asString()).isEqualTo("300.00");
        assertThat(dados.path("desconto").path("valorAntecipadoTotalAntesDeTributosETarifas").asString()).isEqualTo("9700.00");
        assertThat(dados.path("custos").path("iof").path("valorTotal").asString()).isEqualTo("72.65");
        assertThat(dados.path("custos").path("valorLiquidoEstimado").asString()).isEqualTo("9617.35");
        assertThat(dados.toString()).doesNotContain(CNPJ_SACADO, CNPJ_SACADOR, RECIBO);
        assertThat(json.readTree(resultado.path("content").path(0).path("text").asString())).isEqualTo(dados);
        var ferramentas = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/list", json.createObjectNode()))));
        var schema = McpJsonDefaults.getMapper().readValue(ferramentas.path("tools").path(0).path("outputSchema").toString(),
                new TypeRef<Map<String, Object>>() { });
        var validacao = McpJsonDefaults.getSchemaValidator().validate(schema, dados);
        assertThat(validacao.valid()).as("Validação do schema de saída: %s", validacao.errorMessage()).isTrue();
        var leituras = inOrder(rde);
        leituras.verify(rde).listarAgendas(PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarAgenda("agenda", PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarCarteira("agenda", "carteira");
        leituras.verify(rde).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA);
        verifyNoMoreInteractions(rde);
    }

    @Test
    void distingueTarifaZeroDeDesconhecida() throws Exception {
        fotografiaAutorizada();
        var desconhecida = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").putNull("tarifa"))))
                .path("structuredContent").path("custos");
        assertThat(desconhecida.path("valorAposIofAntesDeTarifa").asString()).isEqualTo("9627.35");
        assertThat(desconhecida.has("valorLiquidoEstimado")).isFalse();
        assertThat(desconhecida.path("motivosSemLiquido").path(0).asString()).isEqualTo("TARIFA_DESCONHECIDA");
        var zero = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").put("tarifa", "0.00"))))
                .path("structuredContent").path("custos");
        assertThat(zero.path("tarifa").asString()).isEqualTo("0.00");
        assertThat(zero.path("valorLiquidoEstimado").asString()).isEqualTo("9627.35");
    }

    @ParameterizedTest
    @ValueSource(strings = {"fotografia", "desconto"})
    void schemaExigeDadosInternosDoResultadoCalculado(String campo) throws Exception {
        fotografiaAutorizada();
        var resposta = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").putNull("tarifa"))));
        var calculada = (ObjectNode) resposta.path("structuredContent");
        var contrato = new ClienteMcpFinanciamento().descobrir(URI.create(recurso), token, identidade.tls);
        var validador = McpJsonDefaults.getSchemaValidator();
        assertThat(calculada.path("estado").asString()).isEqualTo("CALCULADA");
        assertThat(calculada.path("custos").has("valorLiquidoEstimado")).isFalse();
        assertThat(validador.validate(contrato.saida(), calculada).valid()).isTrue();

        calculada.remove("custos");
        assertThat(validador.validate(contrato.saida(), calculada).valid()).isTrue();

        calculada.putObject(campo);
        assertThat(validador.validate(contrato.saida(), calculada).valid()).isFalse();
    }

    @Test
    void preservaEstadosSemCalculoComSeusMotivos() throws Exception {
        var fotografia = fotografiaAutorizada();
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of()), fotografia));
        var ausente = argumentos("agenda-fixture");
        ausente.putArray("iuds").add(OUTRO_IUD);
        var semItens = resultadoMcp(bearer(chamada(ausente))).path("structuredContent");
        assertThat(semItens.path("estado").asString()).isEqualTo("SEM_ITENS");
        assertThat(semItens.path("exclusoes").path(0).path("motivo").asString()).isEqualTo("AUSENTE_NA_FOTOGRAFIA");
        assertThat(resumoSimulacao(ausente).mensagens()).contains("Nenhuma Duplicata selecionada", "Duplicata ausente da fotografia")
                .doesNotContain("Líquido estimado", "Saldo remanescente: R$");

        var impedida = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").put("taxaDescontoMensal", "10"))))
                .path("structuredContent");
        assertThat(impedida.path("estado").asString()).isEqualTo("IMPEDIDA");
        assertThat(impedida.path("impedimentos").path(0).path("motivos").path(0).asString())
                .isEqualTo("VALOR_ANTECIPADO_NAO_POSITIVO");
        assertThat(resumoSimulacao(argumentos("agenda-fixture").put("taxaDescontoMensal", "10")).mensagens())
                .contains("Simulação impedida", "a antecipação ficou em zero ou abaixo").doesNotContain("Líquido estimado");

        var desconhecida = new Medida(EstadoMedida.DESCONHECIDO, null);
        var medidas = new MedidasFinanceiras(desconhecida, desconhecida, desconhecida, desconhecida);
        var nominal = new BigDecimal("10000.00");
        var unidade = new Unidade(LocalDate.of(2026, 2, 24), 1, nominal, medidas);
        var item = new Duplicata(IUD, CNPJ_SACADO, nominal, unidade, medidas);
        when(rde.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of(item)), fotografia));
        var indeterminada = resultadoMcp(bearer(chamada(argumentos("agenda-fixture")))).path("structuredContent");
        assertThat(indeterminada.path("estado").asString()).isEqualTo("INDETERMINADA");
        assertThat(indeterminada.path("impedimentos").path(0).path("motivos").path(0).asString())
                .isEqualTo("SALDO_REMANESCENTE_DESCONHECIDO");
        assertThat(resumoSimulacao(argumentos("agenda-fixture")).mensagens())
                .contains("Dados insuficientes para concluir", "saldo remanescente desconhecido").doesNotContain("Líquido estimado");
        for (var semCalculo : List.of(semItens, impedida, indeterminada)) {
            assertThat(semCalculo.propertyNames()).doesNotContain("desconto", "custos");
        }
    }

    @Test
    void falhaRdeNoSegundoIudSaiSemResultadoParcial() throws Exception {
        fotografiaAutorizada();
        var argumentos = argumentos("agenda-fixture");
        argumentos.putArray("iuds").add(IUD).add(OUTRO_IUD);
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.TIMEOUT));

        var revogada = resultadoMcp(bearer(chamada(argumentos)));
        var alheia = resultadoMcp(bearer(chamada(argumentos("agenda-alheia"))));
        assertThat(revogada).isEqualTo(alheia);
        var timeout = resultadoMcp(bearer(chamada(argumentos)));
        assertThat(timeout.path("isError").asBoolean()).isTrue();
        assertThat(codigo(timeout)).isEqualTo("TIMEOUT");
        assertThat(timeout.path("structuredContent").propertyNames())
                .containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        verify(rde, times(2)).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
        verify(rde, times(2)).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA);
    }

    @Test
    void encerraJornadaNoOrcamentoDeQuinzeLeiturasSemResultadoParcial() throws Exception {
        when(rde.listarAgendas(any(Paginacao.class))).thenAnswer(chamada -> {
            Paginacao pagina = chamada.getArgument(0);
            return new Pagina<>(List.of(new Agenda("outra", "t".repeat(20), "Fixture", EstadoAgenda.DISPONIVEL, REFERENCIA)),
                    pagina, 400, 16, REFERENCIA);
        });
        var resultado = resultadoMcp(bearer(chamada(argumentos("agenda-fixture"))));
        assertThat(resultado.path("isError").asBoolean()).isTrue();
        assertThat(codigo(resultado)).isEqualTo("LIMITE_ATINGIDO");
        assertThat(resultado.path("structuredContent").propertyNames())
                .containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        for (int pagina = 1; pagina <= 15; pagina++) {
            verify(rde).listarAgendas(new Paginacao(pagina, 25));
        }
        verifyNoMoreInteractions(rde);
    }

    @Test
    void naoRegistraPayloadJsonComDebugNoPacoteDoSdk(CapturedOutput logs) throws Exception {
        assertThat(LoggerFactory.getLogger("io.modelcontextprotocol.spec").isDebugEnabled()).isTrue();
        var marcador = "marcador-payload-mcp-fixture";
        var corpo = INICIALIZAR.replace("\"name\":\"fixture\"", "\"name\":\"" + marcador + "\"");
        var resposta = enviar(bearer(post(ENDPOINT, corpo)));
        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(resposta.body()).path("result").path("protocolVersion").asString())
                .isEqualTo("2025-11-25");
        assertThat(logs.getAll()).doesNotContain(marcador);
    }

    @Test
    void exigeTokenDoEmissorRecursoEComValidadeEScopo() throws Exception {
        var futuro = Instant.now().plusSeconds(600);
        int separadorAssinatura = token.lastIndexOf('.');
        var assinatura = Base64.getUrlDecoder().decode(token.substring(separadorAssinatura + 1));
        assinatura[0] ^= 1;
        var assinaturaInvalida = token.substring(0, separadorAssinatura + 1)
                + Base64.getUrlEncoder().withoutPadding().encodeToString(assinatura);
        for (var invalido : new String[] {"invalido", assinaturaInvalida,
                assinar("https://outro.example.test", recurso, futuro, ESCOPO),
                assinar(EMISSOR, origem + "/outro", futuro, ESCOPO),
                assinar(EMISSOR, recurso, Instant.now().minusSeconds(300), ESCOPO),
                assinar(EMISSOR, recurso, null, ESCOPO)}) {
            var resposta = enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Bearer " + invalido));
            assertThat(resposta.statusCode()).isEqualTo(401);
            assertThat(resposta.headers().firstValue("WWW-Authenticate").orElseThrow())
                    .contains("error=\"invalid_token\"", origem + METADADOS);
        }
        var semEscopo = assinar(EMISSOR, recurso, futuro, "outro");
        var proibido = enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Bearer " + semEscopo));
        assertThat(proibido.statusCode()).isEqualTo(403);
        assertThat(proibido.headers().firstValue("WWW-Authenticate").orElseThrow()).contains("insufficient_scope");
    }

    @Test
    void validaOrigemRotasEIsolaMonitoramento() throws Exception {
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZAR)).header("Origin", "https://outro.example.test"))
                .statusCode()).isEqualTo(403);
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZAR)).headers("Origin", origem, "Origin", origem))
                .statusCode()).isEqualTo(403);
        assertThat(enviar(pedido(METADADOS).GET().header("Origin", "null")).statusCode()).isEqualTo(403);
        assertThat(enviar(bearer(post(ENDPOINT, PING)).setHeader("MCP-Protocol-Version", "2099-01-01"))
                .statusCode()).isEqualTo(400);
        assertThat(enviar(pedido("/actuator/health").GET()).statusCode()).isEqualTo(200);
        assertThat(enviar(bearer(pedido("/actuator/prometheus").GET())).statusCode()).isEqualTo(401);
        var basico = Base64.getEncoder().encodeToString(("metricas-fixture:" + SENHA_FIXTURE)
                .getBytes(StandardCharsets.UTF_8));
        assertThat(enviar(pedido("/actuator/prometheus").GET().header("Authorization", "Basic " + basico))
                .statusCode()).isEqualTo(200);
        assertThat(enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Basic " + basico))
                .statusCode()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/mcp/", "/mcp/outro", "/mcp;parametro=1", "/%6dcp"})
    void variantesDaRotaNaoContornamAutenticacao(String rota) throws Exception {
        assertThat(enviar(post(rota, INICIALIZAR)).statusCode()).isBetween(400, 499);
    }

    @Test
    void mvcRecusaRotasAlcancadasSemACadeiaDedicada() throws Exception {
        var semFiltros = MockMvcBuilders.webAppContextSetup((WebApplicationContext) contexto).build();
        semFiltros.perform(get(METADADOS).secure(true)).andExpect(status().isNotFound());
        semFiltros.perform(get(ENDPOINT).secure(true)).andExpect(status().isNotFound());
    }

    @Test
    void rejeitaCorpoAcimaDoTetoComOuSemContentLength() throws Exception {
        var tamanhoLimite = PING + " ".repeat(16 * 1024 - PING.length());
        assertThat(enviar(bearer(post(ENDPOINT, tamanhoLimite))).statusCode()).isEqualTo(200);
        var grande = tamanhoLimite + " ";
        assertThat(enviar(bearer(post(ENDPOINT, grande))).statusCode()).isEqualTo(413);
        var fragmentado = post(ENDPOINT, grande).POST(HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream(grande.getBytes(StandardCharsets.UTF_8))));
        assertThat(enviar(bearer(fragmentado)).statusCode()).isEqualTo(413);
    }

    @Test
    void rejeitaTerceiroPostEnquantoDoisCorposEstaoEmLeitura() throws Exception {
        try (var primeira = iniciarCorpoFragmentado(); var segunda = iniciarCorpoFragmentado()) {
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(503));
        }
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(200));
    }

    private SSLSocket iniciarCorpoFragmentado() throws IOException {
        var socket = (SSLSocket) identidade.tls.getSocketFactory().createSocket("127.0.0.1", porta);
        try {
            socket.setSoTimeout(5000);
            socket.startHandshake();
            var requisicao = "POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:" + porta
                    + "\r\nAccept: application/json, text/event-stream\r\nContent-Type: application/json"
                    + "\r\nMCP-Protocol-Version: 2025-11-25\r\nAuthorization: Bearer " + token
                    + "\r\nTransfer-Encoding: chunked\r\n\r\n1\r\n{\r\n";
            socket.getOutputStream().write(requisicao.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private HttpRequest.Builder pedido(String caminho) {
        return HttpRequest.newBuilder(URI.create(origem + caminho)).timeout(Duration.ofSeconds(5));
    }

    private HttpRequest.Builder post(String caminho, String corpo) {
        return pedido(caminho).header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json").header("MCP-Protocol-Version", "2025-11-25")
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
    }

    private HttpRequest.Builder bearer(HttpRequest.Builder pedido) {
        return pedido.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> enviar(HttpRequest.Builder pedido) throws IOException, InterruptedException {
        return http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String assinar(String emissor, String audiencia, Instant expira, String escopo) throws JOSEException {
        return assinar(emissor, audiencia, expira, escopo, SUJEITO);
    }

    private String assinar(String emissor, String audiencia, Instant expira, String escopo, String sujeito) throws JOSEException {
        return identidade.assinar(emissor, audiencia, expira, escopo, sujeito);
    }

    private ObjectNode argumentos(String referencia) {
        var argumentos = json.createObjectNode().put("referenciaAgenda", referencia)
                .put("taxaDescontoMensal", "0.020000000000000000000000000001")
                .put("enquadramentoIof", "REGIME_GERAL_PJ").put("tarifa", "10.00");
        argumentos.putArray("iuds").add(IUD);
        return argumentos;
    }

    private HttpRequest.Builder chamada(ObjectNode argumentos) {
        return post(ENDPOINT, mensagemMcp("tools/call", json.createObjectNode()
                .put("name", "simular_desconto_duplicatas").set("arguments", argumentos)));
    }

    private String mensagemMcp(String metodo, ObjectNode parametros) {
        return json.createObjectNode().put("jsonrpc", "2.0").put("id", 3).put("method", metodo)
                .set("params", parametros).toString();
    }

    private JsonNode resultadoMcp(HttpRequest.Builder pedido) throws Exception {
        var resposta = enviar(pedido);
        assertThat(resposta.statusCode()).isEqualTo(200);
        var envelope = json.readTree(resposta.body());
        assertThat(envelope.has("result")).withFailMessage("Resposta MCP sem resultado: %s", envelope).isTrue();
        return envelope.get("result");
    }

    private static String codigo(JsonNode resultado) {
        return resultado.path("structuredContent").path("codigo").asString();
    }

    private Fotografia fotografiaAutorizada() {
        return fotografiaAutorizada(new BigDecimal("10000.00"), REFERENCIA);
    }

    private Fotografia fotografiaAutorizada(BigDecimal saldo, Instant referenciaFotografia) {
        var fotografia = new Fotografia(referenciaFotografia, referenciaFotografia, VersaoFotografia.VERSIONADA);
        var zero = new Medida(EstadoMedida.COMPROVADO, BigDecimal.ZERO);
        var medidas = new MedidasFinanceiras(new Medida(EstadoMedida.COMPROVADO, saldo), zero, zero, zero);
        when(rde.listarAgendas(PRIMEIRA_PAGINA))
                .thenReturn(pagina(List.of(new Agenda("agenda", RECIBO, "Fixture", EstadoAgenda.DISPONIVEL, referenciaFotografia))));
        when(rde.consultarAgenda("agenda", PRIMEIRA_PAGINA)).thenReturn(new DetalheAgenda("agenda", RECIBO, "Fixture",
                pagina(List.of(new Carteira("carteira", CNPJ_SACADOR, 1, List.of(CNPJ_SACADO))))));
        when(rde.consultarCarteira("agenda", "carteira")).thenReturn(new ResumoCarteira(
                "agenda", "carteira", CNPJ_SACADOR, 1, 1, saldo, medidas, fotografia));
        var unidade = new Unidade(LocalDate.of(2026, 2, 24), 1, saldo, medidas);
        when(rde.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of(new Duplicata(IUD, CNPJ_SACADO, saldo, unidade, medidas))), fotografia));
        return fotografia;
    }

    private static <T> Pagina<T> pagina(List<T> itens) {
        return new Pagina<>(itens, PRIMEIRA_PAGINA, itens.size(), itens.isEmpty() ? 0 : 1, REFERENCIA);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureRde {
        @Bean
        @Primary
        GatewayRde gatewayRdeFixture() {
            return mock(GatewayRde.class);
        }
    }
}
