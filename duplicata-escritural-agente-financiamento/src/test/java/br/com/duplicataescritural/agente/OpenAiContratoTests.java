package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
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

import com.openai.errors.OpenAIIoException;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        RetomadaContratoFixture.executar(selecionar(Duration.ofSeconds(5)), "FALHA_MODELO_RETOMADA");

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
        var modelo = selecionar(Duration.ofSeconds(5));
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
        when(sessao.descobrir()).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(definicao(), Map.of("type", "object")));
        var jornada = new JornadaSimulacao(selecionar(Duration.ofSeconds(5)));
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(JSON.readTree(premissas)).isEqualTo(JSON.readTree(ARGUMENTOS));
            return false;
        })).hasMessage("CANCELADA");
        verify(sessao).descobrir();
        verifyNoMoreInteractions(sessao);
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
        when(sessao.descobrir()).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(definicao(), Map.of("type", "object")));
        var jornada = new JornadaSimulacao(modelo);
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, proposta -> {
            throw new AssertionError("Resposta inválida chegou à confirmação.");
        })).hasMessage("FALHA_MODELO");
        verify(sessao).descobrir();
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
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", MODELO).withProperty("OPENAI_API_KEY", CHAVE)
                .withProperty("AGENTE_LLM_OPENAI_AUTORIZADO", "1").withProperty("AGENTE_MCP_ACCESS_TOKEN", TOKEN_MCP);
        return AgenteFinanciamento.selecionarModelo(ambiente, () -> {
            throw new AssertionError("A seleção de OpenAI não pode construir Ollama.");
        }, (nome, chave) -> ConfiguracaoOpenAi.modeloSimulado(nome, chave, servidor.getAddress().getPort(),
                timeout, new OrcamentoOpenAi(), new MetricasInferencia(medidores)));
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
        var descricao = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definicao();
            }

            @Override
            public String call(String argumentos) {
                throw new AssertionError("A ferramenta exige confirmação local.");
            }
        };
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(List.of(descricao)).maxTokens(1024)
                .toolContext(JornadaSimulacao.PRAZO_INTERPRETACAO, restante).build();
        return new Prompt(List.of(new SystemMessage(INSTRUCOES), new UserMessage(pedido)), opcoes);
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
