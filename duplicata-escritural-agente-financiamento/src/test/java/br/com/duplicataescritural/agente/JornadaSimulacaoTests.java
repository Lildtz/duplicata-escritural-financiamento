package br.com.duplicataescritural.agente;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class JornadaSimulacaoTests {
    private static final String FERRAMENTA = "simular_desconto_duplicatas";
    private static final String PEDIDO = "Simule o desconto com tarifa desconhecida.";
    private static final Map<String, Object> ARGUMENTOS = Collections.singletonMap("tarifa", null);
    private static final Predicate<String> CONFIRMACAO_INESPERADA = premissas -> {
        throw new AssertionError("A jornada não deveria pedir confirmação.");
    };

    private final AtomicLong nanoTempo = new AtomicLong();
    private final ClienteMcpFinanciamento.Sessao sessao = mock(ClienteMcpFinanciamento.Sessao.class);
    private final ChatModel modelo = mock(ChatModel.class);
    private final JornadaSimulacao jornada = new JornadaSimulacao(modelo, nanoTempo::get);

    @Test
    void encerraAntesDoModeloQuandoDescobertaEsgotaOrcamento() {
        descobertaEm(30);

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("TEMPO_MODELO_ESGOTADO");

        verifyNoInteractions(modelo);
        verificarSomenteDescoberta();
    }

    @Test
    void descontaTempoDaDescobertaECancelaModeloSemReenviar() throws Exception {
        descobertaEm(28);
        var interrompido = new CompletableFuture<Boolean>();
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            try {
                new CountDownLatch(1).await();
                throw new AssertionError();
            } catch (InterruptedException falha) {
                interrompido.complete(true);
                return null;
            }
        });

        assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
                assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                        .hasMessage("TEMPO_MODELO_ESGOTADO"));

        assertThat(interrompido.get(2, TimeUnit.SECONDS)).isTrue();
        verify(modelo).call(any(Prompt.class));
        verificarSomenteDescoberta();
    }

    @Test
    void descartaPropostaRecebidaNoLimiteCompartilhado() {
        descobertaEm(8);
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            avancar(22);
            return respostaComPropostas(1);
        });

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("TEMPO_MODELO_ESGOTADO");

        verificarSomenteDescoberta();
    }

    @Test
    void excluiEsperaPelaConfirmacaoDoPrazoAtivoEPreservaLimiteMcp() {
        descobertaEm(8);
        when(modelo.call(any(Prompt.class))).thenAnswer(chamada -> {
            avancar(21);
            return respostaComPropostas(1);
        });
        var resultado = Map.of("estado", "SEM_ITENS", "fotografia", Map.of(),
                "referenciaAgenda", "agenda-fixture", "exclusoes", List.of());
        var prazoFerramenta = Duration.ofSeconds(23);
        when(sessao.simular(ARGUMENTOS, prazoFerramenta))
                .thenReturn(CallToolResult.builder(List.of()).structuredContent(resultado).build());

        assertThat(jornada.executar(PEDIDO, sessao, premissas -> {
            assertThat(premissas).isEqualTo("{\"tarifa\":null}");
            avancar(80);
            return true;
        })).contains("\"estado\":\"SEM_ITENS\"");

        verify(sessao).simular(ARGUMENTOS, prazoFerramenta);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void recusaPropostaAusenteOuMultipla(int quantidade) {
        descobertaEm(0);
        when(modelo.call(any(Prompt.class))).thenReturn(respostaComPropostas(quantidade));

        assertThatThrownBy(() -> jornada.executar(PEDIDO, sessao, CONFIRMACAO_INESPERADA))
                .hasMessage("PROPOSTA_INVALIDA");

        verificarSomenteDescoberta();
    }

    private void descobertaEm(long segundos) {
        var definicao = ToolDefinition.builder().name(FERRAMENTA).description("Simulação fictícia.")
                .inputSchema("""
                        {"type":"object","required":["tarifa"],"properties":{"tarifa":{"type":["string","null"]}}}
                        """).build();
        when(sessao.descobrir()).thenAnswer(chamada -> {
            avancar(segundos);
            return new ClienteMcpFinanciamento.ContratoSimulacao(definicao, Map.of("type", "object"));
        });
    }

    private void avancar(long segundos) {
        nanoTempo.addAndGet(Duration.ofSeconds(segundos).toNanos());
    }

    private void verificarSomenteDescoberta() {
        verify(sessao).descobrir();
        verifyNoMoreInteractions(sessao);
    }

    private static ChatResponse respostaComPropostas(int quantidade) {
        var chamada = new AssistantMessage.ToolCall("fixture", "function", FERRAMENTA, "{\"tarifa\":null}");
        var mensagem = AssistantMessage.builder().toolCalls(Collections.nCopies(quantidade, chamada)).build();
        return new ChatResponse(List.of(new Generation(mensagem)));
    }
}
