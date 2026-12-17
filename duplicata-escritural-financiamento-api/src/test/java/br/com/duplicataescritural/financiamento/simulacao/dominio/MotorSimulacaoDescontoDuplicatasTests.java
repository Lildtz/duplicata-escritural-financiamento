package br.com.duplicataescritural.financiamento.simulacao.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DescontoPorDuplicata;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DuplicataParaDesconto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class MotorSimulacaoDescontoDuplicatasTests {
    private static final LocalDate ANTECIPACAO = LocalDate.of(2026, 1, 5);
    private static final BigDecimal TAXA_MENSAL = new BigDecimal("0.02");
    private static final String IUD_1 = "00000000000000000001";
    private static final String IUD_2 = "00000000000000000002";
    private static final String IUD_3 = "00000000000000000003";

    private final MotorSimulacaoDescontoDuplicatas motor = new MotorSimulacaoDescontoDuplicatas();

    @ParameterizedTest
    @CsvSource({"45,300.00,9700.00", "90,600.00,9400.00"})
    void aplicaTaxaMensalAoSaldoAVencerProporcionalAosDias(int dias, String encargo, String antecipado) {
        var vencimento = ANTECIPACAO.plusDays(dias);
        var resultado = motor.simular(ANTECIPACAO, TAXA_MENSAL, List.of(duplicata(IUD_1, vencimento, "10000")));

        assertThat(resultado.dataAntecipacao()).isEqualTo(ANTECIPACAO);
        assertThat(resultado.taxaDescontoMensal()).isEqualTo(TAXA_MENSAL);
        assertThat(resultado.duplicatas()).containsExactly(new DescontoPorDuplicata(IUD_1, vencimento, dias,
                new BigDecimal("10000.00"), new BigDecimal(encargo), new BigDecimal(antecipado)));
        assertThat(resultado.saldoRemanescenteTotal()).isEqualTo(new BigDecimal("10000.00"));
        assertThat(resultado.encargoFinanceiroTotal()).isEqualTo(new BigDecimal(encargo));
        assertThat(resultado.valorAntecipadoTotalAntesDeTributosETarifas()).isEqualTo(new BigDecimal(antecipado));
    }

    @ParameterizedTest
    @CsvSource({"2028-02-28,2028-03-31,32,213.33", "2026-01-05,2026-01-11,6,40.00"})
    void usaDiasReaisInclusiveEmAnoBissextoEVencimentoNoDomingo(LocalDate antecipacao, LocalDate vencimento,
            int dias, String encargo) {
        var resultado = motor.simular(antecipacao, TAXA_MENSAL, List.of(duplicata(IUD_1, vencimento, "10000.00")));

        assertThat(resultado.duplicatas().getFirst().diasCorridos()).isEqualTo(dias);
        assertThat(resultado.encargoFinanceiroTotal()).isEqualTo(new BigDecimal(encargo));
    }

    @Test
    void arredondaMeioCentavoPorIudESomaAsLinhasEmOrdemDeVencimentoEIud() {
        var primeiroVencimento = ANTECIPACAO.plusDays(1);
        var segundoVencimento = ANTECIPACAO.plusDays(2);
        var duplicatas = new ArrayList<>(List.of(duplicata(IUD_1, segundoVencimento, "5.00"),
                duplicata(IUD_3, primeiroVencimento, "5.00"), duplicata(IUD_2, primeiroVencimento, "5.00")));
        var taxa = new BigDecimal("0.03");
        var resultado = motor.simular(ANTECIPACAO, taxa, duplicatas);

        assertThat(duplicatas).extracting(DuplicataParaDesconto::iud).containsExactly(IUD_1, IUD_3, IUD_2);
        assertThat(resultado.duplicatas()).extracting(DescontoPorDuplicata::iud).containsExactly(IUD_2, IUD_3, IUD_1);
        assertThat(resultado.duplicatas()).extracting(DescontoPorDuplicata::encargoFinanceiro)
                .containsExactly(new BigDecimal("0.01"), new BigDecimal("0.01"), new BigDecimal("0.01"));
        assertThat(resultado.saldoRemanescenteTotal()).isEqualTo(new BigDecimal("15.00"));
        assertThat(resultado.encargoFinanceiroTotal()).isEqualTo(new BigDecimal("0.03"));
        assertThat(resultado.valorAntecipadoTotalAntesDeTributosETarifas()).isEqualTo(new BigDecimal("14.97"));
        assertThat(motor.simular(ANTECIPACAO, taxa, duplicatas.reversed())).isEqualTo(resultado);
    }

    @Test
    void admiteTaxaZeroEPreservaSaldoExatoEmCentavos() {
        var resultado = motor.simular(ANTECIPACAO, BigDecimal.ZERO,
                List.of(duplicata(IUD_1, ANTECIPACAO.plusDays(1), "72.500")));

        assertThat(resultado.encargoFinanceiroTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(resultado.valorAntecipadoTotalAntesDeTributosETarifas()).isEqualTo(new BigDecimal("72.50"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-0.01", "72.501"})
    void rejeitaSaldoNaoPositivoOuComFracaoDeCentavo(String saldo) {
        assertThatIllegalArgumentException().isThrownBy(() -> duplicata(IUD_1, ANTECIPACAO.plusDays(1), saldo))
                .withMessage("Saldo remanescente deve ser positivo e representável em centavos");
    }

    @Test
    void rejeitaTaxaNegativa() {
        var duplicata = duplicata(IUD_1, ANTECIPACAO.plusDays(1), "100.00");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> motor.simular(ANTECIPACAO, new BigDecimal("-0.02"), List.of(duplicata)))
                .withMessage("Taxa de desconto mensal deve ser não negativa");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void rejeitaVencimentoNaDataDeAntecipacaoOuAnterior(int dias) {
        var duplicata = duplicata(IUD_1, ANTECIPACAO.plusDays(dias), "100.00");

        assertThatIllegalArgumentException().isThrownBy(() -> motor.simular(ANTECIPACAO, TAXA_MENSAL, List.of(duplicata)))
                .withMessage("Vencimento deve ser posterior à data de antecipação");
    }

    @ParameterizedTest
    @CsvSource({"100.00,1.00,30", "100.00,0.50,90", "0.01,0.50,30"})
    void rejeitaValorAntecipadoNaoPositivoInclusiveAposArredondamento(String saldo, String taxaMensal, int dias) {
        var duplicata = duplicata(IUD_1, ANTECIPACAO.plusDays(dias), saldo);
        var taxa = new BigDecimal(taxaMensal);

        assertThatIllegalArgumentException().isThrownBy(() -> motor.simular(ANTECIPACAO, taxa, List.of(duplicata)))
                .withMessage("Valor antecipado antes de tributos e tarifas deve ser positivo");
    }

    @Test
    void rejeitaLoteVazio() {
        assertThatIllegalArgumentException().isThrownBy(() -> motor.simular(ANTECIPACAO, TAXA_MENSAL, List.of()))
                .withMessage("Informe ao menos uma duplicata para simular o desconto");
    }

    @Test
    void rejeitaIudEmDuplicidadeMesmoComVencimentosDiferentes() {
        var duplicatas = List.of(duplicata(IUD_1, ANTECIPACAO.plusDays(1), "100.00"),
                duplicata(IUD_1, ANTECIPACAO.plusDays(2), "200.00"));

        assertThatIllegalArgumentException().isThrownBy(() -> motor.simular(ANTECIPACAO, TAXA_MENSAL, duplicatas))
                .withMessage("IUD duplicado na simulação");
    }

    private static DuplicataParaDesconto duplicata(String iud, LocalDate vencimento, String saldoRemanescente) {
        return new DuplicataParaDesconto(iud, vencimento, new BigDecimal(saldoRemanescente));
    }
}
