package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

import br.com.duplicataescritural.agente.MetricasInferencia.RespostaInvalida;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.core.LogLevel;
import com.openai.core.RequestOptions;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.FunctionTool;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseFunctionToolCall;
import com.openai.models.responses.ResponseOutputItem;
import com.openai.models.responses.ResponseStatus;
import com.openai.models.responses.ResponseUsage;
import com.openai.models.responses.Tool;
import com.openai.models.responses.ToolChoiceOptions;
import com.openai.models.responses.inputtokens.InputTokenCountParams;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class ConfiguracaoOpenAi {
    static final String DESTINO = "https://api.openai.com/v1";
    static final String ENVIO_AUTORIZADO = "envioOpenAiAutorizado";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final int LIMITE_CORPO = 64 * 1024;
    private static final Set<String> FERRAMENTAS = Set.of(ClienteMcpFinanciamento.SIMULAR, ClienteMcpFinanciamento.PLANEJAR);
    private static final Reasoning RACIOCINIO = Reasoning.builder().effort(ReasoningEffort.NONE).build();
    private static final Set<String> OPCOES_DE_GERACAO = Set.of("max_output_tokens", "store", "service_tier",
            "prompt_cache_options");

    private ConfiguracaoOpenAi() { }

    static ChatModel modelo(String nome, String chave) {
        return modelo(nome, chave, MetricasInferencia.DESATIVADAS);
    }

    static ChatModel modelo(String nome, String chave, MetricasInferencia metricas) {
        return modelo(nome, chave, DESTINO, Duration.ofSeconds(30), new OrcamentoOpenAi(), metricas);
    }

    static ChatModel modeloSimulado(String nome, String chave, int porta, Duration timeout, OrcamentoOpenAi orcamento) {
        return modeloSimulado(nome, chave, porta, timeout, orcamento, MetricasInferencia.DESATIVADAS);
    }

    static ChatModel modeloSimulado(String nome, String chave, int porta, Duration timeout, OrcamentoOpenAi orcamento,
            MetricasInferencia metricas) {
        return modelo(nome, chave, "http://127.0.0.1:" + porta + "/v1", timeout, orcamento, metricas);
    }

    private static ChatModel modelo(String nome, String chave, String baseUrl, Duration timeout,
            OrcamentoOpenAi orcamento, MetricasInferencia metricas) {
        if (!OrcamentoOpenAi.MODELO.equals(nome) || orcamento == null) {
            throw new IllegalArgumentException("Modelo ou orçamento OpenAI fora do perfil do ensaio.");
        }
        var cliente = OpenAIOkHttpClient.builder().apiKey(chave).baseUrl(baseUrl).timeout(timeout)
                .maxRetries(0).followRedirects(false).logLevel(LogLevel.OFF)
                .addInterceptor(cadeia -> {
                    var pedido = cadeia.request();
                    var corpo = pedido.body();
                    if (corpo == null || corpo.contentLength() < 0 || corpo.contentLength() > LIMITE_CORPO
                            || Thread.currentThread().isInterrupted()) {
                        throw new IOException("Requisição OpenAI indisponível ou interrompida.");
                    }
                    var resposta = cadeia.proceed(pedido.newBuilder()
                            .method(pedido.method(), corpoSemReenvio(corpo)).build());
                    try {
                        if (resposta.isSuccessful()) {
                            var bytes = resposta.peekBody(LIMITE_CORPO + 1L).bytes();
                            if (bytes.length > LIMITE_CORPO) {
                                throw new RespostaInvalida("Resposta OpenAI excede o limite.");
                            }
                            verificarEnvelope(JSON.readTree(bytes), pedido.url().encodedPath().endsWith("/input_tokens"));
                        }
                        return resposta;
                    } catch (IOException | RuntimeException falha) {
                        resposta.close();
                        throw falha;
                    }
                })
                .build();
        return prompt -> interpretar(cliente, orcamento, nome, chave, timeout, prompt, metricas);
    }

    private static ChatResponse interpretar(OpenAIClient cliente, OrcamentoOpenAi orcamento, String nome, String chave,
            Duration timeout, Prompt prompt, MetricasInferencia metricas) {
        long inicio = System.nanoTime();
        var opcoes = (ToolCallingChatOptions) prompt.getOptions();
        var contexto = opcoes.getToolContext();
        if (contexto == null || !Boolean.TRUE.equals(contexto.get(ENVIO_AUTORIZADO))) {
            metricas.bloqueio(MetricasInferencia.MotivoBloqueio.ENVIO_EXTERNO_SEM_CONFIRMACAO);
            throw new IllegalArgumentException("Envio OpenAI sem confirmação do turno.");
        }
        if (contexto == null || !(contexto.get(JornadaSimulacao.PRAZO_INTERPRETACAO) instanceof LongSupplier prazo)) {
            throw new IllegalArgumentException("Prazo da interpretação OpenAI indisponível.");
        }
        LongSupplier restante = () -> Math.min(prazo.getAsLong(), timeout.toNanos() - (System.nanoTime() - inicio));
        String pedido = prompt.getUserMessage().getText();
        if (pedido.contains(chave)) {
            metricas.bloqueio(MetricasInferencia.MotivoBloqueio.CREDENCIAL_NO_PEDIDO);
            throw new IllegalArgumentException("Credencial presente no pedido OpenAI.");
        }
        String instrucoes = prompt.getSystemMessage().getText();
        var definicoes = opcoes.getToolCallbacks().stream().map(callback -> callback.getToolDefinition()).toList();
        var nomes = definicoes.stream().map(ToolDefinition::name).toList();
        if (nomes.isEmpty() || nomes.size() > FERRAMENTAS.size()
                || nomes.stream().distinct().count() != nomes.size() || !FERRAMENTAS.containsAll(nomes)) {
            throw new IllegalArgumentException("Catálogo fora do perfil OpenAI.");
        }
        var ferramentas = definicoes.stream().map(ConfiguracaoOpenAi::ferramenta).map(Tool::ofFunction).toList();
        var contagem = InputTokenCountParams.builder().model(nome).instructions(instrucoes).input(pedido)
                .tools(ferramentas).reasoning(RACIOCINIO).toolChoice(ToolChoiceOptions.AUTO).parallelToolCalls(false)
                .build();
        var geracao = ResponseCreateParams.builder().model(nome).instructions(instrucoes).input(pedido)
                .tools(ferramentas).reasoning(RACIOCINIO).toolChoice(ToolChoiceOptions.AUTO).parallelToolCalls(false)
                .maxOutputTokens(JornadaSimulacao.MAX_TOKENS).store(false)
                .serviceTier(ResponseCreateParams.ServiceTier.DEFAULT)
                .promptCacheOptions(ResponseCreateParams.PromptCacheOptions.builder()
                        .ttl(ResponseCreateParams.PromptCacheOptions.Ttl._30M).build()).build();
        var entradaGeracao = new HashMap<>(geracao._body()._allProperties());
        entradaGeracao.keySet().removeAll(OPCOES_DE_GERACAO);
        if (!contagem._body()._allProperties().equals(entradaGeracao)) {
            throw new IllegalStateException("Divergência entre a contagem e a geração OpenAI.");
        }

        try {
            orcamento.iniciarContagem(pedido);
        } catch (IllegalStateException falha) {
            metricas.bloqueio("contagem");
            throw falha;
        }
        try {
            var responses = cliente.responses();
            var opcoesContagem = opcoesRequisicao(restante);
            long tokens = metricas.medir("openai", "contagem",
                    () -> responses.inputTokens().count(contagem, opcoesContagem).inputTokens());
            try {
                orcamento.reservarGeracao(tokens);
            } catch (IllegalStateException falha) {
                metricas.bloqueio("geracao");
                throw falha;
            }
            var opcoesGeracao = opcoesRequisicao(restante);
            var proposta = metricas.medir("openai", "geracao", () -> {
                Response resposta;
                ResponseUsage uso;
                try {
                    resposta = responses.create(geracao, opcoesGeracao);
                    uso = resposta.usage().orElseThrow(() -> new RespostaInvalida("Uso OpenAI ausente."));
                    try {
                        orcamento.conferir(uso, tokens);
                    } catch (IllegalStateException falha) {
                        throw new RespostaInvalida(falha);
                    }
                    var campos = resposta._allProperties();
                    if (!JsonValue.from(nome).equals(campos.get("model"))
                            || !JsonValue.from("default").equals(campos.get("service_tier"))) {
                        throw new RespostaInvalida("Resposta OpenAI divergente do perfil de custo.");
                    }
                } catch (RuntimeException falha) {
                    metricas.uso("openai", null, null);
                    throw falha;
                }
                metricas.uso("openai", uso.inputTokens(), uso.outputTokens());
                return converter(resposta, uso, nomes);
            });
            orcamento.concluir();
            return proposta;
        } catch (RuntimeException falha) {
            orcamento.encerrar();
            throw falha;
        }
    }

    private static void verificarEnvelope(JsonNode json, boolean contagem) {
        if (contagem) {
            if (!"response.input_tokens".equals(json.path("object").asString())
                    || !inteiro(json.path("input_tokens"))) {
                throw new RespostaInvalida("Contagem de tokens OpenAI inconclusiva.");
            }
            return;
        }
        var uso = json.path("usage");
        if (!"response".equals(json.path("object").asString()) || !inteiro(uso.path("input_tokens"))
                || !inteiro(uso.path("output_tokens")) || !inteiro(uso.path("total_tokens"))) {
            throw new RespostaInvalida("Envelope ou uso OpenAI inválido.");
        }
    }

    private static boolean inteiro(JsonNode campo) {
        return campo.isIntegralNumber() && campo.canConvertToInt();
    }

    private static FunctionTool ferramenta(ToolDefinition definicao) {
        var schema = JSON.readValue(definicao.inputSchema(), new TypeReference<Map<String, Object>>() { });
        var parametros = FunctionTool.Parameters.builder();
        schema.forEach((campo, valor) -> parametros.putAdditionalProperty(campo, JsonValue.from(valor)));
        return FunctionTool.builder().name(definicao.name()).description(definicao.description())
                .parameters(parametros.build()).strict(false).build();
    }

    private static RequestOptions opcoesRequisicao(LongSupplier prazo) {
        long nanos = prazo.getAsLong();
        if (nanos <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Prazo da interpretação OpenAI esgotado.");
        }
        return RequestOptions.builder().timeout(Duration.ofNanos(nanos)).build();
    }

    private static ChatResponse converter(Response resposta, ResponseUsage uso, List<String> ferramentas) {
        if (!ResponseStatus.COMPLETED.equals(resposta.status().orElse(null))
                || resposta.incompleteDetails().isPresent() || resposta.error().isPresent()) {
            throw new RespostaInvalida("Resposta OpenAI incompleta ou divergente do perfil.");
        }
        var itens = resposta.output();
        var propostas = itens.stream().filter(ResponseOutputItem::isFunctionCall)
                .map(ResponseOutputItem::asFunctionCall).toList();
        if (propostas.size() > 1 || itens.stream().anyMatch(item -> !item.isFunctionCall() && !item.isReasoning()
                && (!item.isMessage() || !propostas.isEmpty()))) {
            throw new RespostaInvalida("Resposta OpenAI com itens incompatíveis com a proposta.");
        }
        var metadados = ChatResponseMetadata.builder()
                .usage(new DefaultUsage((int) uso.inputTokens(), (int) uso.outputTokens(), (int) uso.totalTokens())).build();
        if (propostas.isEmpty()) {
            return new ChatResponse(List.of(), metadados);
        }
        var proposta = propostas.getFirst();
        if (!ferramentas.contains(proposta.name()) || proposta.callId().isBlank() || proposta.arguments().isBlank()
                || proposta.status().filter(status -> !ResponseFunctionToolCall.Status.COMPLETED.equals(status)).isPresent()) {
            throw new RespostaInvalida("Proposta OpenAI inválida ou incompleta.");
        }
        var chamada = new AssistantMessage.ToolCall(proposta.callId(), "function", proposta.name(), proposta.arguments());
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(chamada)).build())), metadados);
    }

    private static RequestBody corpoSemReenvio(RequestBody corpo) {
        return new RequestBody() {
            @Override
            public MediaType contentType() {
                return corpo.contentType();
            }

            @Override
            public long contentLength() throws IOException {
                return corpo.contentLength();
            }

            @Override
            public boolean isOneShot() {
                // O OkHttp pode reenviar um corpo repetível após 503 com Retry-After: 0.
                return true;
            }

            @Override
            public void writeTo(BufferedSink destino) throws IOException {
                corpo.writeTo(destino);
            }
        };
    }
}
