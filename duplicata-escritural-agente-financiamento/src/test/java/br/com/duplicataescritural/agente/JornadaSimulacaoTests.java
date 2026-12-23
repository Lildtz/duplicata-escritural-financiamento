package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class JornadaSimulacaoTests {
    private static final String FERRAMENTA = "simular_desconto_duplicatas";
    private static final String PEDIDO = "Simule o desconto com tarifa desconhecida.";
    private static final Map<String, Object> ARGUMENTOS = Collections.singletonMap("tarifa", null);
    private static final String CENARIO = """
            {"referenciaAgenda":"agenda-fixture","iuds":["00000000000000000001","00000000000000000002"],
             "taxaDescontoMensal":"0.02","enquadramentoIof":"REGIME_GERAL_PJ","tarifa":null}
            """;
    private static final String SCHEMA_RETOMADA = """
            {"type":"object","required":["referenciaAgenda","iuds","taxaDescontoMensal","enquadramentoIof","tarifa"],
             "additionalProperties":false,"properties":{"referenciaAgenda":{"type":"string"},"iuds":{"type":"array"},
             "taxaDescontoMensal":{"type":"string"},"enquadramentoIof":{"type":"string"},"tarifa":{"type":["string","null"]}}}
            """;
    private static final Predicate<String> CONFIRMACAO_INESPERADA = premissas -> {
        throw new AssertionError("A jornada não deveria pedir confirmação.");
    };

    private final AtomicLong nanoTempo = new AtomicLong();
    private final ClienteMcpFinanciamento.Sessao sessao = mock(ClienteMcpFinanciamento.Sessao.class);
    private final ChatModel modelo = mock(ChatModel.class);
    private final JornadaSimulacao jornada = new JornadaSimulacao(modelo, nanoTempo::get);

    @Test
    void falhaAoRegistrarJornadaPreservaCancelamentoESuprimeCaptura(@TempDir Path destino) throws Exception {
        prepararRetomada();
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        registro.config().onMeterAdded(medidor -> {
            throw new IllegalStateException("Registro de teste indispon?vel.");
        });
        var metricas = new MetricasInferencia(registro, true);
        var instrumentada = new JornadaSimulacao(modelo, nanoTempo::get, metricas);

        assertThatThrownBy(() -> instrumentada.executar(PEDIDO, sessao, proposta -> false))
                .hasMessage("CANCELADA");
        verificarSomenteDescoberta();
        assertThat(MetricasInferencia.traceparent()).isNull();
        metricas.exportar(destino, Instant.now());
        try (var arquivos = Files.list(destino)) {
            assertThat(arquivos.toList()).isEmpty();
        }
    }

    @Test
    void entradasETracesDistintosReutilizamAsSeriesDaJornada(@TempDir Path destino) throws Exception {
        descobertaEm(0, SCHEMA_RETOMADA);
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metricas = new MetricasInferencia(registro, true);
        var instrumentada = new JornadaSimulacao(modelo, nanoTempo::get, metricas);
        List<String> seriesIniciais = List.of();
        for (int i = 1; i <= 30; i++) {
            var agenda = "agenda-privada-" + i;
            var iud = "%020d".formatted(i + 100);
            when(modelo.call(any(Prompt.class))).thenReturn(respostaComArgumentos(
                    CENARIO.replace("agenda-fixture", agenda).replace("00000000000000000001", iud), 1));
            instrumentada.executar("Pedido distinto " + i, sessao, proposta -> true);
            var scrape = registro.scrape("application/openmetrics-text; version=1.0.0");
            var series = scrape.lines().filter(linha -> linha.startsWith("ia_jornada_"))
                    .map(linha -> linha.split(" ", 2)[0]).sorted().toList();
            if (i == 1) {
                seriesIniciais = series;
                assertThat(series).hasSize(5 * 3);
                for (var sufixo : List.of("count", "sum", "max")) {
                    assertThat(series.stream().filter(linha -> linha.startsWith("ia_jornada_seconds_" + sufixo + "{")))
                            .hasSize(5);
                }
            }
            assertThat(series).isEqualTo(seriesIniciais);
            assertThat(scrape).doesNotContain(agenda, iud, "Pedido distinto", "traceId", "spanId");
        }
        metricas.exportar(destino, Instant.now());
        try (var arquivos = Files.list(destino)) {
            var captura = arquivos.findFirst().orElseThrow();
            var spans = Files.readAllLines(captura.resolve("spans.jsonl"));
            assertThat(spans.stream().filter(linha -> linha.contains("\"etapa\":\"turno\""))
                    .map(linha -> linha.split("\"traceId\":\"")[1].split("\"")[0]).distinct()).hasSize(30);
            assertThat(Files.readString(captura.resolve("snapshot.openmetrics")))
                    .contains("etapa=\"turno\",jornada=\"financeira\",resultado=\"sucesso\"} 30 ");
        }
    }

    @Test
    void confirmaTetoDeSeriesNosDoisModosDoAgente() {
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metricas = new MetricasInferencia(registro);
        for (var modo : Map.of(
                "financeira", Map.of(
                        "turno", "sucesso rejeitada cancelada abstencao timeout falha",
                        "mcp_descoberta", "sucesso falha",
                        "interpretacao", "sucesso rejeitada abstencao timeout falha",
                        "confirmacao", "confirmada cancelada falha",
                        "mcp_chamada", "sucesso rejeitada timeout falha"),
                "regulatoria", Map.of(
                        "consulta_cliente", "sucesso timeout falha",
                        "mcp_descoberta", "sucesso falha",
                        "mcp_chamada", "sucesso falha")).entrySet()) {
            modo.getValue().forEach((nome, resultados) -> {
                for (var resultado : resultados.split(" ")) {
                    try (var etapa = metricas.etapa(modo.getKey(), nome)) {
                        etapa.resultado(resultado);
                    }
                }
            });
        }
        var series = registro.scrape("application/openmetrics-text; version=1.0.0").lines()
                .filter(linha -> linha.startsWith("ia_jornada_")).toList();
        assertThat(series).hasSize(81);
        assertThat(series.stream().filter(linha -> linha.contains("jornada=\"financeira\""))).hasSize(60);
        assertThat(series.stream().filter(linha -> linha.contains("jornada=\"regulatoria\""))).hasSize(21);
    }

    @Test
    void retomaSomentePorComandoEConfirmaPremissasDaNovaSimulacao() {
        prepararRetomada();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        var saida = executarSessao(":retomar mude a taxa\nprimeiro\nSIM\n"
                + "retomar em texto livre\nNÃO\n:retomar mude a taxa para 2,1%\nSIM\n:limpar\n:retomar mude a taxa\n");

        assertThat(saida.resultados().lines()).hasSize(2);
        assertThat(saida.mensagens()).containsSubsequence("RETOMADA_SEM_CONTEXTO", "CANCELADA",
                "\"taxaDescontoMensal\":\"0.021\"", "Premissas reaproveitadas: referenciaAgenda, iuds, enquadramentoIof, tarifa.",
                "Memória da sessão limpa.", "RETOMADA_SEM_CONTEXTO");
        var prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(modelo, times(3)).call(prompts.capture());
        var entradas = prompts.getAllValues().stream().map(prompt -> prompt.getUserMessage().getText()).toList();
        assertThat(entradas.subList(0, 2)).containsExactly("primeiro", "retomar em texto livre");
        assertThat(entradas.getLast()).contains("premissasAnteriores", "\"taxaDescontoMensal\":\"0.02\"", "mude a taxa para 2,1%");
        var argumentos = ArgumentCaptor.<Map<String, Object>>captor();
        verify(sessao, times(2)).simular(argumentos.capture(), any());
        assertThat(argumentos.getAllValues()).extracting(mapa -> mapa.get("taxaDescontoMensal"))
                .containsExactly("0.02", "0.021");
        verify(sessao, times(3)).descobrir();
    }

    @ParameterizedTest
    @ValueSource(strings = {"agenda-diferente", "iuds-invertidos", "schema-incompativel", "confirmacao-negada", "ambigua"})
    void retomadaInvalidaOuCanceladaNaoExecutaFerramenta(String caso) {
        prepararRetomada();
        var proposta = switch (caso) {
            case "agenda-diferente" -> CENARIO.replace("agenda-fixture", "outra-agenda");
            case "iuds-invertidos" -> CENARIO.replace("\"00000000000000000001\",\"00000000000000000002\"",
                    "\"00000000000000000002\",\"00000000000000000001\"");
            default -> CENARIO;
        };
        if ("schema-incompativel".equals(caso)) {
            var novoSchema = SCHEMA_RETOMADA.replace("\"tarifa\":{\"type\":[\"string\",\"null\"]}",
                    "\"tarifa\":{\"type\":\"string\"}");
            when(sessao.descobrir()).thenReturn(contrato(SCHEMA_RETOMADA), contrato(novoSchema));
        }
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComArgumentos(CENARIO, 1),
                respostaComArgumentos(proposta, "ambigua".equals(caso) ? 0 : 1));
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());
        var confirmacao = "confirmacao-negada".equals(caso) ? "NÃO\n" : "";
        var saida = executarSessao("primeiro\nSIM\n:retomar ajuste a taxa\n" + confirmacao + ":limpar\n");

        var codigo = switch (caso) {
            case "schema-incompativel" -> "ARGUMENTOS_INVALIDOS";
            case "confirmacao-negada" -> "CANCELADA";
            case "ambigua" -> "RETOMADA_INVALIDA";
            default -> "RECORTE_ALTERADO";
        };
        assertThat(saida.resultados().lines()).hasSize(1);
        assertThat(saida.mensagens()).contains(codigo, "Memória da sessão limpa.");
        verify(sessao, times(1)).simular(any(), any());
    }

    @Test
    void rejeitaRetomadaSemAlteracaoInformadaOuAcimaDoOrcamentoDeBytes() {
        prepararRetomada();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        var saida = executarSessao("primeiro\nSIM\n:retomar\n:retomar " + "á".repeat(2000) + "\n");

        assertThat(saida.mensagens()).contains("RETOMADA_INVALIDA", "CONTEXTO_EXCEDIDO");
        verify(modelo).call(any(Prompt.class));
        verify(sessao).descobrir();
        verify(sessao).simular(any(), any());
    }

    @Test
    void rejeitaRetomadaQuandoTokensDoPromptConsomemReservaDeSaida() {
        prepararRetomada();
        var proposta = respostaComArgumentos(CENARIO, 1);
        var uso = ChatResponseMetadata.builder().usage(new DefaultUsage(3073, 1)).build();
        when(modelo.call(any(Prompt.class))).thenReturn(new ChatResponse(proposta.getResults(), uso));

        assertThatThrownBy(() -> jornada.executarTurno(new JornadaSimulacao.Pedido("Ajuste a taxa", CENARIO),
                sessao, CONFIRMACAO_INESPERADA)).hasMessage("CONTEXTO_EXCEDIDO");
        verificarSomenteDescoberta();
    }

    private void prepararRetomada() {
        descobertaEm(0, SCHEMA_RETOMADA);
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComArgumentos(CENARIO, 1),
                respostaComArgumentos(CENARIO, 1), respostaComArgumentos(CENARIO.replace("0.02", "0.021"), 1));
    }

    @Test
    void retomadaCanceladaPreservaUltimasPremissasConfirmadas() {
        descobertaEm(0, SCHEMA_RETOMADA);
        when(modelo.call(any(Prompt.class))).thenReturn(
                respostaComArgumentos(CENARIO, 1),
                respostaComArgumentos(CENARIO.replace("0.02", "0.03"), 1),
                respostaComArgumentos(CENARIO.replace("0.02", "0.04"), 1));
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        var saida = executarSessao("primeiro\nSIM\n:retomar use taxa de 3%\nNÃO\n:retomar use taxa de 4%\nSIM\n");

        assertThat(saida.resultados().lines()).hasSize(2);
        assertThat(saida.mensagens()).contains("CANCELADA");
        var prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(modelo, times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getUserMessage().getText())
                .contains("\"taxaDescontoMensal\":\"0.02\"").doesNotContain("\"taxaDescontoMensal\":\"0.03\"");
        var enviados = ArgumentCaptor.<Map<String, Object>>captor();
        verify(sessao, times(2)).simular(enviados.capture(), any());
        assertThat(enviados.getAllValues()).extracting(mapa -> mapa.get("taxaDescontoMensal"))
                .containsExactly("0.02", "0.04");
    }

    @Test
    void sessaoExecutaTurnosIndependentesEPermiteLimparPremissas() {
        prepararSessao();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        var saida = executarSessao("primeiro\nSIM\n" + "x".repeat(4097) + "\n"
                + "cancelado\nSIM extra\n:limpar\nsegundo\nSIM\n:limpar\n:limpar\n:sair\nignorado\nSIM\n");

        assertThat(saida.resultados().lines()).hasSize(2);
        assertThat(saida.mensagens()).containsSubsequence("PEDIDO_INVALIDO", "CANCELADA",
                "Memória da sessão limpa.", "Memória da sessão limpa.", "Memória da sessão vazia.");
        var prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(modelo, times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues()).extracting(prompt -> prompt.getUserMessage().getText())
                .containsExactly("primeiro", "cancelado", "segundo");
        verify(sessao, times(2)).simular(any(), any());
        assertThat(executarSessao(":limpar\n").mensagens()).contains("Memória da sessão vazia.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"AGENDA_INACESSIVEL", "FALHA_RDE", "PARAMETROS_INVALIDOS"})
    void sessaoTrataFalhasEstruturadasSemReterPremissasDoTurno(String codigo) {
        prepararSessao();
        var falha = CallToolResult.builder(List.of()).isError(true)
                .structuredContent(Map.of("estado", "FALHA", "codigo", codigo, "mensagem", "Falha fictícia."))
                .build();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens(), falha);

        var saida = executarSessao("primeiro\nSIM\nsegundo\nSIM\n:limpar\n");

        assertThat(saida.resultados().lines()).hasSize(2);
        assertThat(saida.mensagens()).contains("PARAMETROS_INVALIDOS".equals(codigo)
                ? "Memória da sessão limpa." : "Memória da sessão vazia.");
    }

    @Test
    void sessaoLimpaMemoriaEmFalhaDeTransporteENaoReenvia() {
        prepararSessao();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens())
                .thenThrow(new IllegalStateException("Detalhes remotos"));

        var saida = executarSessao("primeiro\nSIM\nsegundo\nSIM\n:limpar\n");

        assertThat(saida.resultados().lines()).hasSize(1);
        assertThat(saida.mensagens()).contains("FALHA_MCP", "Memória da sessão vazia.")
                .doesNotContain("Detalhes remotos");
        verify(sessao, times(2)).simular(any(), any());
    }

    @Test
    void sessaoEncerraPorEofSemConfirmacao() {
        prepararSessao();

        var saida = executarSessao("primeiro\n");

        assertThat(saida.resultados()).isEmpty();
        assertThat(saida.mensagens()).contains("CANCELADA");
        verificarSomenteDescoberta();
    }

    private void prepararSessao() {
        descobertaEm(0);
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComPropostas(1));
    }

    private SaidaSessao executarSessao(String texto) {
        var entrada = new BufferedInputStream(new ByteArrayInputStream(texto.getBytes(StandardCharsets.UTF_8)));
        var resultados = new ByteArrayOutputStream();
        var mensagens = new ByteArrayOutputStream();
        try (var stdout = new PrintStream(resultados, false, StandardCharsets.UTF_8);
                var stderr = new PrintStream(mensagens, false, StandardCharsets.UTF_8)) {
            AgenteFinanciamento.executarSessao(entrada, stdout, stderr,
                    (pedido, confirmar) -> jornada.executarTurno(pedido, sessao, confirmar));
        }
        return new SaidaSessao(resultados.toString(StandardCharsets.UTF_8), mensagens.toString(StandardCharsets.UTF_8));
    }

    private static CallToolResult respostaSemItens() {
        return CallToolResult.builder(List.of()).structuredContent(Map.of("estado", "SEM_ITENS",
                "fotografia", Map.of(), "referenciaAgenda", "agenda-fixture", "exclusoes", List.of())).build();
    }

    private record SaidaSessao(String resultados, String mensagens) { }

    @Test
    void encerraAntesDoModeloQuandoDescobertaEsgotaOrcamento() {
        descobertaEm(30);

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("TEMPO_MODELO_ESGOTADO");

        verifyNoInteractions(modelo);
        verificarSomenteDescoberta();
    }

    @Test
    void descontaTempoDaDescobertaECancelaModeloSemReenviar() throws Exception {
        descobertaEm(28);
        var interrompido = new CompletableFuture<Boolean>();
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            try {
                new CountDownLatch(1).await();
                throw new AssertionError();
            } catch (InterruptedException falha) {
                interrompido.complete(true);
                return null;
            }
        });

        assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
                assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                        .hasMessage("TEMPO_MODELO_ESGOTADO"));

        assertThat(interrompido.get(2, TimeUnit.SECONDS)).isTrue();
        verify(modelo).call(any(Prompt.class));
        verificarSomenteDescoberta();
    }

    @Test
    void descartaPropostaRecebidaNoLimiteCompartilhado() {
        descobertaEm(8);
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            avancar(22);
            return respostaComPropostas(1);
        });

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("TEMPO_MODELO_ESGOTADO");

        verificarSomenteDescoberta();
    }

    @Test
    void excluiEsperaPelaConfirmacaoDoPrazoAtivoEPreservaLimiteMcp() {
        descobertaEm(8);
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            avancar(21);
            return respostaComPropostas(1);
        });
        var resultado = Map.of("estado", "SEM_ITENS", "fotografia", Map.of(),
                "referenciaAgenda", "agenda-fixture", "exclusoes", List.of());
        var prazoFerramenta = Duration.ofSeconds(23);
        when(sessao.simular(ARGUMENTOS, prazoFerramenta))
                .thenReturn(CallToolResult.builder(List.of()).structuredContent(resultado).build());

        assertThat(jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(premissas).isEqualTo("{\"tarifa\":null}");
            avancar(80);
            return true;
        })).contains("\"estado\":\"SEM_ITENS\"");

        verify(sessao).simular(ARGUMENTOS, prazoFerramenta);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void recusaPropostaAusenteOuMultipla(int quantidade) {
        descobertaEm(0);
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComPropostas(quantidade));

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("PROPOSTA_INVALIDA");

        verificarSomenteDescoberta();
    }

    private void descobertaEm(long segundos) {
        descobertaEm(segundos, """
                        {"type":"object","required":["tarifa"],"properties":{"tarifa":{"type":["string","null"]}}}
                        """);
    }

    private void descobertaEm(long segundos, String schema) {
        when(sessao.descobrir()).thenAnswer(chamada -> {
            avancar(segundos);
            return contrato(schema);
        });
    }

    private static ClienteMcpFinanciamento.ContratoSimulacao contrato(String schema) {
        var definicao = ToolDefinition.builder().name(FERRAMENTA).description("Simulação fictícia.")
                .inputSchema(schema).build();
        return new ClienteMcpFinanciamento.ContratoSimulacao(definicao, Map.of("type", "object"));
    }

    private void avancar(long segundos) {
        nanoTempo.addAndGet(Duration.ofSeconds(segundos).toNanos());
    }

    private void verificarSomenteDescoberta() {
        verify(sessao).descobrir();
        verifyNoMoreInteractions(sessao);
    }

    private static ChatResponse respostaComPropostas(int quantidade) {
        return respostaComArgumentos("{\"tarifa\":null}", quantidade);
    }

    private static ChatResponse respostaComArgumentos(String argumentos, int quantidade) {
        var chamada = new AssistantMessage.ToolCall("fixture", "function", FERRAMENTA, argumentos);
        var mensagem = AssistantMessage.builder().toolCalls(Collections.nCopies(quantidade, chamada)).build();
        return new ChatResponse(List.of(new Generation(mensagem)));
    }
}
