package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfiguracaoInterfaceIntencoesTests {
    @ParameterizedTest
    @CsvSource({
            "server.address, 0.0.0.0",
            "server.ssl.enabled, false",
            "server.forward-headers-strategy, framework",
            "spring.security.filter.dispatcher-types, ERROR"
    })
    void recusaAtivacaoSemHttpsLocalDireto(String chave, String valor) {
        var ambiente = new MockEnvironment().withProperty("server.address", "127.0.0.1")
                .withProperty("server.ssl.enabled", "true");
        ambiente.setProperty(chave, valor);
        assertThatThrownBy(() -> new SegurancaIntencoes(ambiente))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exige HTTPS em 127.0.0.1");
    }
}
