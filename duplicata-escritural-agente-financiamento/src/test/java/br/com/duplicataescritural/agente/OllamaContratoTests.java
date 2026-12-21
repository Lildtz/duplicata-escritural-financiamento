package br.com.duplicataescritural.agente;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
        var tool = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder().name(TOOL).description("Simula desconto.").inputSchema(SCHEMA).build();
            }

            @Override
            public String call(String argumentos) {
                throw new AssertionError("A ferramenta exige confirmação local.");
            }
        };
        return new Prompt("Simule o desconto com tarifa desconhecida.",
                ToolCallingChatOptions.builder().toolCallbacks(List.of(tool)).maxTokens(1024).build());
    }
}
