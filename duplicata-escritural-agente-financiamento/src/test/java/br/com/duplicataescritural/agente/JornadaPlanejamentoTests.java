package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Mono;

import static br.com.duplicataescritural.agente.ClienteMcpFinanciamento.PLANEJAR;
import static br.com.duplicataescritural.agente.ClienteMcpFinanciamento.SIMULAR;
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

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void automaticoConfirmaEEnviaAEscolhaDoModelo(boolean planejamento) throws Exception {
        var escolha = planejamento ? PLANEJAR : SIMULAR;
        var argumentos = objeto(PEDIDO);
        if (!planejamento) {
            argumentos.keySet().removeAll(List.of("valorAlvoLiquido", "concentracaoNominalMaximaPorSacado",
                    "prazoMaximoDiasCorridos"));
        }
        var plano = ferramenta();
        var simulacao = ferramenta(SIMULAR);
        configurarCatalogo(List.of(simulacao, plano), null);
        var propostaModelo = new AssistantMessage.ToolCall("p", "function", escolha,
                ClienteMcpFinanciamento.JSON.writeValueAsString(argumentos));
        var inferencias = new AtomicInteger();
        var confirmacoes = new AtomicInteger();
        var jornada = new JornadaSimulacao(prompt -> {
            inferencias.incrementAndGet();
            var opcoes = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(opcoes.getToolCallbacks()).extracting(callback -> callback.getToolDefinition().name())
                    .containsExactly(PLANEJAR, SIMULAR);
            assertThat(opcoes.getMaxTokens()).isEqualTo(1024);
            return respostaModelo(3072, propostaModelo);
        });
        when(cliente.callTool(any(CallToolRequest.class))).thenAnswer(invocacao -> {
            assertThat(confirmacoes.get()).isEqualTo(1);
            CallToolRequest chamada = invocacao.getArgument(0);
            assertThat(chamada.name()).isEqualTo(escolha);
            assertThat(chamada.arguments()).isEqualTo(argumentos);
            return Mono.just(CallToolResult.builder(List.of()).isError(true).structuredContent(Map.of(
                    "estado", "FALHA", "codigo", "AGENDA_INACESSIVEL", "mensagem", "Detalhe remoto")).build());
        });

        var pedido = planejamento ? "Componha uma seleção para receber R$ 380" : "Quanto recebo com os IUDs?";
        var saida = jornada.executarAutomatico(pedido, sessao, proposta -> {
            var linhas = proposta.split("\n", 2);
            assertThat(linhas[0]).isEqualTo(planejamento ? "Operação proposta — Planejar financiamento"
                    : "Operação proposta — Simular desconto");
            assertThat(objeto(linhas[1])).isEqualTo(argumentos);
            var entrada = new BufferedInputStream(new ByteArrayInputStream("SIM\n".getBytes(StandardCharsets.UTF_8)));
            var mensagens = new ByteArrayOutputStream();
            var confirmou = AgenteFinanciamento.confirmarOperacaoAutomatica(entrada,
                    new PrintStream(mensagens, true, StandardCharsets.UTF_8), proposta);
            assertThat(mensagens.toString(StandardCharsets.UTF_8)).contains(proposta, "Digite SIM");
            confirmacoes.incrementAndGet();
            return confirmou;
        });

        assertThat(saida).contains("AGENDA_INACESSIVEL").doesNotContain("Detalhe remoto");
        assertThat(inferencias.get()).isEqualTo(1);
        verify(cliente).initialize();
        verify(cliente).listTools();
        verify(cliente).callTool(any(CallToolRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abstencao", "multipla", "sem-escopo", "desconhecida", "incompleta", "excesso", "sem-contagem",
            "cancelada", "eof"})
    void automaticoEncerraSemExecutarQuandoNaoHaPropostaConfirmada(String caso) throws Exception {
        var disponivel = "sem-escopo".equals(caso) ? SIMULAR : PLANEJAR;
        configurarCatalogo(List.of(ferramenta(disponivel)), null);
        var plano = new AssistantMessage.ToolCall("p", "function", PLANEJAR, PEDIDO);
        var jornada = new JornadaSimulacao(prompt -> {
            assertThat(((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks())
                    .extracting(callback -> callback.getToolDefinition().name()).containsExactly(disponivel);
            return switch (caso) {
                case "abstencao" -> respostaModelo(100);
                case "multipla" -> respostaModelo(100, plano, plano);
                case "desconhecida" -> respostaModelo(100, new AssistantMessage.ToolCall("p", "function", "outra", PEDIDO));
                case "incompleta" -> respostaModelo(100, new AssistantMessage.ToolCall("p", "function", PLANEJAR, "{}"));
                case "excesso" -> respostaModelo(3073, plano);
                case "sem-contagem" -> respostaModelo(0, plano);
                default -> respostaModelo(100, plano);
            };
        });
        var codigo = switch (caso) {
            case "abstencao" -> "ESCLARECIMENTO_NECESSARIO";
            case "excesso", "sem-contagem" -> "CONTEXTO_EXCEDIDO";
            case "incompleta" -> "ARGUMENTOS_INVALIDOS";
            case "cancelada", "eof" -> "CANCELADA";
            default -> "PROPOSTA_INVALIDA";
        };
        assertThatThrownBy(() -> jornada.executarAutomatico("Quero planejar", sessao, proposta -> {
            assertThat(caso).isIn("cancelada", "eof");
            var linha = "eof".equals(caso) ? "" : "NAO\n";
            var entrada = new BufferedInputStream(new ByteArrayInputStream(linha.getBytes(StandardCharsets.UTF_8)));
            return AgenteFinanciamento.confirmarOperacaoAutomatica(entrada,
                    new PrintStream(new ByteArrayOutputStream()), proposta);
        })).hasMessage(codigo);
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"confirmada", "catalogo", "schema", "prazo", "falha", "resposta"})
    void webRedescobreECompartilhaPrazoSemRepetirAChamada(String caso) throws Exception {
        var relogio = new AtomicLong();
        var comando = new AssistantMessage.ToolCall("p", "function", PLANEJAR, PEDIDO);
        var jornada = new JornadaSimulacao(prompt -> {
            relogio.addAndGet(Duration.ofSeconds(29).toNanos());
            return respostaModelo(100, comando);
        }, relogio::get);
        configurarCatalogo(List.of(ferramenta(), ferramenta(SIMULAR)), null);
        var preparada = jornada.prepararWeb(new JornadaSimulacao.Pedido("Quero receber ao menos R$ 380 líquidos.", null),
                sessao, "bearer-fixture");
        verify(cliente, never()).callTool(any(CallToolRequest.class));
        assertThat(preparada.tempoAtivo()).isEqualTo(Duration.ofSeconds(29).toNanos());
        relogio.addAndGet(Duration.ofMinutes(4).toNanos());

        var destino = mock(McpAsyncClient.class);
        var inicializacao = cliente.initialize();
        when(destino.initialize()).thenReturn(inicializacao);
        var ferramentas = switch (caso) {
            case "catalogo" -> List.of(ferramenta());
            case "schema" -> List.of(ferramenta(),
                    Tool.builder(SIMULAR, Map.<String, Object>of("type", "object")).build());
            default -> List.of(ferramenta(), ferramenta(SIMULAR));
        };
        when(destino.listTools()).thenReturn(Mono.fromSupplier(() -> {
            if ("prazo".equals(caso)) {
                relogio.addAndGet(Duration.ofSeconds(23).toNanos());
            }
            return new ListToolsResult(ferramentas, null);
        }));
        var reaberta = new ClienteMcpFinanciamento.Sessao(destino);
        if (List.of("catalogo", "schema", "prazo").contains(caso)) {
            assertThatThrownBy(() -> jornada.executarWeb(preparada, reaberta))
                    .isInstanceOf("prazo".equals(caso) ? JornadaSimulacao.Falha.class
                            : ClienteMcpFinanciamento.ContratoIncompativel.class);
            verify(destino, never()).callTool(any(CallToolRequest.class));
        } else {
            var chamadas = new AtomicInteger();
            when(destino.callTool(any(CallToolRequest.class))).thenAnswer(invocacao -> {
                CallToolRequest chamada = invocacao.getArgument(0);
                assertThat(chamada.name()).isEqualTo(PLANEJAR);
                assertThat(chamada.arguments()).isEqualTo(objeto(PEDIDO));
                chamadas.incrementAndGet();
                return switch (caso) {
                    case "falha" -> Mono.error(new IllegalStateException());
                    case "resposta" -> Mono.just(CallToolResult.builder(List.of()).structuredContent(Map.of()).build());
                    default -> Mono.just(CallToolResult.builder(List.of()).isError(true).structuredContent(Map.of(
                            "estado", "FALHA", "codigo", "AGENDA_INACESSIVEL", "mensagem", "Detalhe remoto")).build());
                };
            });
            if ("confirmada".equals(caso)) {
                assertThat(jornada.executarWeb(preparada, reaberta).resposta())
                        .contains("AGENDA_INACESSIVEL").doesNotContain("Detalhe remoto");
            } else {
                assertThatThrownBy(() -> jornada.executarWeb(preparada, reaberta))
                        .hasMessage("falha".equals(caso) ? "FALHA_MCP" : "RESPOSTA_MCP_INVALIDA");
            }
            assertThat(chamadas.get()).isEqualTo(1);
        }
        verify(destino).initialize();
        verify(destino).listTools();
        verify(cliente, never()).callTool(any(CallToolRequest.class));
    }

    @Test
    void webDescartaPropostaExpiradaESubstituida() {
        var relogio = new AtomicLong();
        var estado = new PaginaConversa.Estado(relogio::get);
        var proposta = new JornadaSimulacao.Preparada(PLANEJAR, Map.of(), "", Map.of(), true, 0, List.of());
        assertThat(estado.iniciarPedido()).isTrue();
        var primeira = estado.publicar(proposta);
        estado.liberar();
        assertThat(estado.iniciarPedido()).isTrue();
        var segunda = estado.publicar(proposta);
        estado.liberar();
        assertThat(estado.consumir(primeira, true)).isNull();
        relogio.addAndGet(Duration.ofMinutes(5).toNanos());
        assertThat(estado.consumir(segunda, true)).isNull();
    }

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
        assertThatThrownBy(() -> estruturada.executarAutomatico("Quero planejar", sessao, proposta -> true))
                .isInstanceOf(ClienteMcpFinanciamento.ContratoIncompativel.class);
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
        return ferramenta(PLANEJAR);
    }

    private static Tool ferramenta(String nome) throws Exception {
        var arquivo = SIMULAR.equals(nome) ? "/simulacao-mcp-v1.json" : "/planejamento-mcp-v1.json";
        try (var recurso = JornadaPlanejamentoTests.class.getResourceAsStream(arquivo)) {
            var schemas = ClienteMcpFinanciamento.JSON.readValue(recurso.readAllBytes(),
                    new TypeRef<Map<String, Map<String, Object>>>() { });
            return Tool.builder(nome, schemas.get("entrada")).outputSchema(schemas.get("saida")).build();
        }
    }

    private static ChatResponse respostaModelo(int tokensEntrada, AssistantMessage.ToolCall... chamadas) {
        var mensagem = AssistantMessage.builder().toolCalls(List.of(chamadas)).build();
        var uso = ChatResponseMetadata.builder().usage(new DefaultUsage(tokensEntrada, 1)).build();
        return new ChatResponse(List.of(new Generation(mensagem)), uso);
    }

    private static Map<String, Object> objeto(String json) {
        try {
            return ClienteMcpFinanciamento.JSON.readValue(json, new TypeRef<Map<String, Object>>() { });
        } catch (java.io.IOException falha) {
            throw new AssertionError(falha);
        }
    }
}
