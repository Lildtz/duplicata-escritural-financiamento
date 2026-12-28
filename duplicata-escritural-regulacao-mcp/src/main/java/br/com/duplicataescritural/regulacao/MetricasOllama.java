package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import tools.jackson.databind.JsonNode;

final class MetricasOllama {
    static final MetricasOllama DESATIVADAS = new MetricasOllama(null);
    private final PrometheusMeterRegistry registro;
    private final Tracer tracer;
    private final List<String> spans = new ArrayList<>();
    private boolean spansIncompletos;
    private boolean invalido;
    private int emCurso;

    MetricasOllama(PrometheusMeterRegistry registro) {
        this(registro, false);
    }

    MetricasOllama(PrometheusMeterRegistry registro, boolean tracing) {
        this.registro = registro;
        this.tracer = tracing ? SdkTracerProvider.builder().build().get("ia.regulacao") : null;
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
            var metricas = new MetricasOllama(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT), true);
            instalarHook.accept(new Thread(() -> {
                try {
                    metricas.exportar(destino, Instant.now());
                } catch (IOException | RuntimeException | LinkageError falha) {
                    System.err.println("Snapshot de inferência regulatória indisponível.");
                }
            }, "snapshot-ia-regulacao"));
            return metricas;
        } catch (RuntimeException | LinkageError falha) {
            return DESATIVADAS;
        }
    }

    void exportar(Path diretorio, Instant instante) throws IOException {
        var captura = capturar();
        if (captura == null) {
            return;
        }
        var destino = Files.createTempDirectory(diretorio, "regulacao-");
        var pendente = destino.resolve("snapshot.tmp");
        var instanteUnix = BigDecimal.valueOf(instante.toEpochMilli(), 3).toPlainString();
        var snapshot = captura.metricas().lines().map(linha -> linha.startsWith("#") || linha.isBlank()
                ? linha : linha + " " + instanteUnix).collect(Collectors.joining("\n", "", "\n"));
        Files.writeString(pendente, snapshot);
        Files.move(pendente, destino.resolve("snapshot.openmetrics"), StandardCopyOption.ATOMIC_MOVE);
        if (!captura.spans().isEmpty()) {
            Files.write(destino.resolve("spans.tmp"), captura.spans());
            Files.move(destino.resolve("spans.tmp"), destino.resolve("spans.jsonl"), StandardCopyOption.ATOMIC_MOVE);
        }
    }

    private synchronized Captura capturar() {
        return registro == null || invalido || emCurso != 0 || registro.getMeters().isEmpty()
                ? null : new Captura(registro.scrape("application/openmetrics-text; version=1.0.0; charset=utf-8"),
                        spansIncompletos ? List.of() : List.copyOf(spans));
    }

    private record Captura(String metricas, List<String> spans) { }

    Etapa etapa(String jornada, String nome) {
        return new Etapa(jornada, nome, Context.current());
    }

    Etapa chamadaMcp(Map<String, Object> meta) {
        var pai = Context.root();
        if (tracer != null && meta != null && meta.get("traceparent") instanceof String valor && valor.length() == 55) {
            try {
                pai = W3CTraceContextPropagator.getInstance().extract(pai, valor, new TextMapGetter<String>() {
                    @Override
                    public Iterable<String> keys(String contexto) {
                        return List.of("traceparent");
                    }

                    @Override
                    public String get(String contexto, String chave) {
                        return "traceparent".equals(chave) ? contexto : null;
                    }
                });
            } catch (RuntimeException | LinkageError falha) {
                invalidarSpans();
            }
        }
        return new Etapa("regulatoria", "mcp_servidor", pai);
    }

    final class Etapa implements AutoCloseable {
        private final String jornada;
        private final String nome;
        private final long inicio = System.nanoTime();
        private Instant inicioUtc;
        private Span span;
        private Scope escopo;
        private String pai;
        private String resultado = "falha";

        private Etapa(String jornada, String nome, Context contexto) {
            this.jornada = jornada;
            this.nome = nome;
            if (registro != null) {
                iniciarMedicao();
            }
            if (tracer != null) {
                try {
                    var contextoPai = Span.fromContext(contexto).getSpanContext();
                    pai = contextoPai.isValid() ? contextoPai.getSpanId() : "";
                    inicioUtc = Instant.now();
                    span = tracer.spanBuilder("ia." + jornada + "." + nome).setParent(contexto).startSpan();
                    escopo = span.makeCurrent();
                } catch (RuntimeException | LinkageError falha) {
                    invalidarSpans();
                }
            }
        }

        void resultado(String resultado) {
            this.resultado = resultado;
        }

        @Override
        public void close() {
            long nanos = System.nanoTime() - inicio;
            if (registro != null) {
                try {
                    if (escopo != null) {
                        escopo.close();
                    }
                    if (span != null) {
                        span.setAttribute("resultado", resultado);
                        span.end();
                        registrarSpan(this, nanos);
                    }
                } catch (RuntimeException | LinkageError falha) {
                    invalidarSpans();
                } finally {
                    registrarEtapa(this, nanos);
                }
            }
        }
    }

    private synchronized void invalidarSpans() {
        spansIncompletos = true;
        spans.clear();
    }

    private synchronized void registrarSpan(Etapa etapa, long nanos) {
        if (spansIncompletos || spans.size() == 4096) {
            invalidarSpans();
            return;
        }
        var contexto = etapa.span.getSpanContext();
        spans.add(String.format(Locale.ROOT, """
                {"jornada":"%s","etapa":"%s","resultado":"%s","traceId":"%s","spanId":"%s","parentSpanId":"%s","inicioUtc":"%s","duracaoNs":%d}""",
                etapa.jornada, etapa.nome, etapa.resultado, contexto.getTraceId(), contexto.getSpanId(),
                etapa.pai, etapa.inicioUtc, nanos));
    }

    private void registrarEtapa(Etapa etapa, long nanos) {
        finalizarMedicao(() -> registro.timer("ia.jornada", "jornada", etapa.jornada, "etapa", etapa.nome,
                "resultado", etapa.resultado).record(nanos, TimeUnit.NANOSECONDS));
    }

    void fichasRecuperadas(int quantidade) {
        registrar(() -> registro.summary("ia.recuperacao.fichas").record(quantidade));
    }

    enum MotivoBloqueio { CATALOGO_RECUSADO, SEM_COBERTURA_TEMPORAL, SINTESE_INVALIDA, REFERENCIA_INVALIDA }

    void bloqueio(MotivoBloqueio motivo) {
        registrar(() -> registro.counter("ia.guardrails.bloqueios", "jornada", "regulatoria",
                "motivo", motivo.name().toLowerCase(Locale.ROOT)).increment());
    }

    void registrar(String operacao, String resultado, long nanos, JsonNode resposta) {
        finalizarMedicao(() -> registrarUso(operacao, resultado, nanos, resposta));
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

    private synchronized void finalizarMedicao(Runnable medicao) {
        try {
            registrar(medicao);
        } finally {
            emCurso--;
        }
    }

    private synchronized void registrar(Runnable medicao) {
        try {
            if (registro != null && !invalido) {
                medicao.run();
            }
        } catch (RuntimeException | LinkageError falha) {
            invalido = true;
        }
    }

    private static boolean valido(JsonNode campo) {
        return campo != null && campo.isIntegralNumber() && campo.canConvertToInt() && campo.intValue() >= 0;
    }
}
