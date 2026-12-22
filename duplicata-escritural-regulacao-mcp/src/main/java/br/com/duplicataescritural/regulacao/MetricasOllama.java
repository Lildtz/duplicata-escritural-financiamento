package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import tools.jackson.databind.JsonNode;

final class MetricasOllama {
    static final MetricasOllama DESATIVADAS = new MetricasOllama(null);
    private final PrometheusMeterRegistry registro;
    private boolean invalido;
    private int emCurso;

    MetricasOllama(PrometheusMeterRegistry registro) {
        this.registro = registro;
    }

    static MetricasOllama iniciar() {
        try {
            var diretorio = System.getenv("IA_METRICAS_DIRETORIO");
            return diretorio == null || diretorio.isBlank() || "true".equalsIgnoreCase(System.getenv("CI"))
                    || "true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"))
                    ? DESATIVADAS : iniciar(diretorio, Runtime.getRuntime()::addShutdownHook);
        } catch (RuntimeException | LinkageError falha) {
            return DESATIVADAS;
        }
    }

    static MetricasOllama iniciar(String diretorio, Consumer<Thread> instalarHook) {
        try {
            var destino = Path.of(diretorio);
            var metricas = new MetricasOllama(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT));
            instalarHook.accept(new Thread(() -> {
                try {
                    metricas.exportar(destino, Instant.now());
                } catch (IOException | RuntimeException | LinkageError falha) {
                    System.err.println("Snapshot de inferência regulatória indisponível.");
                }
            }, "snapshot-inferencia-regulacao"));
            return metricas;
        } catch (RuntimeException | LinkageError falha) {
            return DESATIVADAS;
        }
    }

    void exportar(Path diretorio, Instant instante) throws IOException {
        var aberto = capturar();
        if (aberto == null) {
            return;
        }
        var destino = Files.createTempDirectory(diretorio, "regulacao-");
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

    synchronized void registrar(String operacao, String resultado, long nanos, JsonNode resposta) {
        try {
            if (registro != null && !invalido) {
                registrarUso(operacao, resultado, nanos, resposta);
            }
        } catch (RuntimeException | LinkageError falha) {
            invalido = true;
        } finally {
            emCurso--;
        }
    }

    private void registrarUso(String operacao, String resultado, long nanos, JsonNode resposta) {
        registro.timer("ia.inferencia", "provedor", "ollama", "operacao", operacao, "resultado", resultado)
                .record(nanos, TimeUnit.NANOSECONDS);
        var entrada = resposta == null ? null : resposta.path("prompt_eval_count");
        var saida = resposta == null ? null : resposta.path("eval_count");
        boolean geracao = "geracao".equals(operacao);
        if (!valido(entrada) || (geracao && !valido(saida))) {
            registro.counter("ia.uso.indisponivel", "provedor", "ollama", "operacao", operacao).increment();
            return;
        }
        registro.counter("ia.tokens", "provedor", "ollama", "operacao", operacao, "direcao", "entrada")
                .increment(entrada.longValue());
        if (geracao) {
            registro.counter("ia.tokens", "provedor", "ollama", "operacao", operacao, "direcao", "saida")
                    .increment(saida.longValue());
        }
    }

    synchronized void iniciarMedicao() {
        emCurso++;
    }

    private static boolean valido(JsonNode campo) {
        return campo != null && campo.isIntegralNumber() && campo.canConvertToInt() && campo.intValue() >= 0;
    }
}
