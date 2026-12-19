package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import javax.net.ssl.SSLContext;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class JornadaSimulacao {
    static final int MAX_PEDIDO_BYTES = 4096;
    private static final int MAX_TOKENS = 1024;
    private static final Duration LIMITE_MODELO = Duration.ofSeconds(30);
    private static final Duration LIMITE_MCP = Duration.ofSeconds(23);
    private static final Duration LIMITE_ATIVO = Duration.ofSeconds(70);
    private static final TypeRef<Map<String, Object>> OBJETO = new TypeRef<>() { };
    private static final Set<String> CAMPOS_FALHA = Set.of("estado", "codigo", "mensagem");
    private static final String INSTRUCOES = """
            Interprete um pedido de simulação de desconto. Proponha somente uma chamada da ferramenta fornecida.
            Use somente premissas explícitas do pedido. Preserve os IUDs como texto. Converta a porcentagem
            mensal informada em fração decimal textual. Use tarifa nula somente quando declarada desconhecida.
            Se faltar informação, houver ambiguidade ou a solicitação estiver fora do escopo, não proponha chamada.
            """;

    private final ChatModel modelo;

    public JornadaSimulacao(ChatModel modelo) {
        this.modelo = modelo;
    }

    public static JornadaSimulacao comOllamaLocal() {
        var http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofSeconds(2)).build();
        var requisicoes = new JdkClientHttpRequestFactory(http);
        requisicoes.setReadTimeout(LIMITE_MODELO);
        return new JornadaSimulacao(modeloOllama(RestClient.builder().requestFactory(requisicoes)));
    }

    static ChatModel modeloOllama(RestClient.Builder cliente) {
        var api = OllamaApi.builder().baseUrl("http://127.0.0.1:11434")
                .restClientBuilder(cliente).build();
        var modelo = OllamaChatModel.builder().ollamaApi(api)
                .retryTemplate(new RetryTemplate(RetryPolicy.builder().maxRetries(0).build()))
                .options(OllamaChatOptions.builder().model("qwen2.5:1.5b")
                        .temperature(0.0).numGPU(0).numCtx(4096).numPredict(MAX_TOKENS)
                        .truncate(false).keepAlive("0").build())
                .build();
        return prompt -> {
            var ferramentas = (ToolCallingChatOptions) prompt.getOptions();
            var opcoes = modelo.getOptions().mutate().toolCallbacks(ferramentas.getToolCallbacks()).build();
            return modelo.call(prompt.mutate().chatOptions(opcoes).build());
        };
    }

    public String executar(String pedido, URI recurso, String token, SSLContext tls, Predicate<String> confirmar) {
        try (var sessao = new ClienteMcpFinanciamento().abrir(recurso, token, tls)) {
            return executar(pedido, sessao, confirmar);
        }
    }

    String executar(String pedido, ClienteMcpFinanciamento.Sessao sessao, Predicate<String> confirmar) {
        validarPedido(pedido);
        long inicio = System.nanoTime();
        var contrato = sessao.descobrir();
        var argumentos = interpretar(pedido, contrato.entrada(), restante(inicio, LIMITE_MODELO));
        if (!McpJsonDefaults.getSchemaValidator().validate(objeto(contrato.entrada().inputSchema()), argumentos).valid()) {
            throw new Falha("ARGUMENTOS_INVALIDOS");
        }

        var premissas = json(argumentos);
        long antesDaConfirmacao = System.nanoTime();
        if (!confirmar.test(premissas)) {
            throw new Falha("CANCELADA");
        }
        inicio += System.nanoTime() - antesDaConfirmacao;
        var prazo = restante(inicio, LIMITE_MCP);

        CallToolResult resposta;
        try {
            resposta = sessao.simular(argumentos, prazo);
        } catch (RuntimeException falha) {
            throw new Falha(reactor.core.Exceptions.unwrap(falha) instanceof TimeoutException
                    || falha.getCause() instanceof TimeoutException
                    ? "TEMPO_MCP_ESGOTADO" : "FALHA_MCP");
        }
        var resultado = apresentar(resposta, contrato.saida());
        restante(inicio, LIMITE_ATIVO);
        return resultado;
    }

    static void validarPedido(String pedido) {
        if (pedido == null || pedido.isBlank() || pedido.getBytes(StandardCharsets.UTF_8).length > MAX_PEDIDO_BYTES) {
            throw new Falha("PEDIDO_INVALIDO");
        }
    }

    private Map<String, Object> interpretar(String pedido, ToolDefinition definicao, Duration prazo) {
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
        var opcoes = ToolCallingChatOptions.builder().toolCallbacks(somenteDescricao).maxTokens(MAX_TOKENS).build();
        var prompt = new Prompt(List.of(new SystemMessage(INSTRUCOES), new UserMessage(pedido)), opcoes);
        var tarefa = new FutureTask<>(() -> modelo.call(prompt));
        Thread.startVirtualThread(tarefa);
        try {
            var resposta = tarefa.get(prazo.toNanos(), TimeUnit.NANOSECONDS);
            if (resposta == null || resposta.getResults().size() != 1) {
                throw new Falha("PROPOSTA_INVALIDA");
            }
            var uso = resposta.getMetadata().getUsage();
            var chamadas = resposta.getResult().getOutput().getToolCalls();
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
            throw new Falha("FALHA_MODELO");
        } finally {
            tarefa.cancel(true);
        }
    }

    static String apresentar(CallToolResult resposta, Map<String, Object> schema) {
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
        return json(dados);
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

    private static Duration restante(long inicio, Duration limiteDaEtapa) {
        long restante = LIMITE_ATIVO.toNanos() - (System.nanoTime() - inicio);
        if (restante <= 0) {
            throw new Falha("TEMPO_TOTAL_ESGOTADO");
        }
        return Duration.ofNanos(Math.min(restante, limiteDaEtapa.toNanos()));
    }

    static final class Falha extends RuntimeException {
        Falha(String codigo) {
            super(codigo);
        }
    }
}
