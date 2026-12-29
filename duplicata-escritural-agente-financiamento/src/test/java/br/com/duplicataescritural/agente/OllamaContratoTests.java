package br.com.duplicataescritural.agente;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class OllamaContratoTests {
    private static final String URL = "http://127.0.0.1:11434/api/chat";
    private static final String TOOL = "simular_desconto_duplicatas";
    private static final String SCHEMA = """
            {"type":"object","required":["iuds","tarifa"],"additionalProperties":false,
             "properties":{"iuds":{"type":"array","minItems":1,"items":{"type":"string","pattern":"^[0-9]{20}$"}},
                           "tarifa":{"type":["string","null"]}}}
            """;

    private final RestClient.Builder cliente = RestClient.builder();
    private final MockRestServiceServer servidor = MockRestServiceServer.bindTo(cliente).build();

    @Test
    void falhasDeInicializacaoEDeExportacaoPreservamResultado(@TempDir Path pasta) throws Exception {
        assertThat(MetricasInferencia.iniciar(pasta.toString(), hook -> {
            throw new IllegalStateException("Hook fictício indisponível");
        })).isSameAs(MetricasInferencia.DESATIVADAS);

        var destinoInvalido = Files.createFile(pasta.resolve("arquivo"));
        var hook = new AtomicReference<Thread>();
        var metricas = MetricasInferencia.iniciar(destinoInvalido.toString(), hook::set);
        var original = new IllegalArgumentException("Falha de negócio fictícia");
        assertThatThrownBy(() -> metricas.medir("ollama", "geracao", () -> {
            throw original;
        })).isSameAs(original);
        hook.get().run();
        assertThat(metricas.medir("ollama", "geracao", () -> "resposta")).isEqualTo("resposta");
        try (var arquivos = Files.list(pasta)) {
            assertThat(arquivos.toList()).containsExactly(destinoInvalido);
        }
    }

    @Test
    void capturaNoMeioDaInferenciaNaoPublicaUsoSemResultado(@TempDir Path pasta) throws Exception {
        var hook = new AtomicReference<Thread>();
        var metricas = MetricasInferencia.iniciar(pasta.toString(), hook::set);
        metricas.medir("ollama", "geracao", () -> {
            metricas.uso("ollama", 10, 1);
            hook.get().run();
            return "resposta";
        });
        try (var arquivos = Files.list(pasta)) {
            assertThat(arquivos.toList()).isEmpty();
        }
    }

    @Test
    void exportaUmaChamadaComUsoEOutraSemUsoEmSnapshotsIsolados(@TempDir Path diretorio) throws Exception {
        for (String uso : List.of(",\"prompt_eval_count\":25,\"eval_count\":0", ",\"prompt_eval_count\":999")) {
            servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                    {"model":"qwen2.5:1.5b","done":true,"done_reason":"stop",
                     "message":{"role":"assistant","content":"detalhe-ficticio"}%s}
                    """.formatted(uso), MediaType.APPLICATION_JSON));
        }
        var medidores = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metricas = new MetricasInferencia(medidores);
        var modelo = ConfiguracaoOllama.modeloLocal(cliente, metricas);
        modelo.call(pedido());
        modelo.call(pedido());
        servidor.verify();

        var instante = Instant.ofEpochMilli(1797972077566L);
        metricas.exportar(diretorio, instante);
        var outroProcesso = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        outroProcesso.counter("ia.uso.indisponivel", "provedor", "ollama", "operacao", "geracao").increment();
        new MetricasInferencia(outroProcesso).exportar(diretorio, instante);
        try (var arquivos = Files.walk(diretorio)) {
            var snapshots = arquivos.filter(arquivo -> arquivo.endsWith("snapshot.openmetrics")).toList();
            assertThat(snapshots).hasSize(2);
            var conteudos = new ArrayList<String>();
            for (var snapshot : snapshots) {
                conteudos.add(Files.readString(snapshot));
            }
            assertThat(conteudos).anySatisfy(conteudo -> assertThat(conteudo)
                    .contains("ia_inferencia_seconds_count{operacao=\"geracao\",provedor=\"ollama\",resultado=\"sucesso\"} 2")
                    .contains("ia_tokens_total{direcao=\"entrada\",operacao=\"geracao\",provedor=\"ollama\"} 25.0 1797972077.566")
                    .contains("ia_tokens_total{direcao=\"saida\",operacao=\"geracao\",provedor=\"ollama\"} 0.0 1797972077.566")
                    .contains("ia_uso_indisponivel_total{operacao=\"geracao\",provedor=\"ollama\"} 1.0 1797972077.566")
                    .doesNotContain("detalhe-ficticio", "qwen", " 999.0 ", "agente-", "ia_custo").endsWith("# EOF\n"));
        }
    }

    @Test
    void transmiteSchemaELimitesEInterpretaToolCalls() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"model":"qwen2.5:1.5b","stream":false,"options":{"num_predict":1024},
                         "tools":[{"type":"function","function":{"name":"%s","description":"Simula desconto.",
                         "parameters":%s}}]}
                        """.formatted(TOOL, SCHEMA)))
                .andRespond(withSuccess("""
                        {"model":"qwen2.5:1.5b","done":true,"done_reason":"stop","prompt_eval_count":28,"eval_count":10,
                         "message":{"role":"assistant","content":"","tool_calls":[
                         {"function":{"name":"simular_desconto_duplicatas",
                         "arguments":{"iuds":["00000000000000000001"],"tarifa":null}}}]}}
                        """, MediaType.APPLICATION_JSON));

        var resposta = ConfiguracaoOllama.modeloLocal(cliente).call(pedido());

        assertThat(resposta.getResult().getOutput().getToolCalls()).singleElement().satisfies(chamada -> {
            assertThat(chamada.name()).isEqualTo(TOOL);
            assertThat(chamada.arguments()).isEqualToIgnoringWhitespace(
                    """
                    {"iuds":["00000000000000000001"],"tarifa":null}
                    """);
        });
        servidor.verify();
    }

    @Test
    void enviaSomentePremissasPermitidasNaRetomadaEAplicaLimiteReportado(CapturedOutput console) {
        var corpos = new ArrayList<JsonNode>();
        var json = new JsonMapper();
        for (int tokens : List.of(28, 3073)) {
            servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                    .andExpect(headerDoesNotExist("Authorization"))
                    .andExpect(requisicao -> corpos.add(json.readTree(((MockClientHttpRequest) requisicao).getBodyAsString())))
                    .andRespond(withSuccess("""
                            {"model":"qwen2.5:1.5b","done":true,"done_reason":"stop","prompt_eval_count":%d,"eval_count":10,
                             "message":{"role":"assistant","content":"","tool_calls":[
                             {"function":{"name":"simular_desconto_duplicatas","arguments":%s}}]}}
                            """.formatted(tokens, RetomadaContratoFixture.ARGUMENTOS), MediaType.APPLICATION_JSON));
        }
        RetomadaContratoFixture.executar(ConfiguracaoOllama.modeloLocal(cliente));
        servidor.verify();
        assertThat(corpos).hasSize(2).allSatisfy(corpo -> {
            assertThat(corpo.path("options").path("num_ctx").asInt()).isEqualTo(4096);
            assertThat(corpo.path("options").path("num_predict").asInt()).isEqualTo(1024);
        });
        RetomadaContratoFixture.verificarContexto(corpos.getFirst(), corpos.getLast());
        assertThat(console.getAll()).doesNotContain(RetomadaContratoFixture.INICIAL,
                "agenda-isolada", "00000000000000000001", "nota-descartada", "fotografia-descartada");
    }

    @Test
    void transmiteAsDuasFerramentasNaMesmaGeracao() throws Exception {
        var json = new JsonMapper();
        var plano = ClienteMcpFinanciamento.contratoPlanejamentoLocal().entrada();
        JsonNode schemaSimulacao;
        try (var recurso = ClienteMcpFinanciamento.class.getResourceAsStream("/simulacao-mcp-v1.json")) {
            schemaSimulacao = json.readTree(recurso).path("entrada");
        }
        var simulacao = ToolDefinition.builder().name(TOOL).description("Simula desconto.")
                .inputSchema(schemaSimulacao.toString()).build();
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(somenteDescricao(simulacao), somenteDescricao(plano))
                .maxTokens(1024).build();
        var prefixo = "Tarifa de R$ 13. ";
        var sufixo = " Quero receber ao menos R$ 380.";
        var pedidoCompleto = prefixo + "r".repeat(4096 - (prefixo + sufixo).getBytes(StandardCharsets.UTF_8).length)
                + sufixo;
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST)).andExpect(requisicao -> {
            var corpo = json.readTree(((MockClientHttpRequest) requisicao).getBodyAsString());
            assertThat(corpo.path("options").path("num_ctx").asInt()).isEqualTo(4096);
            assertThat(corpo.path("options").path("num_predict").asInt()).isEqualTo(1024);
            assertThat(corpo.path("messages").get(0).path("content").asString()).isEqualTo(pedidoCompleto);
            // O Ollama 0.40.26 lê truncate na raiz de /api/chat.
            assertThat(corpo.has("truncate")).isFalse();
            assertThat(corpo.path("tools")).extracting(tool -> tool.path("function").path("name").asString())
                    .containsExactly(TOOL, plano.name());
            assertThat(corpo.path("tools")).extracting(tool -> tool.path("function").path("parameters"))
                    .containsExactly(schemaSimulacao, json.readTree(plano.inputSchema()));
        }).andRespond(withSuccess("""
                {"model":"qwen2.5:1.5b","done":true,"done_reason":"stop","prompt_eval_count":450,"eval_count":22,
                 "message":{"role":"assistant","content":"","tool_calls":[
                 {"function":{"name":"planejar_financiamento","arguments":{"valorAlvoLiquido":"380.00"}}}]}}
                """, MediaType.APPLICATION_JSON));

        var resposta = ConfiguracaoOllama.modeloLocal(cliente).call(new Prompt(pedidoCompleto, opcoes));
        assertThat(resposta.getResult().getOutput().getToolCalls()).singleElement()
                .satisfies(chamada -> assertThat(chamada.name()).isEqualTo(plano.name()));
        assertThat(resposta.getMetadata().getUsage().getPromptTokens()).isEqualTo(450);
        servidor.verify();
    }

    @Test
    void propaga503SemReenviar() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        var ambiente = new MockEnvironment().withProperty("OPENAI_API_KEY", "chave-ficticia")
                .withProperty("AGENTE_MCP_ACCESS_TOKEN", "token-ficticio");
        var modelo = AgenteFinanciamento.selecionarModelo(ambiente, () -> ConfiguracaoOllama.modeloLocal(cliente),
                (nome, chave) -> {
                    throw new AssertionError("A falha do Ollama não pode acionar OpenAI.");
                });
        assertThatThrownBy(() -> modelo.call(pedido()))
                .isInstanceOf(RuntimeException.class);
        servidor.verify();
    }

    private static Prompt pedido() {
        var definicao = ToolDefinition.builder().name(TOOL).description("Simula desconto.").inputSchema(SCHEMA).build();
        return new Prompt("Simule o desconto com tarifa desconhecida.",
                ToolCallingChatOptions.builder().toolCallbacks(somenteDescricao(definicao)).maxTokens(1024).build());
    }

    private static ToolCallback somenteDescricao(ToolDefinition definicao) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definicao;
            }

            @Override
            public String call(String argumentos) {
                throw new AssertionError("A ferramenta exige confirmação local.");
            }
        };
    }
}
