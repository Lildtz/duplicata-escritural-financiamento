package br.com.duplicataescritural.signataria;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PapelOperacionalTests {
    @Test
    void usaCombinadoApenasComoPadraoEAceitaOsTresValoresExplicitos() {
        var ambiente = new MockEnvironment();
        assertThat(PapelOperacional.ler(ambiente)).isEqualTo(PapelOperacional.COMBINADO);
        ambiente.setProperty(PapelOperacional.PROPRIEDADE, "api");
        assertThat(PapelOperacional.ler(ambiente)).isEqualTo(PapelOperacional.API);
        ambiente.setProperty(PapelOperacional.PROPRIEDADE, "worker");
        assertThat(PapelOperacional.ler(ambiente)).isEqualTo(PapelOperacional.WORKER);
        ambiente.setProperty(PapelOperacional.PROPRIEDADE, "combinado");
        assertThat(PapelOperacional.ler(ambiente)).isEqualTo(PapelOperacional.COMBINADO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "API", "worker ", "api,worker", "outro"})
    void rejeitaValorInvalido(String valor) {
        var ambiente = new MockEnvironment().withProperty(PapelOperacional.PROPRIEDADE, valor);
        assertThatIllegalArgumentException().isThrownBy(() -> PapelOperacional.ler(ambiente))
                .withMessageContaining(PapelOperacional.PROPRIEDADE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[0]", ".worker"})
    void rejeitaConfiguracaoNaoEscalar(String sufixo) {
        var ambiente = new MockEnvironment().withProperty(PapelOperacional.PROPRIEDADE + sufixo, "worker");
        assertThatIllegalArgumentException().isThrownBy(() -> PapelOperacional.ler(ambiente))
                .withMessageContaining("exige um valor escalar");
    }
}
