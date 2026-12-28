package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

final class RetomadaContratoFixture {
    static final String TOOL = "simular_desconto_duplicatas";
    static final String INICIAL = "Pedido inicial fictício";
    private static final String RETOMADA = "Use taxa de 3% ao mês";
    static final String PREMISSAS = """
            {"referenciaAgenda":"agenda-isolada","iuds":["00000000000000000001"],
             "taxaDescontoMensal":"0.02","enquadramentoIof":"REGIME_GERAL_PJ","tarifa":null}
            """;
    static final String ARGUMENTOS = PREMISSAS.replace("\"tarifa\":null", "\"tarifa\":null,\"nota\":\"nota-descartada\"");
    private static final JsonMapper JSON = new JsonMapper();

    static void executar(ChatModel modelo) {
        executar(modelo, "CONTEXTO_EXCEDIDO");
    }

    static void executar(ChatModel modelo, String codigoEsperado) {
        executar(modelo, codigoEsperado, false);
    }

    static void executar(ChatModel modelo, String codigoEsperado, boolean envioExterno) {
        var sessao = mock(ClienteMcpFinanciamento.Sessao.class);
        // O schema permissivo exercita a lista de campos retidos, independentemente da versão do contrato MCP.
        var ferramenta = ToolDefinition.builder().name(TOOL).description("Fixture de simulação.")
                .inputSchema("{\"type\":\"object\",\"additionalProperties\":true}").build();
        when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(new ClienteMcpFinanciamento.ContratoSimulacao(ferramenta, Map.of("type", "object")));
        when(sessao.simular(any(), any())).thenReturn(CallToolResult.builder(List.of()).structuredContent(
                Map.of("estado", "SEM_ITENS", "referenciaAgenda", "agenda-isolada", "selecionadas", List.of(),
                        "exclusoes", List.of(Map.of("iud", "00000000000000000001", "motivo", "AUSENTE_NA_FOTOGRAFIA",
                                "motivosElegibilidade", List.of())),
                        "fotografia", Map.of("referencia", "fotografia-descartada"))).build());
        var autorizar = envioExterno ? "ENVIAR\n" : "";
        var entrada = new BufferedInputStream(new ByteArrayInputStream(
                (INICIAL + "\n" + autorizar + "SIM\n:retomar " + RETOMADA + "\n" + autorizar).getBytes(StandardCharsets.UTF_8)));
        var resultados = new ByteArrayOutputStream();
        var mensagens = new ByteArrayOutputStream();
        try (var stdout = new PrintStream(resultados, false, StandardCharsets.UTF_8);
                var stderr = new PrintStream(mensagens, false, StandardCharsets.UTF_8)) {
            var jornada = new JornadaSimulacao(modelo, System::nanoTime, MetricasInferencia.DESATIVADAS,
                    envioExterno ? pedido -> AgenteFinanciamento.confirmarEnvioOpenAi(entrada, stderr, pedido) : null);
            AgenteFinanciamento.executarSessao(entrada, stdout, stderr,
                    (pedido, confirmar) -> jornada.executarTurno(pedido, sessao, confirmar));
        }
        assertThat(mensagens.toString(StandardCharsets.UTF_8)).contains(codigoEsperado);
        assertThat(resultados.toString(StandardCharsets.UTF_8).lines()).hasSize(1);
        verify(sessao).simular(any(), any());
    }

    static void verificarContexto(JsonNode corpoInicial, JsonNode corpoRetomada) {
        assertThat(corpoInicial.path("messages").get(1).path("content").asString()).isEqualTo(INICIAL);
        var mensagens = corpoRetomada.path("messages");
        assertThat(mensagens.size()).isEqualTo(2);
        assertThat(mensagens.get(0).path("role").asString()).isEqualTo("system");
        assertThat(mensagens.get(1).path("role").asString()).isEqualTo("user");
        verificarPremissas(mensagens.get(1).path("content").asString());
        verificarIsolamento(corpoRetomada);
    }

    static void verificarContextoResponses(JsonNode corpoInicial, JsonNode corpoRetomada) {
        assertThat(corpoInicial.path("input").asString()).isEqualTo(INICIAL);
        assertThat(corpoRetomada.path("instructions").asString()).isNotBlank()
                .isNotEqualTo(corpoInicial.path("instructions").asString());
        verificarPremissas(corpoRetomada.path("input").asString());
        verificarIsolamento(corpoRetomada);
    }

    private static void verificarPremissas(String pedidoRetomada) {
        var entrada = JSON.readTree(pedidoRetomada);
        assertThat(entrada.propertyNames()).containsExactlyInAnyOrder("pedido", "premissasAnteriores");
        assertThat(entrada.path("pedido").asString()).isEqualTo(RETOMADA);
        assertThat(entrada.path("premissasAnteriores")).isEqualTo(JSON.readTree(PREMISSAS));
    }

    private static void verificarIsolamento(JsonNode corpoRetomada) {
        assertThat(corpoRetomada.toString()).doesNotContain(INICIAL, "nota-descartada", "fotografia-descartada",
                "consultar_regulacao");
    }

    private RetomadaContratoFixture() { }
}
