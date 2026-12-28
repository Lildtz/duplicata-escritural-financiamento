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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

public final class SessaoAgenteFixture {
    private SessaoAgenteFixture() { }

    public static ChatModel modeloOpenAiAutorizado() {
        var ambiente = new StandardEnvironment();
        ambiente.getPropertySources().addFirst(new MapPropertySource("perfil-ensaio", Map.of(
                "AGENTE_LLM_PROVEDOR", "openai", "AGENTE_LLM_OPENAI_MODELO", OrcamentoOpenAi.MODELO)));
        return AgenteFinanciamento.selecionarModelo(ambiente, () -> {
            throw new AssertionError("O ensaio exige OpenAI.");
        }, ConfiguracaoOpenAi::modelo);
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
        var metricas = MetricasInferencia.iniciar(destino.toString(), hook -> { });
        executar.accept(new JornadaSimulacao(modelo, System::nanoTime, metricas));
        metricas.exportar(destino, Instant.now());
    }

    public static ChatResponse proposta(String argumentos) {
        var chamada = new AssistantMessage.ToolCall("fixture", "function", "simular_desconto_duplicatas", argumentos);
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(chamada)).build())));
    }

    public record Saida(List<String> resultados, String mensagens) { }
}
