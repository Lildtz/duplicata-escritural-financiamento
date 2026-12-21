package br.com.duplicataescritural.regulacao;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class OllamaLocal implements AutoCloseable {
    static final URI ENDERECO = URI.create("http://127.0.0.1:11434");
    static final JsonMapper JSON = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final int LIMITE_BYTES = 16 * 1024 * 1024;
    private final URI servidor;
    private final LongSupplier nanoTempo;
    private final long inicio;
    private final HttpClient cliente;

    OllamaLocal(URI servidor, LongSupplier nanoTempo, long inicio) {
        if (!"http".equals(servidor.getScheme()) || !"127.0.0.1".equals(servidor.getHost())
                || servidor.getRawUserInfo() != null) {
            throw new IllegalArgumentException("O Ollama deve estar no loopback.");
        }
        this.servidor = servidor;
        this.nanoTempo = nanoTempo;
        this.inicio = inicio;
        cliente = HttpClient.newBuilder().proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();
    }

    JsonNode chamar(String rota, byte[] corpo) throws IOException {
        var pedido = HttpRequest.newBuilder(servidor.resolve(rota)).timeout(Duration.ofNanos(restante()));
        if (corpo != null) {
            // Uma reconexão do cliente HTTP não pode reenviar o corpo de uma geração.
            var utilizado = new AtomicBoolean();
            var envio = HttpRequest.BodyPublishers.ofInputStream(
                    () -> utilizado.compareAndSet(false, true) ? new ByteArrayInputStream(corpo) : null);
            pedido.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.fromPublisher(envio, corpo.length));
        }
        var chamada = cliente.sendAsync(pedido.build(), info -> info.statusCode() == 200
                ? receberCorpoLimitado() : HttpResponse.BodySubscribers.replacing(new byte[0]));
        try {
            var resposta = chamada.get(restante(), TimeUnit.NANOSECONDS);
            if (resposta.statusCode() != 200) {
                throw new IOException("Falha HTTP na consulta ao Ollama local.");
            }
            JsonNode dados = JSON.readTree(resposta.body());
            verificarPrazo();
            return dados;
        } catch (TimeoutException falha) {
            throw new HttpTimeoutException("Prazo do Ollama esgotado.");
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new IOException("Consulta ao Ollama interrompida.", falha);
        } catch (ExecutionException falha) {
            throw new IOException("Falha na consulta ao Ollama local.", falha);
        } finally {
            if (!chamada.isDone()) {
                chamada.cancel(true);
            }
        }
    }

    void verificarPrazo() throws IOException {
        restante();
    }

    @Override
    public void close() {
        cliente.shutdownNow();
    }

    private long restante() throws HttpTimeoutException {
        long restante = TimeUnit.SECONDS.toNanos(30) - (nanoTempo.getAsLong() - inicio);
        if (restante <= 0) {
            throw new HttpTimeoutException("Prazo do Ollama esgotado.");
        }
        return restante;
    }

    private static HttpResponse.BodySubscriber<byte[]> receberCorpoLimitado() {
        var buffer = new ByteArrayOutputStream();
        var consumidor = HttpResponse.BodySubscribers.ofByteArrayConsumer(parte -> parte.ifPresent(bytes -> {
            if (bytes.length > LIMITE_BYTES - buffer.size()) {
                throw new UncheckedIOException(new IOException("Resposta do Ollama excede o limite."));
            }
            buffer.writeBytes(bytes);
        }));
        return HttpResponse.BodySubscribers.mapping(consumidor, ignorado -> buffer.toByteArray());
    }
}
