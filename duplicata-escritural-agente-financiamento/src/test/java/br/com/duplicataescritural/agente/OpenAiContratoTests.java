package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.openai.errors.OpenAIIoException;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class OpenAiContratoTests {
    private static final String CHAVE = "chave-ficticia-openai";
    private static final String TOKEN_MCP = "token-ficticio-mcp";
    private static final String MODELO = "modelo-fixture";
    private static final String PEDIDO = "Pedido fictício com tarifa desconhecida.";
    private static final String TOOL = "simular_desconto_duplicatas";
    private static final String ARGUMENTOS = """
            {"iuds":["00000000000000000001"],"taxaDescontoMensal":"0.02","tarifa":null}
            """;
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["iuds","taxaDescontoMensal","tarifa"],
             "properties":{"iuds":{"type":"array","uniqueItems":true,"items":{"type":"string","pattern":"^[0-9]{20}$"}},
                           "taxaDescontoMensal":{"type":"string"},
                           "tarifa":{"type":["string","null"]}}}
            """;
    private static final String ENVELOPE = """
            {"id":"chatcmpl-fixture","object":"chat.completion","created":1,"model":"modelo-fixture","choices":%s}
            """;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ConcurrentLinkedQueue<Requisicao> requisicoes = new ConcurrentLinkedQueue<>();
    private final CountDownLatch finalizarTimeout = new CountDownLatch(1);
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
    void enviaSomenteCredencialOpenAiEContratoDeInterpretacao(CapturedOutput console) {
        var resposta = ENVELOPE.formatted("""
                [{"index":0,"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[
                {"id":"call_1","type":"function","function":{"name":"%s","arguments":%s}}]}}]
                """.formatted(TOOL, JSON.writeValueAsString(ARGUMENTOS)));
        responder(200, resposta);

        var modelo = selecionar(Duration.ofSeconds(5));
        assertThat(console.getErr()).contains("Use apenas dados fictícios", "antes da confirmação MCP", "faturada");
        var resultado = modelo.call(prompt());

        assertThat(requisicoes).singleElement().satisfies(requisicao -> {
            assertThat(requisicao.metodo()).isEqualTo("POST");
            assertThat(requisicao.caminho()).isEqualTo("/v1/chat/completions");
            assertThat(requisicao.headers().get("Authorization")).containsExactly("Bearer " + CHAVE);
            assertThat(requisicao.headers().values()).flatExtracting(valores -> valores).doesNotContain(TOKEN_MCP);
            assertThat(requisicao.corpo()).doesNotContain(CHAVE, TOKEN_MCP);
            var corpo = JSON.readTree(requisicao.corpo());
            assertThat(corpo.path("model").asString()).isEqualTo(MODELO);
            assertThat(corpo.path("max_completion_tokens").asInt()).isEqualTo(1024);
            assertThat(corpo.has("max_tokens")).isFalse();
            assertThat(corpo.path("store").isBoolean()).isTrue();
            assertThat(corpo.path("store").asBoolean()).isFalse();
            assertThat(corpo.path("parallel_tool_calls").isBoolean()).isTrue();
            assertThat(corpo.path("parallel_tool_calls").asBoolean()).isFalse();
            assertThat(corpo.path("messages").get(0).path("content").asString()).isEqualTo(PEDIDO);
            assertThat(corpo.path("tools").size()).isEqualTo(1);
            var funcao = corpo.path("tools").get(0).path("function");
            assertThat(funcao.path("name").asString()).isEqualTo(TOOL);
            assertThat(funcao.path("parameters")).isEqualTo(JSON.readTree(SCHEMA));
        });
        assertThat(resultado.getResult().getOutput().getToolCalls()).singleElement().satisfies(chamada -> {
            assertThat(chamada.name()).isEqualTo(TOOL);
            assertThat(JSON.readTree(chamada.arguments())).isEqualTo(JSON.readTree(ARGUMENTOS));
        });
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, "00000000000000000001");
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 307, 429, 503})
    void falhaHttpSemSeguirRedirectReenviarOuUsarOllama(int status, CapturedOutput console) {
        responder(status, """
                {"error":{"message":"detalhe-remoto-ficticio","type":"fixture"}}
                """);

        assertThatThrownBy(() -> selecionar(Duration.ofSeconds(5)).call(prompt()))
                .isInstanceOf(RuntimeException.class);
        assertThat(requisicoes).hasSize(1);
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, "detalhe-remoto-ficticio");
    }

    @Test
    void enviaSomentePremissasPermitidasNaRetomadaEAplicaLimiteReportado(CapturedOutput console) {
        responder(200, numero -> """
                {"id":"chatcmpl-fixture","object":"chat.completion","created":1,"model":"modelo-fixture",
                 "usage":{"prompt_tokens":%d,"completion_tokens":10,"total_tokens":%d},
                 "choices":[{"index":0,"finish_reason":"tool_calls","message":{"role":"assistant","content":null,
                  "tool_calls":[{"id":"call_1","type":"function","function":{"name":"%s","arguments":%s}}]}}]}
                """.formatted(numero == 1 ? 28 : 3073, numero == 1 ? 38 : 3083, TOOL,
                JSON.writeValueAsString(RetomadaContratoFixture.ARGUMENTOS)));
        try (var contexto = new SpringApplicationBuilder(AgenteFinanciamento.class).web(WebApplicationType.NONE)
                .properties("spring.config.name=agente-financiamento")
                .run("--logging.level.org.springframework.ai.openai=DEBUG")) {
            RetomadaContratoFixture.executar(selecionar(Duration.ofSeconds(5)));
        }
        assertThat(requisicoes).hasSize(2).allSatisfy(requisicao -> {
            assertThat(requisicao.headers().get("Authorization")).containsExactly("Bearer " + CHAVE);
            assertThat(requisicao.corpo()).doesNotContain(TOKEN_MCP, CHAVE);
            var corpo = JSON.readTree(requisicao.corpo());
            assertThat(corpo.path("store").asBoolean()).isFalse();
            assertThat(corpo.path("max_completion_tokens").asInt()).isEqualTo(1024);
        });
        var corpos = requisicoes.stream().map(requisicao -> JSON.readTree(requisicao.corpo())).toList();
        RetomadaContratoFixture.verificarContexto(corpos.getFirst(), corpos.getLast());
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, RetomadaContratoFixture.INICIAL,
                "agenda-isolada", "00000000000000000001", "nota-descartada", "fotografia-descartada");
    }

    @Test
    void encerraNoTimeoutSemReenviarOuUsarOllama() {
        servidor.createContext("/", troca -> {
            try (troca) {
                requisicoes.add(new Requisicao(troca.getRequestMethod(), troca.getRequestURI().getPath(),
                        troca.getRequestHeaders(), ""));
                try {
                    finalizarTimeout.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupcao) {
                    Thread.currentThread().interrupt();
                }
            }
        });

        assertThatThrownBy(() -> selecionar(Duration.ofMillis(500)).call(prompt()))
                .isInstanceOf(OpenAIIoException.class)
                .hasCauseInstanceOf(InterruptedIOException.class);
        assertThat(requisicoes).hasSize(1);
    }

    @Test
    void omitePromptEConteudoRemotoComDebugNoPacote(CapturedOutput console) {
        responder(200, ENVELOPE.formatted("[]"));
        try (var contexto = new SpringApplicationBuilder(AgenteFinanciamento.class).web(WebApplicationType.NONE)
                .properties("spring.config.name=agente-financiamento")
                .run("--logging.level.org.springframework.ai.openai=DEBUG")) {
            assertThat(selecionar(Duration.ofSeconds(5)).call(prompt()).getResults()).isEmpty();
        }
        assertThat(requisicoes).hasSize(1);
        assertThat(console.getAll()).doesNotContain(CHAVE, TOKEN_MCP, PEDIDO, "No choices returned for prompt");
    }

    private void responder(int status, String resposta) {
        responder(status, numero -> resposta);
    }

    private void responder(int status, IntFunction<String> resposta) {
        var numero = new AtomicInteger();
        servidor.createContext("/", troca -> {
            try (troca) {
                requisicoes.add(new Requisicao(troca.getRequestMethod(), troca.getRequestURI().getPath(),
                        troca.getRequestHeaders(),
                        new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                troca.getResponseHeaders().set("Content-Type", "application/json");
                troca.getResponseHeaders().set("Retry-After", "0");
                troca.getResponseHeaders().set("Location", "/outro-recurso");
                var corpo = resposta.apply(numero.incrementAndGet()).getBytes(StandardCharsets.UTF_8);
                troca.sendResponseHeaders(status, corpo.length);
                troca.getResponseBody().write(corpo);
            }
        });
    }

    private ChatModel selecionar(Duration timeout) {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", MODELO).withProperty("OPENAI_API_KEY", CHAVE)
                .withProperty("AGENTE_MCP_ACCESS_TOKEN", TOKEN_MCP);
        return AgenteFinanciamento.selecionarModelo(ambiente, () -> {
            throw new AssertionError("A seleção de OpenAI não pode construir Ollama.");
        }, (nome, chave) -> ConfiguracaoOpenAi.modelo(nome, chave, "http://127.0.0.1:" + servidor.getAddress().getPort()
                + "/v1", timeout));
    }

    private static Prompt prompt() {
        var descricao = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name(TOOL).description("Simula desconto.").inputSchema(SCHEMA).build();
            }

            @Override
            public String call(String argumentos) {
                throw new AssertionError("A ferramenta exige confirmação local.");
            }
        };
        return new Prompt(PEDIDO, ToolCallingChatOptions.builder()
                .toolCallbacks(List.of(descricao)).maxTokens(1024).build());
    }

    private record Requisicao(String metodo, String caminho, Headers headers, String corpo) { }
}
