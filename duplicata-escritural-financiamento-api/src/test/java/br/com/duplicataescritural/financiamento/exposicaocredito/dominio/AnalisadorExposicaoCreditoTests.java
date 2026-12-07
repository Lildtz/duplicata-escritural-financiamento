package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoSacado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnalisadorExposicaoCreditoTests {
    private static final Escopo ESCOPO = new Escopo(new UUID(0, 1), "carteira-ficticia",
            Instant.parse("2030-01-10T12:00:00Z"));
    private static final String SACADOR = "11222333000181";
    private static final String OUTRO_SACADOR = "11222333000262";
    private static final String SACADO = "12ABC34501DE35";
    private static final String FILIAL = "12ABC34502DE06";
    private static final String OUTRO_SACADO = "00990011000166";

    private final AnalisadorExposicaoCredito analisador = new AnalisadorExposicaoCredito();

    @Test
    void calculaExposicaoDeUmaAlocacaoAposAmortizacaoParcialDoPrincipal() {
        var alocacao = alocacao(1, SACADOR, SACADO, "100", "60.080");

        var resultado = analisar(operacao(1, "100.00", "60.08", alocacao));

        assertThat(resultado.escopo()).isEqualTo(ESCOPO);
        assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("60.08"));
        assertThat(resultado.grupos()).containsExactly(grupo(SACADO, "60.08", "100.00"));
    }

    @Test
    void somaSaldosDeOperacoesESacadoresDiferentesParaOMesmoSacado() {
        var resultado = analisar(
                operacao(1, "20", "0.10", alocacao(1, SACADOR, SACADO, "20", "0.10")),
                operacao(2, "50", "0.20", alocacao(1, OUTRO_SACADOR, SACADO, "50", "0.20")));

        assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("0.30"));
        assertThat(resultado.grupos()).containsExactly(grupo(SACADO, "0.30", "100.00"));
    }

    @Test
    void distribuiUmaOperacaoEntreFiliaisDoSacadoSemDuplicarSaldoEArredondaComHalfUp() {
        var resultado = analisar(operacao(1, "100", "32",
                alocacao(1, SACADOR, SACADO, "20", "1"),
                alocacao(2, SACADOR, FILIAL, "80", "31")));

        assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("32.00"));
        assertThat(resultado.grupos()).containsExactly(
                grupo(FILIAL, "31.00", "96.88"),
                grupo(SACADO, "1.00", "3.13"));
    }

    @Test
    void atribuiParticipacaoZeroAoSacadoIntegralmenteAmortizadoQuandoHaExposicaoNaBase() {
        var resultado = analisar(operacao(1, "10", "5",
                alocacao(1, SACADOR, SACADO, "5", "0"),
                alocacao(2, SACADOR, FILIAL, "5", "5")));

        assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("5.00"));
        assertThat(resultado.grupos()).containsExactly(
                grupo(FILIAL, "5.00", "100.00"),
                grupo(SACADO, "0.00", "0.00"));
    }

    @Test
    void retornaZeroSemGruposQuandoTodoPrincipalFoiAmortizadoOuABaseEstaVazia() {
        var amortizada = operacao(1, "100", "0", alocacao(1, SACADOR, SACADO, "100", "0.00"));

        var semExposicao = new ExposicaoCredito(ESCOPO, new BigDecimal("0.00"), List.of());
        assertThat(analisar(amortizada)).isEqualTo(semExposicao);
        assertThat(analisar()).isEqualTo(semExposicao);
    }

    @Test
    void desempataPorCnpjIndependentementeDaOrdemDasOperacoesEAlocacoes() {
        var matriz = alocacao(1, SACADOR, SACADO, "1", "1");
        var filial = alocacao(2, SACADOR, FILIAL, "1", "1");
        var outra = operacao(2, "1", "1", alocacao(3, OUTRO_SACADOR, OUTRO_SACADO, "1", "1"));

        var resultado = analisar(operacao(1, "2", "2", filial, matriz), outra);

        assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("3.00"));
        assertThat(resultado.grupos()).containsExactly(
                grupo(OUTRO_SACADO, "1.00", "33.33"),
                grupo(SACADO, "1.00", "33.33"),
                grupo(FILIAL, "1.00", "33.33"));
        assertThat(analisar(outra, operacao(1, "2", "2", matriz, filial))).isEqualTo(resultado);
    }

    private ExposicaoCredito analisar(OperacaoCreditoNaPosicao... operacoes) {
        return analisador.analisar(new ConjuntoAlocacoesValidado(ESCOPO, List.of(operacoes)));
    }

    private static OperacaoCreditoNaPosicao operacao(int id, String principal, String saldo,
            AlocacaoPrincipal... alocacoes) {
        return new OperacaoCreditoNaPosicao(new UUID(0, id), new BigDecimal(principal), new BigDecimal(saldo),
                List.of(alocacoes));
    }

    private static AlocacaoPrincipal alocacao(int id, String cnpjSacador, String cnpjSacado,
            String principal, String saldo) {
        var referencia = new ReferenciaDuplicata("ESCRITURADOR_FICTICIO", new UUID(1, id), cnpjSacador);
        return new AlocacaoPrincipal(new UUID(0, id), referencia, cnpjSacado, new BigDecimal(principal),
                new BigDecimal(saldo));
    }

    private static ExposicaoSacado grupo(String cnpj, String exposicao, String percentual) {
        return new ExposicaoSacado(cnpj, new BigDecimal(exposicao), new BigDecimal(percentual));
    }
}
