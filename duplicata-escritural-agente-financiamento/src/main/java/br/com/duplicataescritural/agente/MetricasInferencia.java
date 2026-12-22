package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.ai.chat.model.ChatResponse;
import tools.jackson.core.JacksonException;

final class MetricasInferencia {
    static final String DIRETORIO = "IA_METRICAS_DIRETORIO";
    static final MetricasInferencia DESATIVADAS = new MetricasInferencia(null);
    private final PrometheusMeterRegistry registro;
    private boolean invalido;
    private int emCurso;

    MetricasInferencia(PrometheusMeterRegistry registro) {
        this.registro = registro;
    }

    static MetricasInferencia iniciar(Supplier<String> configuracao) {
        try {
            var diretorio = configuracao.get();
            return diretorio == null || diretorio.isBlank() || emCi()
                    ? DESATIVADAS : iniciar(diretorio, Runtime.getRuntime()::addShutdownHook);
        } catch (RuntimeException | LinkageError falha) {
            return DESATIVADAS;
        }
    }

    static MetricasInferencia iniciar(String diretorio, Consumer<Thread> instalarHook) {
        try {
            var destino = Path.of(diretorio);
            var metricas = new MetricasInferencia(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT));
            instalarHook.accept(new Thread(() -> {
                try {
                    metricas.exportar(destino, Instant.now());
                } catch (IOException | RuntimeException | LinkageError falha) {
                    System.err.println("Snapshot de inferência do agente indisponível.");
                }
            }, "snapshot-inferencia-agente"));
            return metricas;
        } catch (RuntimeException | LinkageError falha) {
            return DESATIVADAS;
        }
    }

    static boolean emCi() {
        return "true".equalsIgnoreCase(System.getenv("CI"))
                || "true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"));
    }

    void exportar(Path diretorio, Instant instante) throws IOException {
        var aberto = capturar();
        if (aberto == null) {
            return;
        }
        var destino = Files.createTempDirectory(diretorio, "agente-");
        var pendente = destino.resolve("snapshot.tmp");
        var instanteUnix = BigDecimal.valueOf(instante.toEpochMilli(), 3).toPlainString();
        var snapshot = aberto.lines().map(linha -> linha.startsWith("#") || linha.isBlank()
                ? linha : linha + " " + instanteUnix).collect(Collectors.joining("\n", "", "\n"));
        Files.writeString(pendente, snapshot);
        Files.move(pendente, destino.resolve("snapshot.openmetrics"), StandardCopyOption.ATOMIC_MOVE);
    }

    private synchronized String capturar() {
        return registro == null || invalido || emCurso != 0 || registro.getMeters().isEmpty()
                ? null : registro.scrape("application/openmetrics-text; version=1.0.0; charset=utf-8");
    }

    <T> T medir(String provedor, String operacao, Supplier<T> chamada) {
        if (registro == null) {
            return chamada.get();
        }
        long inicio = System.nanoTime();
        iniciarMedicao();
        Throwable erro = null;
        try {
            return chamada.get();
        } catch (RuntimeException | Error falha) {
            erro = falha;
            throw falha;
        } finally {
            var falha = erro;
            finalizarMedicao(() -> registro.timer("ia.inferencia", "provedor", provedor, "operacao", operacao,
                    "resultado", falha == null ? "sucesso" : resultado(falha))
                    .record(System.nanoTime() - inicio, TimeUnit.NANOSECONDS));
        }
    }

    void uso(String provedor, Number entrada, Number saida) {
        registrar(() -> registrarUso(provedor, entrada, saida));
    }

    void usoOllama(ChatResponse resposta) {
        registrar(() -> {
            var uso = resposta.getMetadata().getUsage();
            // O Spring AI atribui zero a campos ausentes e só informa finishReason quando ambos vieram.
            boolean reportado = uso != null && resposta.getResults().stream()
                    .anyMatch(geracao -> geracao.getMetadata().getFinishReason() != null
                            && !geracao.getMetadata().getFinishReason().isBlank());
            registrarUso("ollama", reportado ? uso.getPromptTokens() : null,
                    reportado ? uso.getCompletionTokens() : null);
        });
    }

    private void registrarUso(String provedor, Number entrada, Number saida) {
        if (entrada == null || saida == null || entrada.longValue() < 0 || saida.longValue() < 0) {
            registro.counter("ia.uso.indisponivel", "provedor", provedor, "operacao", "geracao").increment();
            return;
        }
        registro.counter("ia.tokens", "provedor", provedor, "operacao", "geracao", "direcao", "entrada")
                .increment(entrada.longValue());
        registro.counter("ia.tokens", "provedor", provedor, "operacao", "geracao", "direcao", "saida")
                .increment(saida.longValue());
        if ("openai".equals(provedor)) {
            registro.counter("ia.custo.estimado.dolares", "provedor", provedor)
                    .increment(OrcamentoOpenAi.custoNanodolares(entrada.longValue(), saida.longValue()) / 1_000_000_000.0);
        }
    }

    void bloqueio(String operacao) {
        registrar(() -> registro.counter("ia.orcamento.bloqueios", "provedor", "openai", "operacao", operacao)
                .increment());
    }

    private synchronized void iniciarMedicao() {
        emCurso++;
    }

    private synchronized void finalizarMedicao(Runnable medicao) {
        try {
            registrar(medicao);
        } finally {
            emCurso--;
        }
    }

    private synchronized void registrar(Runnable medicao) {
        if (registro == null || invalido) {
            return;
        }
        try {
            medicao.run();
        } catch (RuntimeException | LinkageError falha) {
            invalido = true;
        }
    }

    private static String resultado(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof HttpTimeoutException || causa instanceof SocketTimeoutException
                    || (causa instanceof InterruptedIOException && !Thread.currentThread().isInterrupted())) {
                return "timeout";
            }
            if (causa instanceof RespostaInvalida || causa instanceof JacksonException) {
                return "resposta_invalida";
            }
        }
        return "falha";
    }

    static final class RespostaInvalida extends IllegalStateException {
        RespostaInvalida(String mensagem) {
            super(mensagem);
        }

        RespostaInvalida(IllegalStateException causa) {
            super(causa.getMessage(), causa);
        }
    }
}
