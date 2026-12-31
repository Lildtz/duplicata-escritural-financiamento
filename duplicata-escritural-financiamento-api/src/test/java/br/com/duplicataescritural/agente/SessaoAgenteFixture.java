package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.net.ssl.SSLContext;

import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import io.micrometer.core.instrument.Timer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.databind.json.JsonMapper;

public final class SessaoAgenteFixture {
    private static final SchemaRegistry VALIDADOR = SchemaRegistry.withDefaultDialect(Dialects.getDraft202012());
    private static final JsonMapper JSON = new JsonMapper();

    private SessaoAgenteFixture() { }

    public static ConfigurableApplicationContext iniciarWeb(Map<String, Object> propriedades, ChatModel modelo, SSLContext tls) {
        return AgenteWeb.aplicacao().initializers(ctx -> {
            ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("agente-web-fixture", propriedades));
            var aplicacao = (GenericApplicationContext) ctx;
            aplicacao.registerBean(AgenteWeb.Modelo.class,
                    () -> new AgenteWeb.Modelo(modelo, true, tls));
            aplicacao.registerBean("metricasFixtureWeb", MetricasInferencia.class,
                    () -> new MetricasInferencia(new PrometheusMeterRegistry(PrometheusConfig.DEFAULT)),
                    definicao -> definicao.setPrimary(true));
        }).run();
    }

    public static void exportarWeb(ConfigurableApplicationContext contexto, Path destino) throws IOException {
        contexto.getBean(MetricasInferencia.class).exportar(destino, Instant.now());
    }

    public static ChatModel modeloOpenAiAutorizado(int chamadas) {
        return modeloOpenAiAutorizado(MetricasInferencia.DESATIVADAS, new OrcamentoOpenAi(chamadas));
    }

    private static ChatModel modeloOpenAiAutorizado(MetricasInferencia metricas, OrcamentoOpenAi orcamento) {
        var ambiente = new StandardEnvironment();
        ambiente.getPropertySources().addFirst(new MapPropertySource("perfil-ensaio", Map.of(
                "AGENTE_LLM_PROVEDOR", "openai", "AGENTE_LLM_OPENAI_MODELO", orcamento.tarifa().modelo())));
        return AgenteFinanciamento.selecionarModelo(ambiente, () -> {
            throw new AssertionError("O ensaio exige OpenAI.");
        }, (nome, chave) -> ConfiguracaoOpenAi.modelo(nome, chave, metricas, orcamento));
    }

    public static long reservaOpenAi(int chamadas) {
        return OrcamentoOpenAi.Tarifa.LUNA.reservaMaxima(chamadas);
    }

    public static long reservaTerra(int chamadas) {
        return OrcamentoOpenAi.Tarifa.TERRA.reservaMaxima(chamadas);
    }

    public static String nomeModeloOpenAi(boolean terra) {
        return terra ? OrcamentoOpenAi.Tarifa.TERRA.modelo() : OrcamentoOpenAi.MODELO;
    }

    public static long tetoOpenAi() {
        return OrcamentoOpenAi.TETO_PADRAO_NANODOLARES;
    }

    public static List<RejeicaoPremissa> diagnosticarPremissas(ToolDefinition definicao, Map<String, Object> premissas) {
        var contrato = DecisaoAutomatica.schemaEntrada(definicao);
        var campos = (Map<?, ?>) contrato.get("properties");
        var argumentos = DecisaoAutomatica.argumentosMcp(premissas, contrato);
        return VALIDADOR.getSchema(JSON.valueToTree(contrato)).validate(JSON.valueToTree(argumentos)).stream()
                .map(erro -> {
                    var caminho = erro.getInstanceLocation();
                    var nome = caminho.getNameCount() == 0 ? erro.getProperty() : caminho.getName(0);
                    var campo = campos.containsKey(nome) ? nome : null;
                    var categoria = switch (erro.getKeyword()) {
                        case "required" -> "CAMPO_OBRIGATORIO";
                        case "additionalProperties" -> "CAMPO_EXTRA";
                        case "type" -> "TIPO";
                        case "pattern", "format" -> "FORMATO";
                        case "enum" -> "ENUMERACAO";
                        case "uniqueItems" -> "DUPLICIDADE";
                        case "minItems", "maxItems", "minimum", "maximum" -> "LIMITE";
                        default -> "ESQUEMA_MCP";
                    };
                    return new RejeicaoPremissa(campo, categoria);
                }).distinct().toList();
    }

    public record RejeicaoPremissa(String campo, String categoria) { }

    public static Saida executarAvulso(JornadaSimulacao jornada, String pedido, String ferramenta, URI recurso,
            String token, SSLContext tls, Predicate<String> confirmar, boolean resumo) {
        var resultados = new ByteArrayOutputStream();
        var mensagens = new ByteArrayOutputStream();
        try (var stdout = new PrintStream(resultados, false, StandardCharsets.UTF_8);
                var stderr = new PrintStream(mensagens, false, StandardCharsets.UTF_8)) {
            var turno = jornada.executarTurno(new JornadaSimulacao.Pedido(pedido, null), recurso, token, tls,
                    confirmar, ferramenta);
            AgenteFinanciamento.publicarResultado(turno, resumo, stdout, stderr);
        }
        return new Saida(resultados.toString(StandardCharsets.UTF_8).lines().toList(),
                mensagens.toString(StandardCharsets.UTF_8));
    }

    public static Saida executar(String pedidos, URI recurso, String token, SSLContext tls, ChatModel modelo,
            Consumer<String> aposResultado) {
        return executar(pedidos, recurso, token, tls, modelo, aposResultado, (turno, proposta) -> true);
    }

    public static Saida executar(String pedidos, URI recurso, String token, SSLContext tls, ChatModel modelo,
            Consumer<String> aposResultado, BiPredicate<Integer, String> antesDeConfirmar) {
        return executar(pedidos, recurso, token, tls, modelo, aposResultado, antesDeConfirmar, false);
    }

    public static Saida executar(String pedidos, URI recurso, String token, SSLContext tls, ChatModel modelo,
            Consumer<String> aposResultado, BiPredicate<Integer, String> antesDeConfirmar, boolean envioExterno) {
        var entrada = new BufferedInputStream(new ByteArrayInputStream(pedidos.getBytes(StandardCharsets.UTF_8)));
        var resultados = new ByteArrayOutputStream();
        var mensagens = new ByteArrayOutputStream();
        try (var stdout = new PrintStream(resultados, false, StandardCharsets.UTF_8) {
            @Override
            public void println(String resultado) {
                super.println(resultado);
                aposResultado.accept(resultado);
            }
        }; var stderr = new PrintStream(mensagens, false, StandardCharsets.UTF_8)) {
            var jornada = new JornadaSimulacao(modelo, System::nanoTime, MetricasInferencia.DESATIVADAS,
                    envioExterno ? pedido -> AgenteFinanciamento.confirmarEnvioOpenAi(entrada, stderr, pedido) : null);
            var turno = new AtomicInteger();
            AgenteFinanciamento.executarSessao(entrada, stdout, stderr, (pedido, confirmar) -> {
                int numero = turno.incrementAndGet();
                return jornada.executarTurno(pedido, recurso, token, tls,
                        proposta -> antesDeConfirmar.test(numero, proposta) && confirmar.test(proposta));
            });
        }
        return new Saida(resultados.toString(StandardCharsets.UTF_8).lines().toList(),
                mensagens.toString(StandardCharsets.UTF_8));
    }

    public static void comTelemetria(Path destino, ChatModel modelo, Consumer<JornadaSimulacao> executar)
            throws IOException {
        comTelemetria(destino, modelo, null, executar);
    }

    public static void comTelemetria(Path destino, ChatModel modelo, BufferedInputStream consentimentos,
            Consumer<JornadaSimulacao> executar) throws IOException {
        var metricas = MetricasInferencia.iniciar(destino.toString(), hook -> { });
        try (var mensagens = new PrintStream(new ByteArrayOutputStream(), false, StandardCharsets.UTF_8)) {
            executar.accept(new JornadaSimulacao(modelo, System::nanoTime, metricas,
                    consentimentos == null ? null
                            : pedido -> AgenteFinanciamento.confirmarEnvioOpenAi(consentimentos, mensagens, pedido)));
        }
        metricas.exportar(destino, Instant.now());
    }

    public static final class OpenAiMedido implements AutoCloseable {
        private final PrometheusMeterRegistry registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        private final OrcamentoOpenAi.Tarifa tarifa;
        private final ChatModel modelo;
        private volatile Long entradaExcedida;

        public OpenAiMedido(int chamadas) {
            this(new OrcamentoOpenAi(chamadas));
        }

        public static OpenAiMedido terra(int chamadas) {
            return new OpenAiMedido(new OrcamentoOpenAi(OrcamentoOpenAi.Tarifa.TERRA, chamadas));
        }

        public static OpenAiMedido complementoTerra(int chamadas) {
            return new OpenAiMedido(OrcamentoOpenAi.paraComplementoTerra(chamadas));
        }

        private OpenAiMedido(OrcamentoOpenAi orcamento) {
            this.tarifa = orcamento.tarifa();
            var adapter = modeloOpenAiAutorizado(new MetricasInferencia(registro), orcamento);
            modelo = prompt -> {
                try {
                    return adapter.call(prompt);
                } catch (OrcamentoOpenAi.EntradaExcedida falha) {
                    entradaExcedida = falha.tokens();
                    throw falha;
                }
            };
        }

        public ChatModel modelo() {
            return modelo;
        }

        public MedicaoOpenAi encerrarCaso() {
            var contagem = registro.find("ia.inferencia").tag("operacao", "contagem").timers();
            var geracao = registro.find("ia.inferencia").tag("operacao", "geracao").timers();
            var entrada = registro.find("ia.tokens").tag("direcao", "entrada").counter();
            var saida = registro.find("ia.tokens").tag("direcao", "saida").counter();
            var medida = new MedicaoOpenAi(contagem.stream().mapToLong(Timer::count).sum(),
                    geracao.stream().mapToLong(Timer::count).sum(),
                    Math.round(contagem.stream().mapToDouble(t -> t.totalTime(TimeUnit.MICROSECONDS)).sum()),
                    Math.round(geracao.stream().mapToDouble(t -> t.totalTime(TimeUnit.MICROSECONDS)).sum()),
                    entrada == null || saida == null ? null : tarifa.custoNanodolares(
                            (long) entrada.count(), (long) saida.count()),
                    entrada == null || saida == null ? null : tarifa.custoNanodolares(
                            (long) entrada.count(), JornadaSimulacao.MAX_TOKENS), entradaExcedida);
            registro.clear();
            entradaExcedida = null;
            return medida;
        }

        @Override
        public void close() {
            registro.close();
        }
    }

    public record MedicaoOpenAi(long contagens, long geracoes, long contagemMicros, long geracaoMicros,
                                Long custoEstimadoNanodolares, Long reservaValidadaNanodolares,
                                Long contagemExcedente) { }

    public static ChatResponse proposta(String argumentos) {
        var chamada = new AssistantMessage.ToolCall("fixture", "function", "simular_desconto_duplicatas", argumentos);
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(chamada)).build())));
    }

    public record Saida(List<String> resultados, String mensagens) { }
}
