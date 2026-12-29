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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import org.springframework.ai.chat.model.ChatResponse;
import tools.jackson.core.JacksonException;

final class MetricasInferencia {
    private static final ContextKey<Boolean> TRACING_LOCAL = ContextKey.named("ia-tracing-local");
    static final String DIRETORIO = "IA_METRICAS_DIRETORIO";
    static final MetricasInferencia DESATIVADAS = new MetricasInferencia(null);
    private final PrometheusMeterRegistry registro;
    private final Tracer tracer;
    private final List<String> spans = new ArrayList<>();
    private boolean spansIncompletos;
    private boolean invalido;
    private int emCurso;

    MetricasInferencia(PrometheusMeterRegistry registro) {
        this(registro, false);
    }

    MetricasInferencia(PrometheusMeterRegistry registro, boolean tracing) {
        this.registro = registro;
        this.tracer = tracing ? SdkTracerProvider.builder().build().get("ia.agente") : null;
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
            var metricas = new MetricasInferencia(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT), true);
            instalarHook.accept(new Thread(() -> {
                try {
                    metricas.exportar(destino, Instant.now());
                } catch (IOException | RuntimeException | LinkageError falha) {
                    System.err.println("Snapshot de inferência do agente indisponível.");
                }
            }, "snapshot-ia-agente"));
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
        var captura = capturar();
        if (captura == null) {
            return;
        }
        var destino = Files.createTempDirectory(diretorio, "agente-");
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

    static String traceparent() {
        try {
            var contexto = Context.current();
            if (!Boolean.TRUE.equals(contexto.get(TRACING_LOCAL))) {
                return null;
            }
            var cabecalho = new HashMap<String, String>();
            W3CTraceContextPropagator.getInstance().inject(contexto, cabecalho, (destino, chave, valor) -> {
                if ("traceparent".equals(chave)) {
                    destino.put(chave, valor);
                }
            });
            return cabecalho.get("traceparent");
        } catch (RuntimeException | LinkageError falha) {
            return null;
        }
    }

    Etapa etapa(String jornada, String nome) {
        return new Etapa(jornada, nome);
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

        private Etapa(String jornada, String nome) {
            this.jornada = jornada;
            this.nome = nome;
            if (registro != null) {
                iniciarMedicao();
            }
            if (tracer != null) {
                try {
                    var contexto = Context.current();
                    if (!Boolean.TRUE.equals(contexto.get(TRACING_LOCAL))) {
                        contexto = Context.root();
                    }
                    var contextoPai = Span.fromContext(contexto).getSpanContext();
                    pai = contextoPai.isValid() ? contextoPai.getSpanId() : "";
                    inicioUtc = Instant.now();
                    span = tracer.spanBuilder("ia." + jornada + "." + nome).setParent(contexto).startSpan();
                    escopo = span.storeInContext(contexto).with(TRACING_LOCAL, true).makeCurrent();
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

    void usoOpenAi(long entrada, long saida, OrcamentoOpenAi.Tarifa tarifa) {
        registrar(() -> {
            registrarUso("openai", entrada, saida);
            registro.counter("ia.custo.estimado.dolares", "provedor", "openai")
                    .increment(tarifa.custoNanodolares(entrada, saida) / 1_000_000_000.0);
        });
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
    }

    void bloqueio(String operacao) {
        registrar(() -> registro.counter("ia.orcamento.bloqueios", "provedor", "openai", "operacao", operacao)
                .increment());
    }

    enum MotivoBloqueio {
        ABSTENCAO, PROPOSTA_INVALIDA, ARGUMENTOS_INVALIDOS, RECORTE_ALTERADO, CONTRATO_MCP_INCOMPATIVEL,
        RESPOSTA_MCP_INVALIDA, CONFIRMACAO_CANCELADA, ENVIO_EXTERNO_RECUSADO, CREDENCIAL_NO_PEDIDO,
        ENVIO_EXTERNO_SEM_CONFIRMACAO
    }

    void bloqueio(MotivoBloqueio motivo) {
        registrar(() -> registro.counter("ia.guardrails.bloqueios", "jornada", "financeira",
                "motivo", motivo.name().toLowerCase(Locale.ROOT)).increment());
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
