package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ConjuntoAlocacoesValidadoTests {
    private static final UUID ID_OPERACAO = new UUID(0, 1);
    private static final UUID ID_ALOCACAO = new UUID(0, 2);
    private static final String SACADO = "12ABC34501DE35";
    private static final String FILIAL_SACADO = "12ABC34502DE06";
    private static final ReferenciaDuplicata DUPLICATA =
            new ReferenciaDuplicata("ESCRITURADOR_FICTICIO", new UUID(0, 3), "11222333000181");
    private static final Escopo ESCOPO = new Escopo(new UUID(0, 4), "carteira-ficticia", Instant.EPOCH);
    private static final AlocacaoPrincipal ALOCACAO = alocacao(SACADO, "100", "40");

    @ParameterizedTest
    @CsvSource({
            "-0.01, 0, Principal contratado da alocação",
            "100, -0.01, Saldo de principal da alocação",
            "100, 100.01, superior ao principal contratado",
            "100.001, 40, Principal contratado da alocação deve ser representável em centavos",
            "100, 40.001, Saldo de principal da alocação deve ser representável em centavos"
    })
    void rejeitaValoresInvalidosNaAlocacao(String principal, String saldo, String mensagem) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> alocacao(SACADO, principal, saldo))
                .withMessageContaining(mensagem);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"12ABC345", "12. ABC.345/01DE-35", "12abc34501de35", "12ABC34501DE36", "00000000000000"})
    void exigeCnpjCompletoCanonicoComDigitosVerificadoresValidos(String cnpj) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> alocacao(cnpj, "100", "40"))
                .withMessageContaining("CNPJ do sacado");
    }

    @ParameterizedTest
    @CsvSource({
            "99.99, 40, Principal alocado diverge",
            "100.01, 40, Principal alocado diverge",
            "100, 39.99, Saldo de principal alocado diverge",
            "100, 40.01, Saldo de principal alocado diverge",
            "100.001, 40, Principal contratado da operação deve ser representável em centavos",
            "100, 40.001, Saldo de principal da operação deve ser representável em centavos"
    })
    void exigeQuePrincipalESaldoReconciliemComOsTotaisDeclarados(String principal, String saldo, String mensagem) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> operacao(principal, saldo, List.of(ALOCACAO)))
                .withMessageContaining(mensagem);
    }

    @Test
    void rejeitaRepetirOSaldoIntegralDaOperacaoEmAlocacoesDistintas() {
        var outraDuplicata = new ReferenciaDuplicata("OUTRO_ESCRITURADOR", DUPLICATA.idDuplicata(),
                DUPLICATA.cnpjSacador());
        var outraAlocacao = new AlocacaoPrincipal(new UUID(0, 5), outraDuplicata, "12ABC34502DE06",
                new BigDecimal("100"), new BigDecimal("40"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> operacao("200", "40", List.of(ALOCACAO, outraAlocacao)))
                .withMessageContaining("Saldo de principal alocado diverge");
    }

    @Test
    void rejeitaAlocacaoRepetidaMesmoQuandoOsTotaisReconciliam() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> operacao("200", "80", List.of(ALOCACAO, ALOCACAO)))
                .withMessageContaining("Identificador de alocação repetido");
    }

    @Test
    void rejeitaOperacaoRepetidaMesmoComAlocacoesDistintas() {
        var primeira = operacao("100", "40", List.of(ALOCACAO));
        var outraAlocacao = new AlocacaoPrincipal(new UUID(0, 5), DUPLICATA, SACADO,
                new BigDecimal("50"), new BigDecimal("20"));
        var segunda = operacao("50", "20", List.of(outraAlocacao));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ConjuntoAlocacoesValidado(ESCOPO, List.of(primeira, segunda)))
                .withMessageContaining("Identificador de operação repetido");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaSacadosDivergentesParaMesmaDuplicataNaOperacaoEmAmbasAsOrdens(boolean inverterAlocacoes) {
        var outraAlocacao = new AlocacaoPrincipal(new UUID(0, 5), DUPLICATA, FILIAL_SACADO,
                new BigDecimal("50"), new BigDecimal("20"));
        var alocacoes = List.of(ALOCACAO, outraAlocacao);
        var operacao = operacao("150", "60", inverterAlocacoes ? alocacoes.reversed() : alocacoes);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ConjuntoAlocacoesValidado(ESCOPO, List.of(operacao)))
                .withMessageContaining("CNPJ do sacado divergente para a mesma referência de duplicata");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaSacadosDivergentesParaMesmaDuplicataEntreOperacoesEmAmbasAsOrdens(boolean inverterOperacoes) {
        var mesmaReferencia = new ReferenciaDuplicata(DUPLICATA.origemEscrituracao(), DUPLICATA.idDuplicata(),
                DUPLICATA.cnpjSacador());
        var primeira = operacao("100", "40", List.of(ALOCACAO));
        var segunda = outraOperacao(mesmaReferencia, FILIAL_SACADO);
        var operacoes = List.of(primeira, segunda);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ConjuntoAlocacoesValidado(ESCOPO,
                        inverterOperacoes ? operacoes.reversed() : operacoes))
                .withMessageContaining("CNPJ do sacado divergente para a mesma referência de duplicata");
    }

    @Test
    void aceitaMesmaReferenciaComMesmoSacadoEntreOperacoes() {
        var primeira = operacao("100", "40", List.of(ALOCACAO));
        var segunda = outraOperacao(DUPLICATA, SACADO);

        var conjunto = new ConjuntoAlocacoesValidado(ESCOPO, List.of(primeira, segunda));

        assertThat(conjunto.operacoes()).containsExactly(primeira, segunda);
    }

    @ParameterizedTest
    @CsvSource({
            "OUTRO_ESCRITURADOR, 11222333000181",
            "ESCRITURADOR_FICTICIO, 11222333000262"
    })
    void distingueReferenciasComMesmoUuidEOrigemOuSacadorDistinto(String origem, String cnpjSacador) {
        var outraReferencia = new ReferenciaDuplicata(origem, DUPLICATA.idDuplicata(), cnpjSacador);
        var primeira = operacao("100", "40", List.of(ALOCACAO));
        var segunda = outraOperacao(outraReferencia, FILIAL_SACADO);

        var conjunto = new ConjuntoAlocacoesValidado(ESCOPO, List.of(primeira, segunda));

        assertThat(conjunto.operacoes()).containsExactly(primeira, segunda);
    }

    @Test
    void exigeAlocacaoParaCadaOperacaoInformada() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> operacao("0", "0", List.of()))
                .withMessageContaining("ao menos uma alocação");
    }

    @Test
    void preservaListasValidadasMesmoQuandoAsListasRecebidasMudam() {
        var alocacoes = new ArrayList<>(List.of(ALOCACAO));
        var operacao = operacao("100", "40", alocacoes);
        var operacoes = new ArrayList<>(List.of(operacao));
        var conjunto = new ConjuntoAlocacoesValidado(ESCOPO, operacoes);

        alocacoes.clear();
        operacoes.clear();

        assertThat(conjunto.operacoes()).containsExactly(operacao);
        assertThat(conjunto.operacoes().getFirst().alocacoes()).containsExactly(ALOCACAO);
    }

    private static OperacaoCreditoNaPosicao operacao(String principal, String saldo, List<AlocacaoPrincipal> alocacoes) {
        return new OperacaoCreditoNaPosicao(ID_OPERACAO, new BigDecimal(principal), new BigDecimal(saldo), alocacoes);
    }

    private static OperacaoCreditoNaPosicao outraOperacao(ReferenciaDuplicata referencia, String sacado) {
        var principal = new BigDecimal("50");
        var saldo = new BigDecimal("20");
        var alocacao = new AlocacaoPrincipal(ID_ALOCACAO, referencia, sacado, principal, saldo);
        return new OperacaoCreditoNaPosicao(new UUID(0, 6), principal, saldo, List.of(alocacao));
    }

    private static AlocacaoPrincipal alocacao(String sacado, String principal, String saldo) {
        return new AlocacaoPrincipal(ID_ALOCACAO, DUPLICATA, sacado, new BigDecimal(principal), new BigDecimal(saldo));
    }
}
