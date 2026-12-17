package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.DuplicataNominalPorIud;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalisadorConcentracaoSacadoTests {
    private static final EscopoConcentracao ESCOPO = new EscopoConcentracao(
            new UUID(0, 1), "universo-ficticio", Instant.parse("2030-01-11T02:59:59Z"));
    private static final String SACADOR = "11222333000181";
    private static final String OUTRO_SACADOR = "11222333000262";
    private static final String SACADO = "12ABC34501DE35";
    private static final String FILIAL_DO_SACADO = "12ABC34502DE06";
    private static final String OUTRO_SACADO = "00990011000166";
    private final AnalisadorConcentracaoSacado analisador = new AnalisadorConcentracaoSacado();

    @Test
    void retornaZeroSemGruposParaConjuntoVazio() {
        var resultado = analisador.analisar(new ConjuntoNominalValidado(ESCOPO, List.of()));

        assertThat(resultado.escopo()).isEqualTo(ESCOPO);
        assertThat(resultado.totalNominalConsiderado()).isEqualTo(new BigDecimal("0.00"));
        assertThat(resultado.grupos()).isEmpty();
    }

    @Test
    void concentraDuplicatasDoMesmoSacadoMesmoComSacadoresDiferentes() {
        var resultado = analisar(
                duplicata(1, SACADOR, SACADO, "0.100"),
                duplicata(2, OUTRO_SACADOR, SACADO, "0.20"));

        assertThat(resultado.totalNominalConsiderado()).isEqualTo(new BigDecimal("0.30"));
        assertThat(resultado.grupos()).containsExactly(grupo(SACADO, "0.30", 2, "100.00"));
    }

    @Test
    void separaFiliaisComOMesmoCnpjRaizEOrdenaPeloTotal() {
        var resultado = analisar(
                duplicata(1, SACADOR, SACADO, "100.00"),
                duplicata(2, SACADOR, FILIAL_DO_SACADO, "300.00"),
                duplicata(3, OUTRO_SACADOR, SACADO, "100.00"));

        assertThat(resultado.totalNominalConsiderado()).isEqualTo(new BigDecimal("500.00"));
        assertThat(resultado.grupos()).containsExactly(
                grupo(FILIAL_DO_SACADO, "300.00", 1, "60.00"),
                grupo(SACADO, "200.00", 2, "40.00"));
    }

    @Test
    void somaValoresElevadosExatamenteEOrdenaPeloTotalMesmoComPercentuaisIguais() {
        var resultado = analisar(
                duplicata(1, SACADOR, SACADO, "999999999999.98"),
                duplicata(2, SACADOR, FILIAL_DO_SACADO, "999999999999.99"),
                duplicata(3, SACADOR, OUTRO_SACADO, "0.01"));

        assertThat(resultado.totalNominalConsiderado()).isEqualTo(new BigDecimal("1999999999999.98"));
        assertThat(resultado.grupos()).containsExactly(
                grupo(FILIAL_DO_SACADO, "999999999999.99", 1, "50.00"),
                grupo(SACADO, "999999999999.98", 1, "50.00"),
                grupo(OUTRO_SACADO, "0.01", 1, "0.00"));
    }

    @Test
    void arredondaPercentuaisComHalfUpSemForcarSomaDeCem() {
        var resultado = analisar(
                duplicata(1, SACADOR, SACADO, "1.00"),
                duplicata(2, SACADOR, OUTRO_SACADO, "31.00"));

        assertThat(resultado.grupos()).containsExactly(
                grupo(OUTRO_SACADO, "31.00", 1, "96.88"),
                grupo(SACADO, "1.00", 1, "3.13"));
        var somaDosPercentuais = resultado.grupos().stream()
                .map(ConcentracaoSacado::participacaoPercentual)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(somaDosPercentuais).isEqualTo(new BigDecimal("100.01"));
    }

    @Test
    void desempataPorCnpjEProduzOMesmoResultadoParaOrdensDeEntradaDiferentes() {
        var primeira = duplicata(1, SACADOR, FILIAL_DO_SACADO, "1.00");
        var segunda = duplicata(2, SACADOR, SACADO, "1.00");
        var terceira = duplicata(3, SACADOR, OUTRO_SACADO, "1.00");

        var resultado = analisar(primeira, segunda, terceira);

        assertThat(resultado.grupos()).containsExactly(
                grupo(OUTRO_SACADO, "1.00", 1, "33.33"),
                grupo(SACADO, "1.00", 1, "33.33"),
                grupo(FILIAL_DO_SACADO, "1.00", 1, "33.33"));
        assertThat(analisar(terceira, primeira, segunda)).isEqualTo(resultado);
        assertThat(analisar(segunda, terceira, primeira)).isEqualTo(resultado);
    }

    @Test
    void retornaGruposImutaveis() {
        var resultado = analisar(duplicata(1, SACADOR, SACADO, "1.00"));

        assertThatThrownBy(() -> resultado.grupos().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void usaAMesmaAritmeticaParaSelecaoPorIudEPosicaoHistorica() {
        var historica = analisar(duplicata(1, SACADOR, SACADO, "1.000"), duplicata(2, SACADOR, FILIAL_DO_SACADO, "31.00"));
        var porIud = analisador.analisarPorIud(List.of(
                new DuplicataNominalPorIud("00000000000000000001", SACADO, new BigDecimal("1.000")),
                new DuplicataNominalPorIud("00000000000000000002", FILIAL_DO_SACADO, new BigDecimal("31.00"))));

        assertThat(porIud.totalNominalConsiderado()).isEqualTo(historica.totalNominalConsiderado());
        assertThat(porIud.grupos()).isEqualTo(historica.grupos());
    }

    @Test
    void rejeitaIudDuplicadoNaSelecaoMesmoComSacadosDistintos() {
        var iud = "00000000000000000001";
        var selecionadas = List.of(new DuplicataNominalPorIud(iud, SACADO, BigDecimal.ONE),
                new DuplicataNominalPorIud(iud, FILIAL_DO_SACADO, BigDecimal.ONE));

        assertThatThrownBy(() -> analisador.analisarPorIud(selecionadas)).isInstanceOf(IllegalArgumentException.class);
    }

    private AnalisadorConcentracaoSacado.ConcentracaoNominal analisar(DuplicataNominal... duplicatas) {
        return analisador.analisar(new ConjuntoNominalValidado(ESCOPO, List.of(duplicatas)));
    }

    private static DuplicataNominal duplicata(int id, String sacador, String sacado, String valor) {
        return new DuplicataNominal(new UUID(0, id), sacador, sacado, new BigDecimal(valor));
    }

    private static ConcentracaoSacado grupo(String cnpj, String valor, int quantidade, String percentual) {
        return new ConcentracaoSacado(cnpj, new BigDecimal(valor), quantidade, new BigDecimal(percentual));
    }
}
