package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.net.ssl.SSLContext;

import com.openai.errors.OpenAIIoException;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class OpenAiContratoTests {
    private static final String CHAVE = "chave-ficticia-openai";
    private static final String TOKEN_MCP = "token-ficticio-mcp";
    private static final String MODELO = OrcamentoOpenAi.MODELO;
    private static final String PEDIDO = "Pedido fictício com tarifa desconhecida.";
    private static final String INSTRUCOES = "Instruções fictícias da jornada.";
    private static final String TOOL = RetomadaContratoFixture.TOOL;
    private static final String CONTAGEM = "/v1/responses/input_tokens";
    private static final String GERACAO = "/v1/responses";
    private static final String ARGUMENTOS = """
            {"iuds":["00000000000000000001"],"taxaDescontoMensal":"0.02","tarifa":null}
            """;
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["iuds","taxaDescontoMensal","tarifa"],
             "properties":{"iuds":{"type":"array","uniqueItems":true,"items":{"type":"string","pattern":"^[0-9]{20}$"}},
                           "taxaDescontoMensal":{"type":"string"},"tarifa":{"type":["string","null"]}}}
            """;
    private static final JsonMapper JSON = new JsonMapper();

    private final ConcurrentLinkedQueue<Requisicao> requisicoes = new ConcurrentLinkedQueue<>();
    private final CountDownLatch finalizarTimeout = new CountDownLatch(1);
    private final PrometheusMeterRegistry medidores = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private HttpServer servidor;

    @BeforeEach
    void iniciarServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.start();
    }

    @AfterEach
    void fecharServidor() {
        finalizarTimeout.countDown();
        servidor.stop(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NÃO\n", "SIM\n", "ENVIAR extra\n", ""})
    void recusaOuEofBloqueiaTudoAntesDaContagem(String decisao) {
        responder(req -> {
            throw new AssertionError("Nenhuma requisição é permitida após recusa.");
        });
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        var modelo = selecionar(Duration.ofSeconds(5));

        String console = executarSessaoOpenAi(modelo, sessao, PEDIDO + "\n" + decisao);

        assertThat(console).contains("ENVIO_OPENAI_RECUSADO", ConfiguracaoOpenAi.DESTINO)
                .doesNotContain("Digite SIM", CHAVE, TOKEN_MCP, PEDIDO);
        assertThat(caminhos()).isEmpty();
        verifyNoInteractions(sessao);
        assertThat(medidores.find("ia.guardrails.bloqueios").tag("motivo", "envio_externo_recusado")
                .counter().count()).isEqualTo(1);
    }

    @Test
    void adapterRecusaPromptSemConsentimentoEChaveNoConteudo(@TempDir Path destino) throws IOException {
        responder(req -> {
            throw new AssertionError("O adapter deve bloquear o envio.");
        });
        var modelo = selecionar(Duration.ofSeconds(5));
        var semConsentimento = prompt(PEDIDO, () -> TimeUnit.SECONDS.toNanos(30), false);
        assertThatThrownBy(() -> modelo.call(semConsentimento)).hasMessage("Envio OpenAI sem confirmação do turno.");
        assertThatThrownBy(() -> modelo.call(prompt(CHAVE))).hasMessage("Credencial presente no pedido OpenAI.");
        assertThat(caminhos()).isEmpty();
        for (var motivo : List.of("envio_externo_sem_confirmacao", "credencial_no_pedido")) {
            assertThat(medidores.find("ia.guardrails.bloqueios").tag("motivo", motivo).counter().count()).isEqualTo(1);
        }
        assertThat(medidores.scrape()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO);
        new MetricasInferencia(medidores).exportar(destino, Instant.now());
    }

    @Test
    void bearerMcpNoPedidoFicaForaDaOpenAi(@TempDir Path destino) throws Exception {
        responder(req -> {
            throw new AssertionError("O Bearer MCP deve ficar fora do provedor.");
        });
        var jornada = new JornadaSimulacao(selecionar(Duration.ofSeconds(5)), System::nanoTime,
                new MetricasInferencia(medidores), pedido -> { throw new AssertionError("Envio indisponível."); });
        assertThatThrownBy(() -> jornada.executar(PEDIDO + TOKEN_MCP, URI.create("https://127.0.0.1:1/mcp"),
                TOKEN_MCP, SSLContext.getDefault(), proposta -> false))
                .hasMessage("CREDENCIAL_NO_PEDIDO");
        assertThat(caminhos()).isEmpty();
        assertThat(medidores.find("ia.guardrails.bloqueios").tag("motivo", "credencial_no_pedido")
                .counter().count()).isEqualTo(1);
        assertThat(medidores.scrape()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO);
        new MetricasInferencia(medidores).exportar(destino, Instant.now());
    }

    @Test
    void evidenciaEnvioAutorizadoRecusaRetomadaEIsolaSessoes(@TempDir Path destino) throws Exception {
        String iud = "00000000000000000001";
        var proposta = JSON.readTree(ARGUMENTOS).deepCopy();
        ((ObjectNode) proposta).put("referenciaAgenda", "agenda-ficticia").put("enquadramentoIof", "DESCONHECIDO");
        responder(req -> req.contagem() ? contagem(28) : ok(proposta(28, proposta.toString())));
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(
                ToolDefinition.builder().name(TOOL).description("Simulação fictícia.").inputSchema("{\"type\":\"object\"}").build(),
                Map.of("type", "object")));
        when(sessao.simular(any(), any())).thenAnswer(chamada -> {
            assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO);
            return CallToolResult.builder(List.of()).structuredContent(Map.of(
                    "estado", "SEM_ITENS", "referenciaAgenda", "agenda-ficticia", "fotografia", Map.of(),
                    "selecionadas", List.of(), "exclusoes", List.of(Map.of("iud", iud,
                            "motivo", "AUSENTE_NA_FOTOGRAFIA", "motivosElegibilidade", List.of())))).build();
        });
        var modelo = selecionar(Duration.ofSeconds(5));
        String console = executarSessaoOpenAi(modelo, sessao, "Pedido fictício cancelado após inferência.\nENVIAR\nNÃO\n"
                + PEDIDO + "\nENVIAR\nSIM\n:retomar ajuste a taxa\nNÃO\n:retomar insista\n");
        String novaSessao = executarSessaoOpenAi(modelo, sessao, ":retomar ajuste a taxa\n");

        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO);
        verify(sessao, times(2)).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
        verify(sessao).simular(any(), any());
        assertThat(console).containsSubsequence("Digite ENVIAR", "Digite SIM", "CANCELADA",
                "Digite ENVIAR", "Digite SIM", "SEM_ITENS", "A retomada também envia Agenda, IUDs",
                "ENVIO_OPENAI_RECUSADO", "RETOMADA_SEM_CONTEXTO");
        assertThat(novaSessao).contains("RETOMADA_SEM_CONTEXTO").doesNotContain("Digite ENVIAR");
        var metricas = new MetricasInferencia(medidores);
        metricas.exportar(destino, Instant.now());
        try (var arquivos = Files.list(destino)) {
            var captura = arquivos.findFirst().orElseThrow();
            assertThat(Files.readString(captura.resolve("snapshot.openmetrics")))
                    .contains("etapa=\"envio_externo\",jornada=\"financeira\",resultado=\"autorizado\"} 2",
                            "etapa=\"envio_externo\",jornada=\"financeira\",resultado=\"recusado\"} 1",
                            "ia_guardrails_bloqueios_total{jornada=\"financeira\",motivo=\"envio_externo_recusado\"} 1.0 ")
                    .doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, iud, "agenda-ficticia");
        }
        String evidencia = console + novaSessao + "\nHTTP simulado: 2 contagens, 2 gerações, 0 requisições na recusa."
                + "\nMCP simulado: uma chamada confirmada.\n";
        assertThat(evidencia).doesNotContain(CHAVE, TOKEN_MCP);
        Files.writeString(destino.resolve("envio-openai.txt"), evidencia);
    }

    private String executarSessaoOpenAi(ChatModel modelo, ClienteMcpFinanciamento.Sessao sessao, String roteiro) {
        var entrada = new BufferedInputStream(new ByteArrayInputStream(roteiro.getBytes(StandardCharsets.UTF_8)));
        var console = new ByteArrayOutputStream();
        try (var texto = new PrintStream(console, false, StandardCharsets.UTF_8)) {
            var jornada = new JornadaSimulacao(modelo, System::nanoTime, new MetricasInferencia(medidores),
                    pedido -> AgenteFinanciamento.confirmarEnvioOpenAi(entrada, texto, pedido));
            AgenteFinanciamento.executarSessao(entrada, texto, texto,
                    (pedido, confirmar) -> jornada.executarTurno(pedido, sessao, confirmar));
        }
        return console.toString(StandardCharsets.UTF_8);
    }

    static Stream<Arguments> casosAutomaticosOpenAi() {
        return Stream.of(OrcamentoOpenAi.Tarifa.values()).flatMap(tarifa -> Stream.of(
                "simular_desconto_duplicatas", "planejar_financiamento", "confirmada", "excesso", "recusa", "fora",
                "intencao-indisponivel", "abstencao-catalogo", "abstencao-falsa", "premissas-incompativeis", "recusa-modelo",
                "taxa-incorreta", "iuds-repetidos", "nulo-extra", "indisponivel-http")
                .map(caso -> Arguments.of(tarifa.modelo(), caso)));
    }

    @ParameterizedTest
    @MethodSource("casosAutomaticosOpenAi")
    void automaticoValidaCatalogoConsentimentoEOrcamento(String nome, String caso) {
        var simular = ClienteMcpFinanciamento.validarContrato(
                objetoLocal("/simulacao-mcp-v1.json", "entrada"), objetoLocal("/simulacao-mcp-v1.json", "saida"));
        var planejar = ClienteMcpFinanciamento.contratoPlanejamentoLocal();
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        boolean soSimulacao = List.of("intencao-indisponivel", "abstencao-catalogo").contains(caso);
        when(sessao.descobrirCatalogo(any(LongSupplier.class))).thenReturn(soSimulacao
                ? Map.of(ClienteMcpFinanciamento.SIMULAR, simular)
                : Map.of(ClienteMcpFinanciamento.SIMULAR, simular, ClienteMcpFinanciamento.PLANEJAR, planejar));
        var argumentos = ((ObjectNode) JSON.readTree(ARGUMENTOS)).put("referenciaAgenda", "agenda-fixture")
                .put("enquadramentoIof", "REGIME_GERAL_PJ");
        boolean planejarPedido = ClienteMcpFinanciamento.PLANEJAR.equals(caso) || soSimulacao || "abstencao-falsa".equals(caso);
        if (planejarPedido || "premissas-incompativeis".equals(caso)) {
            argumentos.put("valorAlvoLiquido", "380.00");
            argumentos.put("tarifa", "0");
        }
        if ("taxa-incorreta".equals(caso)) {
            argumentos.put("taxaDescontoMensal", "2%");
        }
        if ("iuds-repetidos".equals(caso)) {
            argumentos.withArray("iuds").add(argumentos.path("iuds").get(0));
        }
        boolean confirmada = "confirmada".equals(caso);
        if (confirmada) {
            when(sessao.simular(any(), any())).thenReturn(CallToolResult.builder(List.of()).isError(true)
                    .structuredContent(Map.of("estado", "FALHA", "codigo", "AGENDA_INACESSIVEL", "mensagem", "Detalhe remoto"))
                    .build());
        }
        responder(req -> {
            if (req.contagem()) {
                return contagem("excesso".equals(caso) ? 3073 : 280);
            }
            if ("indisponivel-http".equals(caso)) {
                return new Resposta(503, "{\"error\":{\"message\":\"Indisponibilidade fictícia\"}}");
            }
            boolean abster = List.of("abstencao-catalogo", "abstencao-falsa").contains(caso);
            var decisao = JSON.createObjectNode().put("intencao", "fora".equals(caso) ? "CONSULTAR_REGULACAO"
                    : planejarPedido ? "PLANEJAR" : "SIMULAR").put("decisao", abster ? "ABSTER" : "PROPOR");
            if (abster) {
                decisao.put("motivo", "OPERACAO_INDISPONIVEL").putNull("premissas");
            } else {
                var canonicamenteEstruturadas = argumentos.deepCopy();
                if (planejarPedido) {
                    canonicamenteEstruturadas.putNull("concentracaoNominalMaximaPorSacado").putNull("prazoMaximoDiasCorridos");
                }
                if ("nulo-extra".equals(caso)) {
                    canonicamenteEstruturadas.putNull("valorAlvoLiquido");
                }
                decisao.putNull("motivo").set("premissas", canonicamenteEstruturadas);
            }
            var resposta = envelope(280).put("model", nome);
            var conteudo = resposta.withArray("output").addObject().put("type", "message").put("id", "msg_fixture")
                    .put("role", "assistant").put("status", "completed").putArray("content").addObject();
            if ("recusa-modelo".equals(caso)) {
                conteudo.put("type", "refusal").put("refusal", "Recusa fictícia.");
            } else {
                conteudo.put("type", "output_text").put("text", decisao.toString()).putArray("annotations");
            }
            return ok(resposta);
        });
        var texto = "Agenda agenda-fixture, IUD 00000000000000000001, taxa de 2% ao mês, IOF do regime geral PJ. "
                + (planejarPedido
                        ? "Selecione para atingir R$ 380 líquidos com tarifa zero."
                        : "Simule o desconto com tarifa declarada desconhecida.");
        var roteiro = switch (caso) {
            case "recusa" -> "NAO\n";
            case "confirmada" -> "ENVIAR\nSIM\n";
            default -> "ENVIAR\nNAO\n";
        };
        var entrada = new BufferedInputStream(new ByteArrayInputStream(roteiro.getBytes(StandardCharsets.UTF_8)));
        var mensagens = new ByteArrayOutputStream();
        var console = new PrintStream(mensagens, true, StandardCharsets.UTF_8);
        var jornada = new JornadaSimulacao(selecionar(Duration.ofSeconds(5), nome, true), System::nanoTime,
                MetricasInferencia.DESATIVADAS, pedido -> {
                    assertThat(requisicoes).isEmpty();
                    return AgenteFinanciamento.confirmarEnvioOpenAi(entrada, console, pedido);
                });

        var codigo = switch (caso) {
            case "confirmada" -> null;
            case "recusa" -> "ENVIO_OPENAI_RECUSADO";
            case "excesso", "recusa-modelo", "indisponivel-http" -> "FALHA_MODELO";
            case "fora", "intencao-indisponivel", "abstencao-falsa" -> "PROPOSTA_INVALIDA";
            case "premissas-incompativeis", "taxa-incorreta", "iuds-repetidos", "nulo-extra" -> "ARGUMENTOS_INVALIDOS";
            case "abstencao-catalogo" -> "ESCLARECIMENTO_NECESSARIO";
            default -> "CANCELADA";
        };
        Predicate<String> confirmar = proposta -> {
            assertThat(confirmada || "CANCELADA".equals(codigo)).isTrue();
            assertThat(JSON.readTree(proposta.split("\n", 2)[1])).isEqualTo(argumentos);
            assertThat(proposta).startsWith(ClienteMcpFinanciamento.PLANEJAR.equals(caso)
                    ? "Operação proposta — Planejar financiamento" : "Operação proposta — Simular desconto");
            verify(sessao, never()).simular(any(), any());
            return AgenteFinanciamento.confirmarOperacaoAutomatica(entrada, console, proposta);
        };
        if (confirmada) {
            assertThat(jornada.executarAutomatico(texto, sessao, confirmar)).contains("AGENDA_INACESSIVEL")
                    .doesNotContain("Detalhe remoto");
            verify(sessao).simular(argThat(enviados -> JSON.valueToTree(enviados).equals(argumentos)), any());
        } else {
            assertThatThrownBy(() -> jornada.executarAutomatico(texto, sessao, confirmar)).hasMessage(codigo);
        }
        if ("recusa".equals(caso)) {
            assertThat(requisicoes).isEmpty();
            verifyNoInteractions(sessao);
        } else {
            var corpos = requisicoes.stream().map(req -> (ObjectNode) JSON.readTree(req.corpo())).toList();
            assertThat(corpos).hasSize("excesso".equals(caso) ? 1 : 2);
            assertThat(corpos).extracting(corpo -> corpo.path("model").asString()).containsOnly(nome);
            assertThat(requisicoes).allSatisfy(req -> {
                assertThat(req.headers().get("Authorization")).containsExactly("Bearer " + CHAVE);
                assertThat(req.headers().values()).flatExtracting(valores -> valores).doesNotContain(TOKEN_MCP);
                assertThat(req.corpo()).doesNotContain(CHAVE, TOKEN_MCP);
            });
            assertThat(corpos.getFirst().has("tools")).isFalse();
            assertThat(corpos.getFirst().path("instructions").asString()).endsWith(
                    "Operações autorizadas neste turno: " + (soSimulacao ? "SIMULAR" : "PLANEJAR, SIMULAR"));
            var formato = corpos.getFirst().path("text").path("format");
            assertThat(formato.path("name").asString()).isEqualTo("decisao_financeira_v2");
            assertThat(formato.path("strict").asBoolean()).isTrue();
            assertThat(formato.path("schema").path("properties").path("intencao").path("enum"))
                    .extracting(JsonNode::asString).containsExactly("SIMULAR", "PLANEJAR", "INDETERMINADA", "MISTA", "FORA_ESCOPO");
            var variantes = formato.path("schema").path("properties").path("premissas").path("anyOf");
            assertThat(variantes).hasSize(soSimulacao ? 2 : 3);
            var ramoSimulacao = variantes.get(soSimulacao ? 0 : 1);
            var propriedadesSimulacao = ramoSimulacao.path("properties");
            var original = JSON.readTree(simular.entrada().inputSchema()).path("properties");
            assertThat(propriedadesSimulacao.path("tarifa")).isEqualTo(original.path("tarifa"));
            assertThat(propriedadesSimulacao.path("taxaDescontoMensal")).isEqualTo(original.path("taxaDescontoMensal"));
            assertThat(propriedadesSimulacao.path("iuds").path("items")).isEqualTo(original.path("iuds").path("items"));
            assertThat(propriedadesSimulacao.path("iuds").has("uniqueItems")).isFalse();
            assertThat(propriedadesSimulacao.path("iuds").path("description").asString()).contains("Não repita itens.");
            assertThat(original.path("iuds").path("uniqueItems").asBoolean()).isTrue();
            if (!soSimulacao) {
                var ramoPlanejamento = variantes.get(0);
                assertThat(ramoPlanejamento.path("required")).extracting(JsonNode::asString)
                        .contains("concentracaoNominalMaximaPorSacado", "prazoMaximoDiasCorridos");
                var prazo = ramoPlanejamento.path("properties").path("prazoMaximoDiasCorridos").path("anyOf");
                assertThat(prazo.get(0)).isEqualTo(JSON.readTree(planejar.entrada().inputSchema())
                        .path("properties").path("prazoMaximoDiasCorridos"));
                assertThat(prazo.get(1).path("type").asString()).isEqualTo("null");
            }
            if (corpos.size() == 2) {
                corpos.getLast().remove(List.of("max_output_tokens", "store", "service_tier", "prompt_cache_options"));
                assertThat(corpos.getLast()).isEqualTo(corpos.getFirst());
            }
            verify(sessao).descobrirCatalogo(any(LongSupplier.class));
            verifyNoMoreInteractions(sessao);
        }
    }

    private static Map<String, Object> objetoLocal(String arquivo, String lado) {
        try (var recurso = OpenAiContratoTests.class.getResourceAsStream(arquivo)) {
            return JSON.convertValue(JSON.readTree(recurso).path(lado), new tools.jackson.core.type.TypeReference<>() { });
        } catch (IOException falha) {
            throw new AssertionError(falha);
        }
    }

    @Test
    void contaEGeraComMesmaEntradaEComCredencialIsolada(CapturedOutput console) {
        responder(req -> req.contagem() ? contagem(28) : ok(proposta(28, ARGUMENTOS)));
        var resultado = selecionar(Duration.ofSeconds(5)).call(prompt());

        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
        assertThat(requisicoes).allSatisfy(requisicao -> {
            assertThat(requisicao.metodo()).isEqualTo("POST");
            assertThat(requisicao.headers().get("Authorization")).containsExactly("Bearer " + CHAVE);
            assertThat(requisicao.headers().values()).flatExtracting(valores -> valores).doesNotContain(TOKEN_MCP);
            assertThat(requisicao.corpo()).doesNotContain(CHAVE, TOKEN_MCP);
        });
        var pedidos = requisicoes.stream().map(req -> (ObjectNode) JSON.readTree(req.corpo())).toList();
        var contagem = pedidos.getFirst();
        var geracao = pedidos.getLast();
        assertThat(geracao.remove("max_output_tokens").asInt()).isEqualTo(1024);
        assertThat(geracao.remove("service_tier").asString()).isEqualTo("default");
        assertThat(geracao.remove("store").asBoolean()).isFalse();
        assertThat(geracao.remove("prompt_cache_options").path("ttl").asString()).isEqualTo("30m");
        assertThat(geracao).isEqualTo(contagem);
        assertThat(contagem.path("model").asString()).isEqualTo(MODELO);
        assertThat(contagem.path("input").asString()).isEqualTo(PEDIDO);
        assertThat(contagem.path("instructions").asString()).isEqualTo(INSTRUCOES);
        assertThat(contagem.path("reasoning").path("effort").asString()).isEqualTo("none");
        assertThat(contagem.path("tool_choice").asString()).isEqualTo("auto");
        assertThat(contagem.has("truncation")).isFalse();
        assertThat(contagem.path("parallel_tool_calls").isBoolean()).isTrue();
        assertThat(contagem.path("parallel_tool_calls").asBoolean()).isFalse();
        assertThat(contagem.path("tools").size()).isEqualTo(1);
        var funcao = contagem.path("tools").get(0);
        assertThat(funcao.path("name").asString()).isEqualTo(TOOL);
        assertThat(funcao.path("type").asString()).isEqualTo("function");
        assertThat(funcao.path("strict").asBoolean()).isFalse();
        assertThat(funcao.path("parameters")).isEqualTo(JSON.readTree(SCHEMA));
        assertThat(resultado.getResult().getOutput().getToolCalls()).singleElement().satisfies(chamada -> {
            assertThat(chamada.name()).isEqualTo(TOOL);
            assertThat(JSON.readTree(chamada.arguments())).isEqualTo(JSON.readTree(ARGUMENTOS));
        });
        assertThat(resultado.getMetadata().getUsage().getPromptTokens()).isEqualTo(28);
        assertThat(console.getErr()).contains("Use apenas dados fictícios", "antes da confirmação MCP", "faturada");
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, "00000000000000000001");
    }

    @ParameterizedTest
    @CsvSource({"contagem,302", "contagem,307", "contagem,429", "contagem,503",
            "geração,302", "geração,307", "geração,429", "geração,503"})
    void falhaHttpSemSeguirRedirectReenviarOuUsarOllama(String fase, int status, CapturedOutput console) {
        boolean falhaContagem = "contagem".equals(fase);
        responder(req -> req.contagem() && !falhaContagem ? contagem(28)
                : new Resposta(status, """
                        {"error":{"message":"detalhe-remoto-ficticio","type":"fixture"}}
                        """));
        var modelo = selecionar(Duration.ofSeconds(5));
        assertThatThrownBy(() -> modelo.call(prompt())).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> modelo.call(prompt("Outro caso fictício"))).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactlyElementsOf(falhaContagem ? List.of(CONTAGEM) : List.of(CONTAGEM, GERACAO));
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, "detalhe-remoto-ficticio");
    }

    @Test
    void enviaSomentePremissasPermitidasNaRetomadaEAplicaLimiteAntesDeGerar(CapturedOutput console) {
        var contagens = new AtomicInteger();
        responder(req -> req.contagem() ? contagem(contagens.incrementAndGet() == 1 ? 28 : 3073)
                : ok(proposta(28, RetomadaContratoFixture.ARGUMENTOS)));
        RetomadaContratoFixture.executar(selecionar(Duration.ofSeconds(5)), "FALHA_MODELO_RETOMADA", true);

        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM);
        var corpos = requisicoes.stream().map(req -> JSON.readTree(req.corpo())).toList();
        RetomadaContratoFixture.verificarContextoResponses(corpos.getFirst(), corpos.getLast());
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, RetomadaContratoFixture.INICIAL,
                "agenda-isolada", "00000000000000000001", "nota-descartada", "fotografia-descartada");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void encerraNoTimeoutSemReenviarOuUsarOllama(boolean duranteGeracao) {
        responder(req -> {
            if (req.contagem() && duranteGeracao) {
                return contagem(28);
            }
            try {
                finalizarTimeout.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupcao) {
                Thread.currentThread().interrupt();
            }
            return new Resposta(503, "{}");
        });
        var modelo = selecionar(Duration.ofMillis(500));
        assertThatThrownBy(() -> modelo.call(prompt())).isInstanceOf(OpenAIIoException.class)
                .hasCauseInstanceOf(InterruptedIOException.class);
        assertThatThrownBy(() -> modelo.call(prompt("Outro caso fictício"))).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactlyElementsOf(duranteGeracao ? List.of(CONTAGEM, GERACAO) : List.of(CONTAGEM));
        assertThat(medidores.find("ia.inferencia").tags("provedor", "openai", "resultado", "timeout")
                .tag("operacao", duranteGeracao ? "geracao" : "contagem").timer().count()).isEqualTo(1);
        assertThat(medidores.find("ia.custo.estimado.dolares").counter()).isNull();
        assertThat(medidores.find("ia.tokens").counters()).isEmpty();
    }

    @Test
    void naoGeraSeAContagemConsumirOPrazoRestanteDaJornada() {
        var restante = new AtomicLong(TimeUnit.SECONDS.toNanos(5));
        responder(req -> {
            restante.set(0);
            return contagem(28);
        });
        var modelo = selecionar(Duration.ofSeconds(5));
        assertThatThrownBy(() -> modelo.call(prompt(PEDIDO, restante::get))).hasMessageContaining("Prazo");
        assertThat(caminhos()).containsExactly(CONTAGEM);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"object\":\"response.input_tokens\",\"input_tokens\":\"28\"}",
            "{\"object\":\"response.input_tokens\",\"input_tokens\":1.5}",
            "{\"object\":\"response.input_tokens\",\"input_tokens\":4000,\"input_tokens\":28}",
            "{\"object\":\"response.input_tokens\",\"input_tokens\":0}",
            "{\"object\":\"response.input_tokens\",\"input_tokens\":3073}"})
    void contagemInconclusivaOuAcimaDoLimiteImpedeGeracao(String corpo) {
        responder(req -> new Resposta(200, corpo));
        var modelo = selecionar(Duration.ofSeconds(5));
        assertThatThrownBy(() -> modelo.call(prompt())).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactly(CONTAGEM);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ausente", "entrada", "saida", "custo", "modelo"})
    void protegeSaldoEPerfilAntesDaGeracao(String limite) {
        var orcamento = switch (limite) {
            case "ausente" -> null;
            case "entrada" -> new OrcamentoOpenAi(4, 3071, 4096, 4_000_000);
            case "saida" -> new OrcamentoOpenAi(4, 12288, 1023, 4_000_000);
            case "custo" -> new OrcamentoOpenAi(4, 12288, 4096, 895_999);
            default -> new OrcamentoOpenAi();
        };
        String nome = "modelo".equals(limite) ? "outro-modelo" : MODELO;
        responder(req -> contagem(3072));
        assertThatThrownBy(() -> ConfiguracaoOpenAi.modeloSimulado(nome, CHAVE, servidor.getAddress().getPort(),
                Duration.ofSeconds(5), orcamento).call(prompt())).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactlyElementsOf(List.of("entrada", "custo").contains(limite)
                ? List.of(CONTAGEM) : List.of());
    }

    @Test
    void reservaQuatroParesDeTentativasERecusaRepeticaoAntesDaContagem(@TempDir Path destino) throws IOException {
        responder(req -> req.contagem() ? contagem(3072) : ok(envelope(3072)));
        var modelo = ConfiguracaoOpenAi.modeloSimulado(MODELO, CHAVE, servidor.getAddress().getPort(),
                Duration.ofSeconds(5), new OrcamentoOpenAi(4), new MetricasInferencia(medidores));
        modelo.call(prompt());
        assertThatThrownBy(() -> modelo.call(prompt())).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
        for (int numero = 2; numero <= 4; numero++) {
            modelo.call(prompt("Caso fictício " + numero));
        }
        assertThatThrownBy(() -> modelo.call(prompt("Caso fictício 5"))).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO, CONTAGEM, GERACAO, CONTAGEM, GERACAO);
        assertThat(medidores.find("ia.orcamento.bloqueios").tag("operacao", "contagem").counter().count())
                .isEqualTo(2);
        assertThat(medidores.find("ia.inferencia").tags("operacao", "contagem", "resultado", "sucesso").timer().count())
                .isEqualTo(4);
        assertThat(medidores.find("ia.inferencia").tags("operacao", "geracao", "resultado", "sucesso").timer().count())
                .isEqualTo(4);
        assertThat(medidores.find("ia.tokens").tag("direcao", "entrada").counter().count()).isEqualTo(12288);
        assertThat(medidores.find("ia.tokens").tag("direcao", "saida").counter().count()).isEqualTo(40);
        assertThat(medidores.find("ia.custo.estimado.dolares").counter().count()).isCloseTo(0.001556, within(1e-12));
        assertThat(medidores.scrape()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, MODELO, "resp-fixture", "simular_desconto_duplicatas");
        new MetricasInferencia(medidores).exportar(destino, Instant.now());
    }

    @Test
    void naoLiberaSaldoPelaSaidaMenorQueAReserva() {
        responder(req -> req.contagem() ? contagem(3072) : ok(envelope(3072)));
        var modelo = ConfiguracaoOpenAi.modeloSimulado(MODELO, CHAVE, servidor.getAddress().getPort(),
                Duration.ofSeconds(5), new OrcamentoOpenAi(4, 12288, 4096, 1_791_999),
                new MetricasInferencia(medidores));
        modelo.call(prompt());
        assertThatThrownBy(() -> modelo.call(prompt("Outro caso fictício"))).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM);
        assertThat(medidores.find("ia.orcamento.bloqueios").tag("operacao", "geracao").counter().count()).isEqualTo(1);
        assertThat(medidores.find("ia.inferencia").tag("operacao", "geracao").timer().count()).isEqualTo(1);
    }

    @Test
    void propostaValidaSemConfirmacaoNaoExecutaFerramenta() {
        responder(req -> req.contagem() ? contagem(28) : ok(proposta(28, ARGUMENTOS)));
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(definicao(), Map.of("type", "object")));
        var jornada = new JornadaSimulacao(selecionar(Duration.ofSeconds(5)), System::nanoTime,
                MetricasInferencia.DESATIVADAS, pedido -> true);
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(JSON.readTree(premissas)).isEqualTo(JSON.readTree(ARGUMENTOS));
            return false;
        })).hasMessage("CANCELADA");
        verify(sessao).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
        verifyNoMoreInteractions(sessao);
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void planejamentoMantemConsentimentoEFerramentaExata(boolean mesmaFerramenta) {
        var definicao = ClienteMcpFinanciamento.contratoPlanejamentoLocal().entrada();
        var corpo = proposta(28, "{}");
        if (mesmaFerramenta) {
            ((ObjectNode) corpo.path("output").get(0)).put("name", definicao.name());
        }
        responder(req -> req.contagem() ? contagem(28) : ok(corpo));
        var modelo = selecionar(Duration.ofSeconds(5));
        LongSupplier restante = () -> TimeUnit.SECONDS.toNanos(30);
        assertThatThrownBy(() -> modelo.call(prompt(PEDIDO, restante, false, definicao)))
                .hasMessage("Envio OpenAI sem confirmação do turno.");
        assertThat(caminhos()).isEmpty();

        var autorizado = prompt(PEDIDO, restante, true, definicao);
        if (mesmaFerramenta) {
            var chamadas = modelo.call(autorizado).getResult().getOutput().getToolCalls();
            assertThat(chamadas).extracting(chamada -> chamada.name()).containsExactly(definicao.name());
        } else {
            assertThatThrownBy(() -> modelo.call(autorizado)).hasMessage("Proposta OpenAI inválida ou incompleta.");
        }
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"priority", "sem-uso", "entrada-divergente", "saida-excedida", "uso-fracionario", "modelo-divergente",
            "incompleta", "proposta-incompleta", "propostas-multiplas"})
    void respostaIncompletaOuDivergenteImpedeConfirmacaoEFerramenta(String caso) {
        var corpo = proposta(28, ARGUMENTOS);
        var uso = (ObjectNode) corpo.path("usage");
        switch (caso) {
            case "priority" -> corpo.put("service_tier", caso);
            case "sem-uso" -> corpo.remove("usage");
            case "entrada-divergente" -> uso.put("input_tokens", 27).put("total_tokens", 37);
            case "saida-excedida" -> uso.put("output_tokens", 1025);
            case "uso-fracionario" -> uso.put("output_tokens", 10.5);
            case "modelo-divergente" -> corpo.put("model", "outro-modelo");
            case "incompleta" -> corpo.put("status", "incomplete");
            case "proposta-incompleta" -> ((ObjectNode) corpo.path("output").get(0)).put("status", "incomplete");
            default -> corpo.withArray("output").add(corpo.path("output").get(0));
        }
        responder(req -> req.contagem() ? contagem(28) : ok(corpo));
        var modelo = selecionar(Duration.ofSeconds(5));
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(definicao(), Map.of("type", "object")));
        var jornada = new JornadaSimulacao(modelo, System::nanoTime, MetricasInferencia.DESATIVADAS, pedido -> true);
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, proposta -> {
            throw new AssertionError("Resposta inválida chegou à confirmação.");
        })).hasMessage("FALHA_MODELO");
        verify(sessao).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
        verifyNoMoreInteractions(sessao);
        assertThatThrownBy(() -> modelo.call(prompt("Outro caso fictício"))).isInstanceOf(RuntimeException.class);
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
        assertThat(medidores.find("ia.inferencia").tags("operacao", "geracao", "resultado", "resposta_invalida")
                .timer().count()).isEqualTo(1);
        if (List.of("priority", "sem-uso", "entrada-divergente", "saida-excedida", "uso-fracionario", "modelo-divergente")
                .contains(caso)) {
            assertThat(medidores.find("ia.uso.indisponivel").counter().count()).isEqualTo(1);
            assertThat(medidores.find("ia.tokens").counters()).isEmpty();
            assertThat(medidores.find("ia.custo.estimado.dolares").counter()).isNull();
        } else {
            assertThat(medidores.find("ia.tokens").tag("direcao", "entrada").counter().count()).isEqualTo(28);
            assertThat(medidores.find("ia.uso.indisponivel").counter()).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ia.inferencia", "ia.tokens", "ia.orcamento.bloqueios"})
    void falhaDeRegistroPreservaPropostaERecusaDeOrcamento(String nome, @TempDir Path pasta)
            throws IOException {
        medidores.config().meterFilter(new MeterFilter() {
            @Override
            public MeterFilterReply accept(Meter.Id id) {
                if (nome.equals(id.getName())) {
                    throw new IllegalStateException("Registro fictício indisponível");
                }
                return MeterFilterReply.NEUTRAL;
            }
        });
        responder(req -> req.contagem() ? contagem(28) : ok(proposta(28, ARGUMENTOS)));
        var metricas = new MetricasInferencia(medidores);
        var modelo = ConfiguracaoOpenAi.modeloSimulado(MODELO, CHAVE, servidor.getAddress().getPort(),
                Duration.ofSeconds(5), new OrcamentoOpenAi(1, 3072, 1024, 4_000_000), metricas);

        assertThat(modelo.call(prompt()).getResult().getOutput().getToolCalls()).hasSize(1);
        assertThatThrownBy(() -> modelo.call(prompt("Outro caso fictício")))
                .hasMessage("Caso repetido ou orçamento OpenAI insuficiente.");
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO);
        metricas.exportar(pasta, Instant.now());
        try (var arquivos = Files.list(pasta)) {
            assertThat(arquivos.toList()).isEmpty();
        }
    }

    @Test
    void distingueCatalogosDoMesmoPedidoERecusaRepeticaoDaEntrada() {
        responder(req -> req.contagem() ? contagem(28) : ok(envelope(28)));
        var modelo = selecionar(Duration.ofSeconds(5));
        var prazo = (LongSupplier) () -> TimeUnit.SECONDS.toNanos(30);
        var comAmbas = prompt(PEDIDO, prazo, true, definicao(), ClienteMcpFinanciamento.contratoPlanejamentoLocal().entrada());
        var soSimulacao = prompt(PEDIDO, prazo, true);

        assertThat(modelo.call(comAmbas).getResults()).isEmpty();
        assertThat(modelo.call(soSimulacao).getResults()).isEmpty();
        assertThatThrownBy(() -> modelo.call(prompt(PEDIDO, prazo, true)))
                .hasMessage("Caso repetido ou orçamento OpenAI insuficiente.");

        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO);
        assertThat(requisicoes.stream().filter(Requisicao::contagem)
                .map(req -> JSON.readTree(req.corpo()).path("tools").size()).toList()).containsExactly(2, 1);
    }

    @Test
    void dimensionaAsChamadasDoEnsaioPelaCoberturaETeto() {
        responder(req -> req.contagem() ? contagem(3072) : ok(envelope(3072)));
        var modelo = ConfiguracaoOpenAi.modeloSimulado(MODELO, CHAVE, servidor.getAddress().getPort(),
                Duration.ofSeconds(5), new OrcamentoOpenAi(5));
        for (int i = 1; i <= 5; i++) {
            assertThat(modelo.call(prompt("Caso fictício " + i)).getResults()).isEmpty();
        }
        assertThatThrownBy(() -> modelo.call(prompt("Caso fora do roteiro")))
                .hasMessage("Caso repetido ou orçamento OpenAI insuficiente.");
        assertThat(caminhos()).hasSize(10);
        assertThat(OrcamentoOpenAi.Tarifa.LUNA.reservaMaxima(28)).isEqualTo(25_088_000);
        assertThatThrownBy(() -> new OrcamentoOpenAi(56)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reservaExcepcionalTerraCobreSomenteAs29PosicoesAutorizadas() {
        var orcamento = OrcamentoOpenAi.paraComplementoTerra(29);
        assertThat(orcamento.tarifa().reservaMaxima(29)).isEqualTo(259_840_000);
        for (int i = 0; i < 29; i++) {
            orcamento.iniciarContagem("Caso fictício " + i);
            orcamento.reservarGeracao(3072);
            orcamento.concluir();
        }
        assertThatThrownBy(() -> orcamento.iniciarContagem("Caso extra")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> OrcamentoOpenAi.paraComplementoTerra(30)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrcamentoOpenAi(OrcamentoOpenAi.Tarifa.TERRA, 6))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pilotoTerraBloqueiaSextaContagemComOrcamentoPadrao() {
        var nome = OrcamentoOpenAi.Tarifa.TERRA.modelo();
        responder(req -> req.contagem() ? contagem(3072) : abstencaoAmbigua(3072, nome));
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        when(sessao.descobrirCatalogo(any(LongSupplier.class))).thenReturn(Map.of(
                ClienteMcpFinanciamento.PLANEJAR, ClienteMcpFinanciamento.contratoPlanejamentoLocal()));
        var jornada = new JornadaSimulacao(selecionar(Duration.ofSeconds(5), nome, true), System::nanoTime,
                MetricasInferencia.DESATIVADAS, pedido -> true);
        Predicate<String> confirmar = proposta -> { throw new AssertionError("A abstenção encerra o pedido."); };

        for (int i = 1; i <= 5; i++) {
            String pedido = "Pedido fictício ambíguo " + i;
            assertThatThrownBy(() -> jornada.executarAutomatico(pedido, sessao, confirmar))
                    .hasMessage("ESCLARECIMENTO_NECESSARIO");
        }
        assertThatThrownBy(() -> jornada.executarAutomatico("Pedido excedente", sessao, confirmar))
                .hasMessage("FALHA_MODELO");
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO, CONTAGEM, GERACAO,
                CONTAGEM, GERACAO, CONTAGEM, GERACAO);
        assertThat(medidores.find("ia.custo.estimado.dolares").counter().count()).isCloseTo(0.01945, within(1e-12));
        verify(sessao, times(6)).descobrirCatalogo(any(LongSupplier.class));
        verifyNoMoreInteractions(sessao);
    }

    @Test
    void reservaTerraSomenteParaModoAutomatico() {
        var nome = OrcamentoOpenAi.Tarifa.TERRA.modelo();
        assertThatThrownBy(() -> ConfiguracaoOpenAi.modelo(nome, CHAVE, MetricasInferencia.DESATIVADAS, false))
                .hasMessage("O modelo Terra está disponível exclusivamente no modo --auto.");
        var modelo = selecionar(Duration.ofSeconds(5), nome, true);
        assertThatThrownBy(() -> modelo.call(prompt())).hasMessage("O modelo Terra exige uma decisão estruturada do modo --auto.");
        assertThat(caminhos()).isEmpty();
    }

    @Test
    void recorteTerraMudaApenasModeloNoHttpEUsaSuaTarifa() {
        responder(req -> req.contagem() ? contagem(3072)
                : abstencaoAmbigua(3072, JSON.readTree(req.corpo()).path("model").asString()));
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        var contrato = ClienteMcpFinanciamento.contratoPlanejamentoLocal();
        when(sessao.descobrirCatalogo(any(LongSupplier.class)))
                .thenReturn(Map.of(ClienteMcpFinanciamento.PLANEJAR, contrato));
        int porta = servidor.getAddress().getPort();
        var terra = OrcamentoOpenAi.Tarifa.TERRA;
        assertThat(terra.reservaMaxima(5)).isEqualTo(44_800_000);
        assertThatThrownBy(() -> new OrcamentoOpenAi(terra, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConfiguracaoOpenAi.modeloSimulado(terra.modelo(), CHAVE, porta,
                Duration.ofSeconds(5), new OrcamentoOpenAi(5))).isInstanceOf(IllegalArgumentException.class);
        for (var tarifa : List.of(OrcamentoOpenAi.Tarifa.LUNA, terra)) {
            var modelo = ConfiguracaoOpenAi.modeloSimulado(tarifa.modelo(), CHAVE, porta, Duration.ofSeconds(5),
                    new OrcamentoOpenAi(tarifa, 5), new MetricasInferencia(medidores));
            var jornada = new JornadaSimulacao(modelo, System::nanoTime, MetricasInferencia.DESATIVADAS, pedido -> true);
            assertThatThrownBy(() -> jornada.executarAutomatico(PEDIDO, sessao, proposta -> {
                throw new AssertionError("A abstenção não pode abrir a confirmação.");
            })).hasMessage("ESCLARECIMENTO_NECESSARIO");
        }
        assertThat(caminhos()).containsExactly(CONTAGEM, GERACAO, CONTAGEM, GERACAO);
        var corpos = requisicoes.stream().map(req -> (ObjectNode) JSON.readTree(req.corpo())).toList();
        for (int i = 0; i < 2; i++) {
            var lunaCorpo = corpos.get(i);
            var terraCorpo = corpos.get(i + 2);
            assertThat(lunaCorpo.remove("model").asString()).isEqualTo(MODELO);
            assertThat(terraCorpo.remove("model").asString()).isEqualTo(terra.modelo());
            assertThat(terraCorpo).isEqualTo(lunaCorpo);
        }
        assertThat(medidores.find("ia.custo.estimado.dolares").counter().count()).isCloseTo(0.004279, within(1e-12));
        assertThat(medidores.scrape()).doesNotContain(terra.modelo());
    }

    private static Resposta abstencaoAmbigua(int entrada, String modelo) {
        var resposta = envelope(entrada).put("model", modelo);
        resposta.withArray("output").addObject().put("type", "message").put("id", "msg_fixture")
                .put("role", "assistant").put("status", "completed").putArray("content").addObject()
                .put("type", "output_text").put("text", """
                        {"intencao":"INDETERMINADA","decisao":"ABSTER","motivo":"AMBIGUIDADE","premissas":null}
                        """).putArray("annotations");
        return ok(resposta);
    }

    private void responder(Function<Requisicao, Resposta> resposta) {
        servidor.createContext("/", troca -> {
            try (troca) {
                var requisicao = new Requisicao(troca.getRequestMethod(), troca.getRequestURI().getPath(),
                        troca.getRequestHeaders(), new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                requisicoes.add(requisicao);
                var resultado = resposta.apply(requisicao);
                troca.getResponseHeaders().set("Content-Type", "application/json");
                troca.getResponseHeaders().set("Retry-After", "0");
                troca.getResponseHeaders().set("Location", "/outro-recurso");
                var corpo = resultado.corpo().getBytes(StandardCharsets.UTF_8);
                troca.sendResponseHeaders(resultado.status(), corpo.length);
                troca.getResponseBody().write(corpo);
            }
        });
    }

    private List<String> caminhos() {
        return requisicoes.stream().map(Requisicao::caminho).toList();
    }

    private ChatModel selecionar(Duration timeout) {
        return selecionar(timeout, MODELO, false);
    }

    private ChatModel selecionar(Duration timeout, String nomeModelo, boolean automatico) {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", nomeModelo).withProperty("OPENAI_API_KEY", CHAVE)
                .withProperty("AGENTE_LLM_OPENAI_AUTORIZADO", "1").withProperty("AGENTE_MCP_ACCESS_TOKEN", TOKEN_MCP);
        return AgenteFinanciamento.selecionarModelo(ambiente, () -> {
            throw new AssertionError("A seleção de OpenAI não pode construir Ollama.");
        }, (nome, chave) -> ConfiguracaoOpenAi.modeloSimulado(nome, chave, servidor.getAddress().getPort(),
                timeout, OrcamentoOpenAi.paraCli(nome, automatico), new MetricasInferencia(medidores)));
    }

    private static Resposta contagem(int tokens) {
        return new Resposta(200, """
                {"object":"response.input_tokens","input_tokens":%d}
                """.formatted(tokens));
    }

    private static Resposta ok(JsonNode corpo) {
        return new Resposta(200, corpo.toString());
    }

    private static ObjectNode envelope(int entrada) {
        return (ObjectNode) JSON.readTree("""
                {"id":"resp-fixture","object":"response","model":"gpt-6-luna","service_tier":"default",
                 "status":"completed","usage":{"input_tokens":%d,"output_tokens":10,"total_tokens":%d},"output":[]}
                """.formatted(entrada, entrada + 10));
    }

    private static ObjectNode proposta(int entrada, String argumentos) {
        var resposta = envelope(entrada);
        resposta.withArray("output").addObject().put("type", "function_call").put("id", "fc_fixture")
                .put("call_id", "call_fixture").put("name", TOOL).put("arguments", argumentos).put("status", "completed");
        return resposta;
    }

    private static Prompt prompt() {
        return prompt(PEDIDO);
    }

    private static Prompt prompt(String pedido) {
        return prompt(pedido, () -> TimeUnit.SECONDS.toNanos(30));
    }

    private static Prompt prompt(String pedido, LongSupplier restante) {
        return prompt(pedido, restante, true);
    }

    private static Prompt prompt(String pedido, LongSupplier restante, boolean autorizarEnvio) {
        return prompt(pedido, restante, autorizarEnvio, definicao());
    }

    private static Prompt prompt(String pedido, LongSupplier restante, boolean autorizarEnvio, ToolDefinition... ferramentas) {
        var descricoes = Stream.of(ferramentas).<ToolCallback>map(ferramenta -> new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ferramenta;
            }

            @Override
            public String call(String argumentos) {
                throw new AssertionError("A ferramenta exige confirmação local.");
            }
        }).toList();
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(descricoes).maxTokens(1024)
                .toolContext(JornadaSimulacao.PRAZO_INTERPRETACAO, restante);
        if (autorizarEnvio) {
            opcoes.toolContext(ConfiguracaoOpenAi.ENVIO_AUTORIZADO, true);
        }
        return new Prompt(List.of(new SystemMessage(INSTRUCOES), new UserMessage(pedido)), opcoes.build());
    }

    private static ToolDefinition definicao() {
        return ToolDefinition.builder().name(TOOL).description("Simula desconto.").inputSchema(SCHEMA).build();
    }

    private record Requisicao(String metodo, String caminho, Headers headers, String corpo) {
        boolean contagem() {
            return CONTAGEM.equals(caminho);
        }
    }

    private record Resposta(int status, String corpo) { }
}
