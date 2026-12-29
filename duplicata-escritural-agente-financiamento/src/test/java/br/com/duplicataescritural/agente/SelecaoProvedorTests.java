package br.com.duplicataescritural.agente;

import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SelecaoProvedorTests {
    private static final Supplier<ChatModel> OLLAMA_INESPERADO = () -> {
        throw new AssertionError("Não deve construir Ollama.");
    };
    private static final BiFunction<String, String, ChatModel> OPENAI_INESPERADA = (nome, chave) -> {
        throw new AssertionError("Não deve construir OpenAI.");
    };

    @Test
    void usaOllamaPorPadraoSemCredenciais() {
        var ambiente = new MockEnvironment();
        confirmarOllama(ambiente);
    }

    @Test
    void automaticoUsaOllamaPorPadraoERecusaOpenAiMesmoComAutorizacao() {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_OPENAI_AUTORIZADO", "1")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", OrcamentoOpenAi.MODELO)
                .withProperty("OPENAI_API_KEY", "chave-ficticia");
        ChatModel ollama = prompt -> null;
        assertThat(AgenteFinanciamento.selecionarModeloAutomatico(ambiente, () -> ollama)).isSameAs(ollama);

        ambiente.setProperty("AGENTE_LLM_PROVEDOR", "openai");
        assertThatThrownBy(() -> AgenteFinanciamento.selecionarModeloAutomatico(ambiente, OLLAMA_INESPERADO))
                .hasMessage("PROVEDOR_INDISPONIVEL_NO_AUTO");
    }

    @Test
    void chaveOpenAiSozinhaNaoAtivaOProvedor() {
        var ambiente = new MockEnvironment().withProperty("OPENAI_API_KEY", "chave-ficticia");
        confirmarOllama(ambiente);
        confirmarOllama(ambiente.withProperty("AGENTE_LLM_PROVEDOR", "ollama"));
    }

    @Test
    void exigeAutorizacaoExplicitaAntesDeConstruirOpenAi() {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", OrcamentoOpenAi.MODELO)
                .withProperty("OPENAI_API_KEY", "chave-ficticia");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AgenteFinanciamento.selecionarModelo(ambiente, OLLAMA_INESPERADO, OPENAI_INESPERADA))
                .withMessageContaining("AGENTE_LLM_OPENAI_AUTORIZADO=1");
    }

    @Test
    void recusaCredencialCompartilhadaAntesDeConstruirOpenAi() {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", OrcamentoOpenAi.MODELO)
                .withProperty("AGENTE_LLM_OPENAI_AUTORIZADO", "1")
                .withProperty("OPENAI_API_KEY", "credencial-ficticia")
                .withProperty("AGENTE_MCP_ACCESS_TOKEN", "credencial-ficticia");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AgenteFinanciamento.selecionarModelo(ambiente, OLLAMA_INESPERADO, OPENAI_INESPERADA))
                .withMessage("Configure credenciais distintas para OpenAI e MCP.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "provedor-desconhecido"})
    void recusaProvedorInvalidoAntesDeConstruirCliente(String provedor) {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", provedor);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AgenteFinanciamento.selecionarModelo(ambiente, OLLAMA_INESPERADO, OPENAI_INESPERADA))
                .withMessageContaining("AGENTE_LLM_PROVEDOR");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void exigeChaveEModeloAntesDeConstruirOpenAi(String valorInvalido) {
        var ambiente = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai");
        ambiente.setProperty("OPENAI_API_KEY", "chave-ficticia");
        if (valorInvalido != null) {
            ambiente.setProperty("AGENTE_LLM_OPENAI_MODELO", valorInvalido);
        }
        recusarConfiguracaoOpenAi(ambiente);

        var semChave = new MockEnvironment().withProperty("AGENTE_LLM_PROVEDOR", "openai")
                .withProperty("AGENTE_LLM_OPENAI_MODELO", "modelo-fixture");
        if (valorInvalido != null) {
            semChave.setProperty("OPENAI_API_KEY", valorInvalido);
        }
        recusarConfiguracaoOpenAi(semChave);
    }

    private static void confirmarOllama(MockEnvironment ambiente) {
        ChatModel ollama = prompt -> null;
        assertThat(AgenteFinanciamento.selecionarModelo(ambiente, () -> ollama, OPENAI_INESPERADA)).isSameAs(ollama);
    }

    private static void recusarConfiguracaoOpenAi(MockEnvironment ambiente) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AgenteFinanciamento.selecionarModelo(ambiente, OLLAMA_INESPERADO, OPENAI_INESPERADA))
                .withMessage("Configure AGENTE_LLM_OPENAI_MODELO e OPENAI_API_KEY.");
    }
}
