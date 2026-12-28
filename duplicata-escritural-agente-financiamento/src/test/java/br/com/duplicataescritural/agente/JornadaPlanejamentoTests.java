package br.com.duplicataescritural.agente;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import io.modelcontextprotocol.client.McpAsyncClient;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.InitializeResult;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import reactor.core.publisher.Mono;

import static br.com.duplicataescritural.agente.ClienteMcpFinanciamento.PLANEJAR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JornadaPlanejamentoTests {
    private static final String IUD = "00000000000000000001";
    private static final String PEDIDO = """
            {"referenciaAgenda":"agenda-fixture","iuds":["00000000000000000001"],"valorAlvoLiquido":"380.00",
             "taxaDescontoMensal":"0.02","enquadramentoIof":"REGIME_GERAL_PJ","tarifa":"0",
             "concentracaoNominalMaximaPorSacado":"60","prazoMaximoDiasCorridos":30}
            """;
    private final McpAsyncClient cliente = mock(McpAsyncClient.class);
    private final ClienteMcpFinanciamento.Sessao sessao = new ClienteMcpFinanciamento.Sessao(cliente);
    private final JornadaSimulacao estruturada = new JornadaSimulacao(prompt -> {
        throw new AssertionError("Pedido JSON dispensa o modelo.");
    });

    @Test
    void abstencaoSemPremissaEvitaAteDescoberta() {
        var jornada = new JornadaSimulacao(prompt ->
                new ChatResponse(List.of(new Generation(new AssistantMessage("Qual é a meta líquida?")))));

        assertThatThrownBy(() -> jornada.planejar("Planeje para a agenda-fixture", sessao, proposta -> {
            throw new AssertionError("Sem proposta, sem confirmação.");
        })).hasMessage("PROPOSTA_INVALIDA");
        verifyNoInteractions(cliente);
    }

    @Test
    void duasPropostasSaoRecusadasAntesDaDescoberta() {
        var plano = new AssistantMessage.ToolCall("p", "function", PLANEJAR, PEDIDO);
        var mensagem = AssistantMessage.builder().toolCalls(List.of(plano, plano)).build();
        var jornada = new JornadaSimulacao(prompt -> new ChatResponse(List.of(new Generation(mensagem))));
        assertThatThrownBy(() -> jornada.planejar("Planeje a carteira", sessao, proposta -> true))
                .hasMessage("PROPOSTA_INVALIDA");
        verifyNoInteractions(cliente);
    }

    @ParameterizedTest
    @ValueSource(strings = {"repetida", "desconhecida", "entrada", "saida", "paginada", "ausente"})
    void rejeitaCatalogoIncompativelAntesDaConfirmacao(String caso) throws Exception {
        var ferramenta = ferramenta();
        var catalogo = switch (caso) {
            case "repetida" -> List.of(ferramenta, ferramenta);
            case "desconhecida" -> List.of(ferramenta, Tool.builder("outra", ferramenta.inputSchema()).build());
            case "entrada" -> List.of(Tool.builder(PLANEJAR, Map.<String, Object>of("type", "object"))
                    .outputSchema(ferramenta.outputSchema()).build());
            case "saida" -> List.of(Tool.builder(PLANEJAR, ferramenta.inputSchema()).build());
            case "ausente" -> List.<Tool>of();
            default -> List.of(ferramenta);
        };
        configurarCatalogo(catalogo, "paginada".equals(caso) ? "proxima" : null);

        assertThatThrownBy(() -> estruturada.planejar(PEDIDO, sessao, proposta -> {
            throw new AssertionError("Catálogo inválido chegou à confirmação.");
        })).isInstanceOf(ClienteMcpFinanciamento.ContratoIncompativel.class);
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"valorAlvoLiquido\":\"0\"", "\"valorAlvoLiquido\":\"380.001\"",
            "\"valorAlvoLiquido\":380", "\"valorAlvoLiquido\":null"})
    void recusaMetaInvalidaAntesDaDescoberta(String meta) {
        assertThatThrownBy(() -> estruturada.planejar(PEDIDO.replace("\"valorAlvoLiquido\":\"380.00\"", meta),
                sessao, proposta -> true)).hasMessage("ARGUMENTOS_INVALIDOS");
        verifyNoInteractions(cliente);
    }

    @Test
    void confirmaExatamenteAPremissaECancelamentoImpedeChamada() throws Exception {
        configurarCatalogo(List.of(ferramenta()), null);
        assertThatThrownBy(() -> estruturada.planejar(PEDIDO, sessao, proposta -> {
            assertThat(objeto(proposta)).isEqualTo(objeto(PEDIDO));
            return false;
        })).hasMessage("CANCELADA");
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"agenda", "alvo", "teto", "prazo", "iud", "selecionadas", "schema", "isError",
            "sem-candidatas-contraditorio", "concentracao-sem-teto", "concentracao-teto-integral",
            "concentracao-sem-candidatas", "liquido-sem-candidatas", "liquido-sem-composicao-admissivel",
            "evidencia-inconclusiva", "fotografia-legada-com-candidata", "sem-candidatas-valido", "liquido-valido"})
    void validaRespostaContraPropostaEEvidencias(String caso) throws Exception {
        configurarCatalogo(List.of(ferramenta()), null);
        var entrada = objeto(PEDIDO);
        if ("concentracao-sem-teto".equals(caso) || "liquido-valido".equals(caso)) {
            entrada.remove("concentracaoNominalMaximaPorSacado");
        } else if ("concentracao-teto-integral".equals(caso)) {
            entrada.put("concentracaoNominalMaximaPorSacado", "100");
        }
        if ("liquido-valido".equals(caso)) {
            entrada.put("tarifa", "10");
        }
        var pedido = new LinkedHashMap<>(entrada);
        pedido.remove("referenciaAgenda");
        pedido.remove("iuds");
        var recorte = new LinkedHashMap<>(Map.of("iudsSolicitados", List.of(IUD),
                "quantidadeEncontrada", 1, "quantidadeSelecionada", 0, "quantidadeNaCarteira", 1));
        var versao = "fotografia-legada-com-candidata".equals(caso) ? "LEGADA" : "VERSIONADA";
        var dados = new LinkedHashMap<>(Map.of("estado", "INSUFICIENTE_NO_RECORTE", "motivo", "CONCENTRACAO_EXCEDIDA",
                "referenciaAgenda", "agenda-fixture", "pedido", pedido, "exclusoes", List.of(), "recorte", recorte,
                "fotografia", Map.of("referenciaEm", "2026-06-11T02:59:59Z", "dataComercial", "2026-06-10", "versao", versao)));
        switch (caso) {
            case "agenda" -> dados.put("referenciaAgenda", "outra-agenda");
            case "alvo" -> pedido.put("valorAlvoLiquido", "381");
            case "teto" -> pedido.remove("concentracaoNominalMaximaPorSacado");
            case "prazo" -> pedido.put("prazoMaximoDiasCorridos", 31);
            case "iud" -> recorte.put("iudsSolicitados", List.of("00000000000000000002"));
            case "selecionadas" -> recorte.put("quantidadeSelecionada", 1);
            case "schema" -> dados.put("composicao", Map.of());
            case "sem-candidatas-contraditorio" -> dados.put("motivo", "SEM_CANDIDATAS");
            case "liquido-sem-composicao-admissivel", "liquido-valido" -> dados.put("motivo", "LIQUIDO_NAO_POSITIVO");
            case "concentracao-sem-candidatas", "liquido-sem-candidatas", "sem-candidatas-valido",
                    "evidencia-inconclusiva" -> {
                var motivo = switch (caso) {
                    case "concentracao-sem-candidatas" -> "CONCENTRACAO_EXCEDIDA";
                    case "liquido-sem-candidatas" -> "LIQUIDO_NAO_POSITIVO";
                    default -> "SEM_CANDIDATAS";
                };
                var detalhe = "evidencia-inconclusiva".equals(caso)
                        ? "SALDO_REMANESCENTE_DESCONHECIDO" : "SALDO_REMANESCENTE_ZERO";
                dados.put("motivo", motivo);
                dados.put("exclusoes", List.of(Map.of("iud", IUD, "motivo", "EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO",
                        "detalhes", List.of(detalhe))));
            }
            default -> { }
        }
        when(cliente.callTool(any(CallToolRequest.class))).thenAnswer(chamada -> {
            CallToolRequest requisicao = chamada.getArgument(0);
            assertThat(requisicao.name()).isEqualTo(PLANEJAR);
            assertThat(requisicao.arguments()).isEqualTo(entrada);
            return Mono.just(CallToolResult.builder(List.of()).structuredContent(dados)
                    .isError("isError".equals(caso)).build());
        });

        var json = ClienteMcpFinanciamento.JSON.writeValueAsString(entrada);
        if (List.of("sem-candidatas-valido", "liquido-valido").contains(caso)) {
            assertThat(objeto(estruturada.planejar(json, sessao, proposta -> true))).isEqualTo(dados);
        } else {
            assertThatThrownBy(() -> estruturada.planejar(json, sessao, proposta -> true))
                    .hasMessage("RESPOSTA_MCP_INVALIDA");
        }
        verify(cliente).callTool(any(CallToolRequest.class));
    }

    @Test
    void interpretacaoEInicializacaoConsomemOMesmoPrazoAntesDeListar() {
        var nanos = new AtomicLong();
        var chamada = new AssistantMessage.ToolCall("p", "function", PLANEJAR, PEDIDO);
        var mensagem = AssistantMessage.builder().toolCalls(List.of(chamada)).build();
        var jornada = new JornadaSimulacao(prompt -> {
            nanos.set(Duration.ofSeconds(29).toNanos());
            return new ChatResponse(List.of(new Generation(mensagem)));
        }, nanos::get);
        var inicializacao = mock(InitializeResult.class);
        when(inicializacao.protocolVersion()).thenReturn("2025-11-25");
        when(cliente.initialize()).thenReturn(Mono.fromSupplier(() -> {
            nanos.addAndGet(Duration.ofSeconds(1).toNanos());
            return inicializacao;
        }));

        assertThatThrownBy(() -> jornada.planejar("Planeje a carteira", sessao, proposta -> {
            throw new AssertionError("O prazo acabou antes da confirmação.");
        })).hasMessage("TEMPO_MODELO_ESGOTADO");
        verify(cliente).initialize();
        verify(cliente, never()).listTools();
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void bloqueioDeCadaOperacaoMcpUsaOTempoRestante(boolean naInicializacao) {
        var inicializacao = mock(InitializeResult.class);
        when(inicializacao.protocolVersion()).thenReturn("2025-11-25");
        when(cliente.initialize()).thenReturn(naInicializacao ? Mono.never() : Mono.just(inicializacao));
        if (!naInicializacao) {
            when(cliente.listTools()).thenReturn(Mono.never());
        }
        assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                assertThatThrownBy(() -> sessao.descobrir(PLANEJAR, () -> Duration.ofMillis(30).toNanos()))
                        .isInstanceOf(IllegalStateException.class));
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    private void configurarCatalogo(List<Tool> ferramentas, String cursor) {
        var inicializacao = mock(InitializeResult.class);
        when(inicializacao.protocolVersion()).thenReturn("2025-11-25");
        when(cliente.initialize()).thenReturn(Mono.just(inicializacao));
        when(cliente.listTools()).thenReturn(Mono.just(new ListToolsResult(ferramentas, cursor)));
    }

    private static Tool ferramenta() throws Exception {
        var contrato = ClienteMcpFinanciamento.contratoPlanejamentoLocal();
        return Tool.builder(PLANEJAR, objeto(contrato.entrada().inputSchema())).outputSchema(contrato.saida()).build();
    }

    private static Map<String, Object> objeto(String json) {
        try {
            return ClienteMcpFinanciamento.JSON.readValue(json, new TypeRef<Map<String, Object>>() { });
        } catch (java.io.IOException falha) {
            throw new AssertionError(falha);
        }
    }
}
