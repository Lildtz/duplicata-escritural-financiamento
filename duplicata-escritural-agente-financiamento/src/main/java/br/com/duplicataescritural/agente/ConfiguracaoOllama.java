package br.com.duplicataescritural.agente;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class ConfiguracaoOllama {
    private ConfiguracaoOllama() { }

    public static ChatModel modeloLocal() {
        return modeloLocal(MetricasInferencia.DESATIVADAS);
    }

    static ChatModel modeloLocal(MetricasInferencia metricas) {
        var http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofSeconds(2)).build();
        var requisicoes = new JdkClientHttpRequestFactory(http);
        requisicoes.setReadTimeout(Duration.ofSeconds(30));
        return modeloLocal(RestClient.builder().requestFactory(requisicoes), metricas);
    }

    static ChatModel modeloLocal(RestClient.Builder cliente) {
        return modeloLocal(cliente, MetricasInferencia.DESATIVADAS);
    }

    static ChatModel modeloLocal(RestClient.Builder cliente, MetricasInferencia metricas) {
        var api = OllamaApi.builder().baseUrl("http://127.0.0.1:11434")
                .restClientBuilder(cliente).build();
        var modelo = OllamaChatModel.builder().ollamaApi(api)
                .retryTemplate(new RetryTemplate(RetryPolicy.builder().maxRetries(0).build()))
                .options(OllamaChatOptions.builder().model("qwen2.5:1.5b")
                        .temperature(0.0).numGPU(0).numCtx(JornadaSimulacao.JANELA_CONTEXTO)
                        .numPredict(JornadaSimulacao.MAX_TOKENS)
                        .truncate(false).keepAlive("0").build())
                .build();
        return prompt -> {
            var ferramentas = (ToolCallingChatOptions) prompt.getOptions();
            var opcoes = modelo.getOptions().mutate().toolCallbacks(ferramentas.getToolCallbacks()).build();
            var requisicao = prompt.mutate().chatOptions(opcoes).build();
            return metricas.medir("ollama", "geracao", () -> {
                ChatResponse resposta;
                try {
                    resposta = modelo.call(requisicao);
                } catch (RuntimeException falha) {
                    metricas.uso("ollama", null, null);
                    throw falha;
                }
                metricas.usoOllama(resposta);
                return resposta;
            });
        };
    }
}
