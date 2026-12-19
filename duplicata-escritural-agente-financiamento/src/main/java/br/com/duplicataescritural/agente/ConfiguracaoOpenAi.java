package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.time.Duration;

import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.LogLevel;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okio.BufferedSink;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

final class ConfiguracaoOpenAi {
    private ConfiguracaoOpenAi() { }

    static ChatModel modelo(String nome, String chave) {
        return modelo(nome, chave, "https://api.openai.com/v1", Duration.ofSeconds(30));
    }

    static ChatModel modelo(String nome, String chave, String baseUrl, Duration timeout) {
        var cliente = OpenAIOkHttpClient.builder().apiKey(chave).baseUrl(baseUrl).timeout(timeout)
                .maxRetries(0).followRedirects(false).logLevel(LogLevel.OFF)
                .addInterceptor(cadeia -> {
                    var pedido = cadeia.request();
                    return cadeia.proceed(pedido.newBuilder().method(pedido.method(), corpoSemReenvio(pedido.body())).build());
                })
                .build();
        var opcoes = OpenAiChatOptions.builder().model(nome).maxCompletionTokens(JornadaSimulacao.MAX_TOKENS)
                .parallelToolCalls(false).store(false).build();
        var modelo = OpenAiChatModel.builder().options(opcoes).openAiClient(cliente)
                .openAiClientAsync(cliente.async()).build();
        return prompt -> {
            var ferramentas = (ToolCallingChatOptions) prompt.getOptions();
            var opcoesDaChamada = opcoes.mutate().toolCallbacks(ferramentas.getToolCallbacks()).build();
            return modelo.call(prompt.mutate().chatOptions(opcoesDaChamada).build());
        };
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
