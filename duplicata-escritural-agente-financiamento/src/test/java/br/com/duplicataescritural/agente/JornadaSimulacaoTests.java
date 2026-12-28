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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.modelcontextprotocol.json.TypeRef;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class JornadaSimulacaoTests {
    private static final String FERRAMENTA = "simular_desconto_duplicatas";
    private static final String PEDIDO = "Simule o desconto com tarifa desconhecida.";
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
    private final PrometheusMeterRegistry registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private final MetricasInferencia metricas = new MetricasInferencia(registro);
    private final JornadaSimulacao jornada = new JornadaSimulacao(modelo, nanoTempo::get, metricas);

    @ParameterizedTest
    @ValueSource(strings = {"ia.jornada", "ia.guardrails.bloqueios"})
    void falhaDeRegistroPreservaCancelamentoESuprimeCaptura(String medicao, @TempDir Path destino) throws Exception {
        prepararRetomada();
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var falhou = new AtomicBoolean();
        registro.config().onMeterAdded(medidor -> {
            if (medicao.equals(medidor.getId().getName())) {
                falhou.set(true);
                throw new IllegalStateException("Registro de teste indisponível.");
            }
        });
        var metricas = new MetricasInferencia(registro, true);
        var instrumentada = new JornadaSimulacao(modelo, nanoTempo::get, metricas);

        assertThatThrownBy(() -> instrumentada.executar(PEDIDO, sessao, proposta -> false))
                .hasMessage("CANCELADA");
        verificarSomenteDescoberta();
        assertThat(falhou).isTrue();
        assertThat(MetricasInferencia.traceparent()).isNull();
        metricas.exportar(destino, Instant.now());
        try (var arquivos = Files.list(destino)) {
            assertThat(arquivos.toList()).isEmpty();
        }
    }

    @Test
    void entradasETracesDistintosReutilizamAsSeriesDaJornada(@TempDir Path destino) throws Exception {
        descobertaEm(0, SCHEMA_RETOMADA);
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metricas = new MetricasInferencia(registro, true);
        var instrumentada = new JornadaSimulacao(modelo, nanoTempo::get, metricas);
        List<String> seriesIniciais = List.of();
        for (int i = 1; i <= 30; i++) {
            var agenda = "agenda-privada-" + i;
            var iud = "%020d".formatted(i + 100);
            when(modelo.call(any(Prompt.class))).thenReturn(respostaComArgumentos(
                    CENARIO.replace("agenda-fixture", agenda).replace("00000000000000000001", iud), 1));
            when(sessao.simular(any(), any())).thenReturn(respostaSemItens(agenda, iud));
            instrumentada.executar("Pedido distinto " + i, sessao, proposta -> true);
            assertThatThrownBy(() -> instrumentada.executar("Pedido cancelado " + iud, sessao, proposta -> false))
                    .hasMessage("CANCELADA");
            var scrape = registro.scrape("application/openmetrics-text; version=1.0.0");
            var series = scrape.lines().filter(linha -> linha.startsWith("ia_jornada_") || linha.startsWith("ia_guardrails_"))
                    .map(linha -> linha.split(" ", 2)[0]).sorted().toList();
            if (i == 1) {
                seriesIniciais = series;
                assertThat(series).hasSize(7 * 3 + 1);
                for (var sufixo : List.of("count", "sum", "max")) {
                    assertThat(series.stream().filter(linha -> linha.startsWith("ia_jornada_seconds_" + sufixo + "{")))
                            .hasSize(7);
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
                    .map(linha -> linha.split("\"traceId\":\"")[1].split("\"")[0]).distinct()).hasSize(60);
            assertThat(Files.readString(captura.resolve("snapshot.openmetrics")))
                    .contains("etapa=\"turno\",jornada=\"financeira\",resultado=\"sucesso\"} 30 ",
                            "ia_guardrails_bloqueios_total{jornada=\"financeira\",motivo=\"confirmacao_cancelada\"} 30.0 ");
        }
    }

    @Test
    void confirmaTetoDeMotivosFinanceiros() {
        for (var motivo : MetricasInferencia.MotivoBloqueio.values()) {
            metricas.bloqueio(motivo);
            metricas.bloqueio(motivo);
        }
        assertThat(registro.find("ia.guardrails.bloqueios").counters()).hasSize(10).allSatisfy(medidor -> {
            assertThat(medidor.getId().getTags()).hasSize(2);
            assertThat(medidor.getId().getTag("jornada")).isEqualTo("financeira");
            assertThat(medidor.count()).isEqualTo(2);
        });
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
        verify(sessao, times(3)).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"agenda-diferente", "iuds-invertidos", "schema-incompativel", "confirmacao-negada", "ambigua"})
    void retomadaInvalidaOuCanceladaNaoExecutaFerramenta(String caso, @TempDir Path destino) throws Exception {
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
            when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(contrato(SCHEMA_RETOMADA), contrato(novoSchema));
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
        var motivo = switch (caso) {
            case "schema-incompativel" -> "argumentos_invalidos";
            case "confirmacao-negada" -> "confirmacao_cancelada";
            case "ambigua" -> "abstencao";
            default -> "recorte_alterado";
        };
        assertThat(registro.find("ia.guardrails.bloqueios").tag("motivo", motivo).counter().count()).isEqualTo(1);
        metricas.exportar(destino, Instant.now());
    }

    @Test
    void rejeitaRetomadaSemAlteracaoInformadaOuAcimaDoOrcamentoDeBytes() {
        prepararRetomada();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        var saida = executarSessao("primeiro\nSIM\n:retomar\n:retomar " + "á".repeat(2000) + "\n");

        assertThat(saida.mensagens()).contains("RETOMADA_INVALIDA", "CONTEXTO_EXCEDIDO");
        verify(modelo).call(any(Prompt.class));
        verify(sessao).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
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
    @ValueSource(strings = {"AGENDA_INACESSIVEL", "ERRO_REMOTO", "PARAMETROS_INVALIDOS"})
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
        return respostaSemItens("agenda-fixture");
    }

    private static CallToolResult respostaSemItens(String referenciaAgenda) {
        return respostaSemItens(referenciaAgenda, "00000000000000000001");
    }

    private static CallToolResult respostaSemItens(String referenciaAgenda, String primeiroIud) {
        return CallToolResult.builder(List.of()).structuredContent(Map.of("estado", "SEM_ITENS",
                "fotografia", Map.of(), "referenciaAgenda", referenciaAgenda, "selecionadas", List.of(),
                "exclusoes", List.of(exclusao(primeiroIud), exclusao("00000000000000000002")))).build();
    }

    private static Map<String, Object> exclusao(String iud) {
        return Map.of("iud", iud, "motivo", "AUSENTE_NA_FOTOGRAFIA", "motivosElegibilidade", List.of());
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
        var prazoFerramenta = Duration.ofSeconds(23);
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens());

        assertThat(jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(premissas).startsWith("{\"referenciaAgenda\":\"agenda-fixture\"")
                    .endsWith("\"enquadramentoIof\":\"REGIME_GERAL_PJ\",\"tarifa\":null}");
            avancar(80);
            return true;
        })).contains("\"estado\":\"SEM_ITENS\"");

        var enviados = ArgumentCaptor.<Map<String, Object>>captor();
        verify(sessao).simular(enviados.capture(), eq(prazoFerramenta));
        assertThat(enviados.getValue()).containsEntry("referenciaAgenda", "agenda-fixture").containsEntry("tarifa", null);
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

    @ParameterizedTest
    @ValueSource(strings = {"campo-duplicado", "conteudo-residual", "taxa-ausente"})
    void propostaInvalidaEncerraAntesDaConfirmacao(String caso) {
        descobertaEm(0);
        var proposta = switch (caso) {
            case "campo-duplicado" -> CENARIO.replace("\"tarifa\":null", "\"tarifa\":null,\"tarifa\":null");
            case "conteudo-residual" -> CENARIO + "{}";
            default -> CENARIO.replace("\"taxaDescontoMensal\":\"0.02\",", "");
        };
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComArgumentos(proposta, 1));

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("ARGUMENTOS_INVALIDOS");
        verificarSomenteDescoberta();
    }

    @Test
    void taxaPropostaMasAusenteNoPedidoFicaSujeitaAConfirmacao() {
        descobertaEm(0);
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComPropostas(1));

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(premissas).contains("\"taxaDescontoMensal\":\"0.02\"");
            verificarSomenteDescoberta();
            return false;
        })).hasMessage("CANCELADA");
        verificarSomenteDescoberta();
    }

    @Test
    void descartaRespostaDeOutraAgendaAntesDeAtualizarAMemoria(@TempDir Path destino) throws Exception {
        prepararSessao();
        when(sessao.simular(any(), any())).thenReturn(respostaSemItens(), respostaSemItens("outra-agenda"));

        var saida = executarSessao("primeiro\nSIM\nsegundo\nSIM\n:limpar\n");

        assertThat(saida.resultados().lines()).hasSize(1);
        assertThat(saida.resultados()).doesNotContain("outra-agenda");
        assertThat(saida.mensagens()).contains("RESPOSTA_MCP_INVALIDA", "Memória da sessão vazia.");
        verify(sessao, times(2)).simular(any(), any());
        assertThat(registro.find("ia.guardrails.bloqueios").tag("motivo", "resposta_mcp_invalida")
                .counter().count()).isEqualTo(1);
        metricas.exportar(destino, Instant.now());
        Files.writeString(destino.resolve("resposta-incompativel.txt"), saida.mensagens()
                + "Respostas publicadas: " + saida.resultados().lines().count() + " (somente a válida).\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"iud", "taxa", "iof", "tarifa", "campo-interno", "sem-custos", "sem-selecionadas",
            "recorte-incompleto", "exclusao-sobreposta", "calculada-excluida", "iof-incompleto", "liquido-sem-iof"})
    void rejeitaRespostaQueDivergeDasPremissasOuDoSchema(String caso) throws Exception {
        try (var arquivo = ClienteMcpFinanciamento.class.getResourceAsStream("/simulacao-mcp-v1.json")) {
            var schemas = ClienteMcpFinanciamento.JSON.readValue(arquivo.readAllBytes(),
                    new TypeRef<Map<String, Map<String, Object>>>() { });
            when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenReturn(
                    ClienteMcpFinanciamento.validarContrato(schemas.get("entrada"), schemas.get("saida")));
        }
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComPropostas(1));
        var dados = """
                {"estado":"CALCULADA","referenciaAgenda":"agenda-fixture",
                 "exclusoes":[{"iud":"00000000000000000002","motivo":"AUSENTE_NA_FOTOGRAFIA","motivosElegibilidade":[]}],
                 "selecionadas":[{"iud":"00000000000000000001","vencimento":"2027-01-23","valorNominal":"100.00"}],
                 "fotografia":{"referenciaEm":"2026-12-23T12:00:00Z","versao":"VERSIONADA","dataComercial":"2026-12-23"},
                 "desconto":{"dataAntecipacao":"2026-12-23","taxaDescontoMensal":"0.02","saldoRemanescenteTotal":"100.00",
                 "encargoFinanceiroTotal":"2.00","valorAntecipadoTotalAntesDeTributosETarifas":"98.00","duplicatas":[
                 {"iud":"00000000000000000001","vencimento":"2027-01-23","diasCorridos":31,"saldoRemanescente":"100.00",
                  "encargoFinanceiro":"2.00","valorAntecipadoAntesDeTributosETarifas":"98.00"}]},
                 "custos":{"enquadramentoIof":"REGIME_GERAL_PJ","motivosSemLiquido":["TARIFA_DESCONHECIDA","IOF_INDETERMINADO"],
                 "iof":{"estado":"INDETERMINADO","motivo":"VIGENCIA_FISCAL_FORA_DO_RECORTE"}}}
                 """;
        var incompativel = switch (caso) {
            case "iud" -> dados.replace("00000000000000000001", "00000000000000000003");
            case "taxa" -> dados.replace("\"0.02\"", "\"0.03\"");
            case "iof" -> dados.replace("REGIME_GERAL_PJ", "SIMPLES_NACIONAL_COMPROVADO");
            case "tarifa" -> dados.replace("\"enquadramentoIof\"", "\"tarifa\":\"0.00\",\"enquadramentoIof\"");
            case "sem-custos" -> dados.substring(0, dados.indexOf(",\n \"custos\"")) + "}";
            case "sem-selecionadas" -> dados.replaceFirst("\"selecionadas\":\\[[^]]+],", "");
            case "recorte-incompleto" -> dados.replaceFirst("\"exclusoes\":[^\n]+", "\"exclusoes\":[],");
            case "exclusao-sobreposta" -> dados.replace("00000000000000000002", "00000000000000000001");
            case "calculada-excluida" -> dados.replace("\"duplicatas\":[\n {\"iud\":\"00000000000000000001\"",
                    "\"duplicatas\":[\n {\"iud\":\"00000000000000000002\"");
            case "iof-incompleto" -> dados.replace(",\"motivo\":\"VIGENCIA_FISCAL_FORA_DO_RECORTE\"", "");
            case "liquido-sem-iof" -> dados.replace("\"enquadramentoIof\"", "\"valorLiquidoEstimado\":\"98.00\",\"enquadramentoIof\"");
            default -> dados.replace("\"referenciaEm\"", "\"campoExtra\":\"sentinela-ficticia\",\"referenciaEm\"");
        };
        assertThat(incompativel).isNotEqualTo(dados);
        var tipo = new TypeRef<Map<String, Object>>() { };
        when(sessao.simular(any(), any())).thenReturn(
                CallToolResult.builder(List.of()).structuredContent(ClienteMcpFinanciamento.JSON.readValue(dados, tipo)).build(),
                CallToolResult.builder(List.of()).structuredContent(ClienteMcpFinanciamento.JSON.readValue(incompativel, tipo)).build());

        assertThat(jornada.executar(PEDIDO, sessao, proposta -> true)).contains("CALCULADA");
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, proposta -> true))
                .hasMessage("RESPOSTA_MCP_INVALIDA");
        verify(sessao, times(2)).simular(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"nominal", "financeira", "impedida", "sem-itens"})
    void preservaEstadosSemCalculoERejeitaInconsistenciaDeIuds(String caso) {
        prepararSessao();
        String primeiro = "00000000000000000001";
        String segundo = "00000000000000000002";
        var dados = new java.util.HashMap<String, Object>(Map.of(
                "referenciaAgenda", "agenda-fixture", "fotografia", Map.of()));
        dados.put("estado", switch (caso) {
            case "impedida" -> "IMPEDIDA";
            case "sem-itens" -> "SEM_ITENS";
            default -> "INDETERMINADA";
        });
        if ("nominal".equals(caso)) {
            dados.put("exclusoes", List.of(Map.of("iud", primeiro, "motivo", "INDETERMINADO")));
            dados.put("impedimentos", List.of());
        } else if ("sem-itens".equals(caso)) {
            dados.put("selecionadas", List.of());
            dados.put("exclusoes", List.of(exclusao(primeiro), exclusao(segundo)));
        } else {
            dados.put("selecionadas", List.of(Map.of("iud", primeiro)));
            dados.put("exclusoes", List.of(exclusao(segundo)));
            dados.put("impedimentos", List.of(Map.of("iud", primeiro, "motivos",
                    List.of("impedida".equals(caso) ? "SALDO_REMANESCENTE_ZERO" : "SALDO_REMANESCENTE_DESCONHECIDO"))));
        }
        var invalido = new java.util.HashMap<>(dados);
        switch (caso) {
            case "nominal" -> invalido.put("exclusoes", List.of(exclusao(primeiro)));
            case "sem-itens" -> invalido.put("exclusoes", List.of(exclusao(primeiro)));
            case "impedida" -> invalido.put("impedimentos", List.of());
            default -> invalido.put("impedimentos", List.of(Map.of("iud", segundo,
                    "motivos", List.of("SALDO_REMANESCENTE_DESCONHECIDO"))));
        }
        when(sessao.simular(any(), any())).thenReturn(
                CallToolResult.builder(List.of()).structuredContent(dados).build(),
                CallToolResult.builder(List.of()).structuredContent(invalido).build());

        assertThat(jornada.executar(PEDIDO, sessao, proposta -> true)).contains((String) dados.get("estado"));
        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, proposta -> true))
                .hasMessage("RESPOSTA_MCP_INVALIDA");
    }

    @Test
    void recusaDerivaNosSchemasDescobertos(@TempDir Path destino) throws Exception {
        try (var arquivo = ClienteMcpFinanciamento.class.getResourceAsStream("/simulacao-mcp-v1.json")) {
            var schemas = ClienteMcpFinanciamento.JSON.readValue(arquivo.readAllBytes(),
                    new TypeRef<Map<String, Map<String, Object>>>() { });
            var entrada = schemas.get("entrada");
            var saida = schemas.get("saida");
            assertThatThrownBy(() -> ClienteMcpFinanciamento.validarContrato(
                    Map.of("type", "object", "additionalProperties", true), saida))
                    .hasMessage("Schema MCP incompatível.");
            assertThatThrownBy(() -> ClienteMcpFinanciamento.validarContrato(entrada, Map.of("type", "object")))
                    .hasMessage("Schema MCP incompatível.");
            when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenAnswer(chamada ->
                    ClienteMcpFinanciamento.validarContrato(entrada, Map.of("type", "object")));
            assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                    .hasMessage("Schema MCP incompatível.");
        }
        verifyNoInteractions(modelo);
        verificarSomenteDescoberta();
        assertThat(registro.find("ia.guardrails.bloqueios").tag("motivo", "contrato_mcp_incompativel")
                .counter().count()).isEqualTo(1);
        metricas.exportar(destino, Instant.now());
    }

    private void descobertaEm(long segundos) {
        descobertaEm(segundos, SCHEMA_RETOMADA);
    }

    private void descobertaEm(long segundos, String schema) {
        when(sessao.descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any())).thenAnswer(chamada -> {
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
        verify(sessao).descobrir(eq(ClienteMcpFinanciamento.SIMULAR), any());
        verifyNoMoreInteractions(sessao);
    }

    private static ChatResponse respostaComPropostas(int quantidade) {
        return respostaComArgumentos(CENARIO, quantidade);
    }

    private static ChatResponse respostaComArgumentos(String argumentos, int quantidade) {
        var chamada = new AssistantMessage.ToolCall("fixture", "function", FERRAMENTA, argumentos);
        var mensagem = AssistantMessage.builder().toolCalls(Collections.nCopies(quantidade, chamada)).build();
        return new ChatResponse(List.of(new Generation(mensagem)));
    }
}
