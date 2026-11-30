package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConjuntoNominalValidadoTests {
    private static final EscopoConcentracao ESCOPO = new EscopoConcentracao(
            new UUID(0, 1), "universo-ficticio", Instant.parse("2030-01-11T02:59:59Z"));
    private static final String SACADOR = "11222333000181";
    private static final String SACADO = "12ABC34501DE35";
    private static final UUID ID_DUPLICATA = new UUID(0, 2);

    @ParameterizedTest
    @ValueSource(strings = { "100.00", "101.00" })
    void rejeitaIdRepetidoComDadosIguaisOuDiferentes(String valorRepetido) {
        var primeira = duplicata("100.00");
        var repetida = duplicata(valorRepetido);

        assertThatThrownBy(() -> new ConjuntoNominalValidado(ESCOPO, List.of(primeira, repetida)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Identificador de duplicata repetido no conjunto");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "-0.01", "-100.00" })
    void rejeitaValorNominalNaoPositivo(String valor) {
        assertThatThrownBy(() -> duplicata(valor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Valor nominal deve ser positivo");
    }

    @ParameterizedTest
    @ValueSource(strings = { "0.001", "1.005", "100.0010" })
    void rejeitaFracaoDeCentavoSemArredondar(String valor) {
        assertThatThrownBy(() -> duplicata(valor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Valor nominal deve ser representável em centavos")
                .hasCauseInstanceOf(ArithmeticException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "1", "1.0", "1.000", "1E+0" })
    void normalizaValorNominalExatoParaDuasCasas(String valor) {
        assertThat(duplicata(valor).valorNominal()).isEqualTo(new BigDecimal("1.00"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "12ABC345", "12abc34501de35", "12.ABC.345/01DE-35", "12ABC34501DEAA" })
    void rejeitaCnpjForaDoFormatoCanonico(String cnpj) {
        assertThatThrownBy(() -> new DuplicataNominal(ID_DUPLICATA, SACADOR, cnpj, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("CNPJ do sacado deve estar no formato completo e canônico")
                .hasNoCause();
        assertThatThrownBy(() -> new DuplicataNominal(ID_DUPLICATA, cnpj, SACADO, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("CNPJ do sacador deve estar no formato completo e canônico");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void exigeIdentificadorDoUniverso(String identificadorUniverso) {
        assertThatThrownBy(() -> new EscopoConcentracao(ESCOPO.idConjunto(), identificadorUniverso, ESCOPO.referenciaEm()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Identificador do universo obrigatório");
    }

    @Test
    void rejeitaEscopoOuItensAusentes() {
        assertThatThrownBy(() -> new ConjuntoNominalValidado(null, List.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConjuntoNominalValidado(ESCOPO, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConjuntoNominalValidado(ESCOPO, Arrays.asList(duplicata("1.00"), null)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void preservaCopiaImutavelDasDuplicatasRecebidas() {
        var duplicata = duplicata("1.00");
        var entrada = new ArrayList<>(List.of(duplicata));
        var conjunto = new ConjuntoNominalValidado(ESCOPO, entrada);

        entrada.clear();

        assertThat(conjunto.duplicatas()).containsExactly(duplicata);
        assertThatThrownBy(() -> conjunto.duplicatas().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    private static DuplicataNominal duplicata(String valor) {
        return new DuplicataNominal(ID_DUPLICATA, SACADOR, SACADO, new BigDecimal(valor));
    }
}
