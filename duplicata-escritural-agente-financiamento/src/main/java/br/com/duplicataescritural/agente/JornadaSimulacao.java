package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Function;
import javax.net.ssl.SSLContext;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

public final class JornadaSimulacao {
    static final int MAX_PEDIDO_BYTES = 4096;
    static final int JANELA_CONTEXTO = 4096;
    private static final int MAX_PREMISSAS_SESSAO_BYTES = 2048;
    static final int MAX_TOKENS = 1024;
    static final String PRAZO_INTERPRETACAO = "prazoInterpretacao";
    private static final Duration LIMITE_DESCOBERTA_INTERPRETACAO = Duration.ofSeconds(30);
    private static final Duration LIMITE_MCP = Duration.ofSeconds(23);
    private static final Duration LIMITE_ATIVO = Duration.ofSeconds(70);
    private static final TypeRef<Map<String, Object>> OBJETO = new TypeRef<>() { };
    private static final Set<String> CAMPOS_FALHA = Set.of("estado", "codigo", "mensagem");
    private static final String INSTRUCOES = """
            Interprete um pedido independente de simulação de desconto. Proponha uma única chamada da ferramenta
            somente se todas as premissas obrigatórias estiverem explícitas neste pedido: Agenda, IUDs, taxa de
            desconto mensal, enquadramento do IOF e tarifa informada ou declarada desconhecida.
            Se faltar qualquer premissa, inclusive a taxa mensal, peça a informação faltante em texto, sem chamada
            de ferramenta. Não invente valores, não assuma taxa padrão e não reutilize premissas de outros pedidos.
            Se houver ambiguidade ou a solicitação estiver fora do escopo, não proponha chamada.
            Preserve os IUDs como texto. Converta a porcentagem mensal informada em fração decimal textual.
            Use tarifa nula somente quando declarada desconhecida.
            """;
    private static final String INSTRUCOES_RETOMADA = """
            Interprete uma retomada de simulação de desconto. Proponha somente uma chamada da ferramenta fornecida.
            A mensagem contém pedido e premissasAnteriores. Preserve exatamente referenciaAgenda e a lista ordenada iuds.
            Altere apenas taxaDescontoMensal, enquadramentoIof ou tarifa quando o pedido trouxer a nova premissa explícita.
            Converta a porcentagem mensal informada em fração decimal textual. Preserve null como tarifa desconhecida.
            Se o pedido mudar o recorte, for ambíguo ou exigir dados atuais fora do contrato, não proponha chamada.
            """;
    private static final List<String> CAMPOS_PREMISSAS =
            List.of("referenciaAgenda", "iuds", "taxaDescontoMensal", "enquadramentoIof", "tarifa");

    private final ChatModel modelo;
    private final LongSupplier nanoTempo;
    private final MetricasInferencia metricas;

    public JornadaSimulacao(ChatModel modelo) {
        this(modelo, System::nanoTime);
    }

    JornadaSimulacao(ChatModel modelo, LongSupplier nanoTempo) {
        this(modelo, nanoTempo, MetricasInferencia.DESATIVADAS);
    }

    JornadaSimulacao(ChatModel modelo, LongSupplier nanoTempo, MetricasInferencia metricas) {
        this.modelo = modelo;
        this.nanoTempo = nanoTempo;
        this.metricas = metricas;
    }

    public String executar(String pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), recurso, token, tls, confirmar).resposta();
    }

    Turno executarTurno(Pedido pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        return medirTurno(etapa -> {
            try (var sessao = new ClienteMcpFinanciamento().abrir(recurso, token, tls)) {
                return processarTurno(pedido, sessao, confirmar, etapa);
            }
        });
    }

    String executar(String pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return executarTurno(new Pedido(pedido, null), sessao, confirmar).resposta();
    }

    Turno executarTurno(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        return medirTurno(etapa -> processarTurno(pedido, sessao, confirmar, etapa));
    }

    private Turno medirTurno(Function<MetricasInferencia.Etapa, Turno> executar) {
        try (var etapa = metricas.etapa("financeira", "turno")) {
            try {
                return executar.apply(etapa);
            } catch (Falha falha) {
                etapa.resultado(falha.resultadoTelemetria);
                throw falha;
            } catch (RuntimeException | Error falha) {
                etapa.resultado("falha");
                throw falha;
            }
        }
    }

    private Turno processarTurno(Pedido pedido, ClienteMcpFinanciamento.Sessao sessao,
            Predicate<String> confirmar, MetricasInferencia.Etapa turno) {
        validarPedido(pedido.texto());
        boolean retomada = pedido.premissasAnteriores() != null;
        var anteriores = retomada ? objeto(pedido.premissasAnteriores()) : Map.<String, Object>of();
        var entrada = retomada ? json(Map.of("pedido", pedido.texto(), "premissasAnteriores", anteriores)) : pedido.texto();
        if (retomada && entrada.getBytes(StandardCharsets.UTF_8).length > MAX_PEDIDO_BYTES) {
            throw new Falha("CONTEXTO_EXCEDIDO");
        }
        long inicio = nanoTempo.getAsLong();
        ClienteMcpFinanciamento.ContratoSimulacao contrato;
        try (var etapa = metricas.etapa("financeira", "mcp_descoberta")) {
            contrato = sessao.descobrir();
            etapa.resultado("sucesso");
        }

        Map<String, Object> argumentos;
        String apresentacao;
        try (var etapa = metricas.etapa("financeira", "interpretacao")) {
            try {
                argumentos = interpretar(entrada, retomada, contrato.entrada(), inicio);
                if (!McpJsonDefaults.getSchemaValidator().validate(
                        objeto(contrato.entrada().inputSchema()), argumentos).valid()) {
                    throw new Falha("ARGUMENTOS_INVALIDOS");
                }
                var premissas = json(argumentos);
                apresentacao = retomada ? apresentarRetomada(anteriores, argumentos, premissas) : premissas;
                etapa.resultado("sucesso");
            } catch (Falha falha) {
                etapa.resultado(falha.resultadoTelemetria);
                throw falha;
            }
        }

        long antesDaConfirmacao = nanoTempo.getAsLong();
        exigirPrazoInterpretacao(inicio, antesDaConfirmacao);
        try (var etapa = metricas.etapa("financeira", "confirmacao")) {
            if (!confirmar.test(apresentacao)) {
                etapa.resultado("cancelada");
                throw new Falha("CANCELADA");
            }
            etapa.resultado("confirmada");
        }
        inicio += nanoTempo.getAsLong() - antesDaConfirmacao;
        var prazo = restante(inicio, LIMITE_MCP);

        CallToolResult resposta;
        Map<?, ?> dados;
        try (var etapa = metricas.etapa("financeira", "mcp_chamada")) {
            try {
                resposta = sessao.simular(argumentos, prazo);
            } catch (RuntimeException falha) {
                var encerramento = new Falha(reactor.core.Exceptions.unwrap(falha) instanceof TimeoutException
                        || falha.getCause() instanceof TimeoutException ? "TEMPO_MCP_ESGOTADO" : "FALHA_MCP");
                etapa.resultado(encerramento.resultadoTelemetria);
                throw encerramento;
            }
            dados = validarResposta(resposta, contrato.saida());
            etapa.resultado(Boolean.TRUE.equals(resposta.isError()) ? "rejeitada" : "sucesso");
        }
        var resultado = json(dados);
        restante(inicio, LIMITE_ATIVO);
        if (Boolean.TRUE.equals(resposta.isError())) {
            turno.resultado("rejeitada");
            return new Turno(resultado, null, !"PARAMETROS_INVALIDOS".equals(dados.get("codigo")));
        }
        var retidas = new LinkedHashMap<String, Object>();
        for (var campo : CAMPOS_PREMISSAS) {
            if (argumentos.containsKey(campo)) {
                retidas.put(campo, argumentos.get(campo));
            }
        }
        var memoria = json(retidas);
        turno.resultado("sucesso");
        return new Turno(resultado,
                memoria.getBytes(StandardCharsets.UTF_8).length <= MAX_PREMISSAS_SESSAO_BYTES ? memoria : null, true);
    }

    static void validarPedido(String pedido) {
        if (pedido == null || pedido.isBlank() || pedido.getBytes(StandardCharsets.UTF_8).length > MAX_PEDIDO_BYTES) {
            throw new Falha("PEDIDO_INVALIDO");
        }
    }

    private Map<String, Object> interpretar(String pedido, boolean retomada, ToolDefinition definicao, long inicio) {
        ToolCallback somenteDescricao = new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return definicao;
            }

            @Override
            public String call(String argumentos) {
                throw new UnsupportedOperationException("A execução depende de confirmação local.");
            }
        };
        LongSupplier prazoRestante = () -> exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong());
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(somenteDescricao).maxTokens(MAX_TOKENS)
                .toolContext(PRAZO_INTERPRETACAO, prazoRestante).build();
        var instrucoes = retomada ? INSTRUCOES_RETOMADA : INSTRUCOES;
        var prompt = new Prompt(List.of(new SystemMessage(instrucoes), new UserMessage(pedido)), opcoes);
        var tarefa = new FutureTask<>(() -> modelo.call(prompt));
        exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong());
        try {
            Thread.startVirtualThread(tarefa);
            var resposta = tarefa.get(exigirPrazoInterpretacao(inicio, nanoTempo.getAsLong()), TimeUnit.NANOSECONDS);
            if (resposta != null && resposta.getResults().isEmpty()) {
                throw new Falha("PROPOSTA_INVALIDA", "abstencao");
            }
            if (resposta == null || resposta.getResults().size() != 1) {
                throw new Falha("PROPOSTA_INVALIDA");
            }
            var uso = resposta.getMetadata().getUsage();
            var chamadas = resposta.getResult().getOutput().getToolCalls();
            if (retomada && uso != null && uso.getPromptTokens() != null
                    && uso.getPromptTokens() > JANELA_CONTEXTO - MAX_TOKENS) {
                throw new Falha("CONTEXTO_EXCEDIDO");
            }
            if (chamadas.isEmpty()) {
                throw new Falha(retomada ? "RETOMADA_INVALIDA" : "PROPOSTA_INVALIDA", "abstencao");
            }
            if ((uso != null && uso.getCompletionTokens() != null && uso.getCompletionTokens() > MAX_TOKENS)
                    || chamadas.size() != 1 || !definicao.name().equals(chamadas.getFirst().name())) {
                throw new Falha("PROPOSTA_INVALIDA");
            }
            var argumentos = chamadas.getFirst().arguments();
            if (argumentos == null || argumentos.getBytes(StandardCharsets.UTF_8).length > 16 * 1024) {
                throw new Falha("ARGUMENTOS_INVALIDOS");
            }
            return objeto(argumentos);
        } catch (TimeoutException falha) {
            throw new Falha("TEMPO_MODELO_ESGOTADO");
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new Falha("INTERROMPIDA");
        } catch (java.util.concurrent.ExecutionException falha) {
            throw new Falha(retomada ? "FALHA_MODELO_RETOMADA" : "FALHA_MODELO");
        } finally {
            tarefa.cancel(true);
        }
    }

    private static String apresentarRetomada(Map<String, Object> anteriores, Map<String, Object> argumentos,
            String premissas) {
        if (anteriores.get("referenciaAgenda") == null || anteriores.get("iuds") == null
                || !Objects.equals(anteriores.get("referenciaAgenda"), argumentos.get("referenciaAgenda"))
                || !Objects.equals(anteriores.get("iuds"), argumentos.get("iuds"))) {
            throw new Falha("RECORTE_ALTERADO");
        }
        var reaproveitadas = CAMPOS_PREMISSAS.stream()
                .filter(campo -> anteriores.containsKey(campo) && argumentos.containsKey(campo)
                        && Objects.equals(anteriores.get(campo), argumentos.get(campo)))
                .toList();
        return premissas + "\nPremissas reaproveitadas: " + String.join(", ", reaproveitadas) + ".";
    }

    private static Map<?, ?> validarResposta(CallToolResult resposta, Map<String, Object> schema) {
        if (resposta == null || !(resposta.structuredContent() instanceof Map<?, ?> dados)
                || !McpJsonDefaults.getSchemaValidator().validate(schema, dados).valid()
                || !(dados.get("estado") instanceof String estado)) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        boolean erro = Boolean.TRUE.equals(resposta.isError());
        boolean coerente = switch (estado) {
            case "FALHA" -> erro && dados.keySet().equals(CAMPOS_FALHA);
            case "CALCULADA" -> !erro && dados.containsKey("desconto");
            case "INDETERMINADA", "IMPEDIDA" -> !erro && dados.containsKey("impedimentos")
                    && !dados.containsKey("desconto") && !dados.containsKey("custos");
            case "SEM_ITENS" -> !erro && !dados.containsKey("desconto") && !dados.containsKey("custos");
            default -> false;
        };
        if (!coerente || (!erro && (!dados.containsKey("fotografia") || !dados.containsKey("referenciaAgenda")
                || !dados.containsKey("exclusoes") || dados.containsKey("codigo") || dados.containsKey("mensagem")))) {
            throw new Falha("RESPOSTA_MCP_INVALIDA");
        }
        return dados;
    }

    private static Map<String, Object> objeto(String json) {
        try {
            var objeto = McpJsonDefaults.getMapper().readValue(json, OBJETO);
            if (objeto != null) {
                return objeto;
            }
        } catch (IOException | IllegalArgumentException falha) {
            // Não reproduzir os argumentos recebidos.
        }
        throw new Falha("ARGUMENTOS_INVALIDOS");
    }

    private static String json(Object dados) {
        try {
            return McpJsonDefaults.getMapper().writeValueAsString(dados);
        } catch (IOException falha) {
            throw new Falha("SERIALIZACAO_INVALIDA");
        }
    }

    private static long exigirPrazoInterpretacao(long inicio, long agora) {
        long restante = LIMITE_DESCOBERTA_INTERPRETACAO.toNanos() - (agora - inicio);
        if (restante <= 0) {
            throw new Falha("TEMPO_MODELO_ESGOTADO");
        }
        return restante;
    }

    private Duration restante(long inicio, Duration limiteDaEtapa) {
        long restante = LIMITE_ATIVO.toNanos() - (nanoTempo.getAsLong() - inicio);
        if (restante <= 0) {
            throw new Falha("TEMPO_TOTAL_ESGOTADO");
        }
        return Duration.ofNanos(Math.min(restante, limiteDaEtapa.toNanos()));
    }

    record Pedido(String texto, String premissasAnteriores) { }

    record Turno(String resposta, String premissas, boolean atualizarMemoria) { }

    static final class Falha extends RuntimeException {
        private final String resultadoTelemetria;

        Falha(String codigo) {
            this(codigo, switch (codigo) {
                case "CANCELADA" -> "cancelada";
                case "TEMPO_MODELO_ESGOTADO", "TEMPO_MCP_ESGOTADO", "TEMPO_TOTAL_ESGOTADO" -> "timeout";
                case "PROPOSTA_INVALIDA", "ARGUMENTOS_INVALIDOS", "RECORTE_ALTERADO", "PEDIDO_INVALIDO",
                        "RETOMADA_INVALIDA", "CONTEXTO_EXCEDIDO" -> "rejeitada";
                default -> "falha";
            });
        }

        private Falha(String codigo, String resultadoTelemetria) {
            super(codigo);
            this.resultadoTelemetria = resultadoTelemetria;
        }

        boolean limparMemoria() {
            return switch (getMessage()) {
                case "PEDIDO_INVALIDO", "PROPOSTA_INVALIDA", "ARGUMENTOS_INVALIDOS", "CANCELADA",
                        "TEMPO_MODELO_ESGOTADO", "FALHA_MODELO", "FALHA_MODELO_RETOMADA",
                        "RETOMADA_SEM_CONTEXTO", "RETOMADA_INVALIDA", "RECORTE_ALTERADO", "CONTEXTO_EXCEDIDO" -> false;
                default -> true;
            };
        }
    }
}
