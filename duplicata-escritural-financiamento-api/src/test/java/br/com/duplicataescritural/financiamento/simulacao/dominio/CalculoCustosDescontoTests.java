package br.com.duplicataescritural.financiamento.simulacao.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofIndeterminado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoIofIndeterminado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DuplicataParaDesconto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof.*;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoIofIndeterminado.*;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoSemLiquido.*;
import static org.assertj.core.api.Assertions.*;

class CalculoCustosDescontoTests {
    private static final LocalDate ANTECIPACAO = LocalDate.of(2025, 7, 17);
    private static final PremissasCustos PJ_SEM_TARIFA = new PremissasCustos(REGIME_GERAL_PJ, Optional.of(BigDecimal.ZERO));
    private static final PremissasCustos SIMPLES_SEM_TARIFA =
            new PremissasCustos(SIMPLES_NACIONAL_COMPROVADO, Optional.of(BigDecimal.ZERO));
    private final MotorSimulacaoDescontoDuplicatas motor = new MotorSimulacaoDescontoDuplicatas();

    @Test
    void aplicaIofAoValorAposJurosEDeduzTarifaSomenteNoLiquido() {
        var desconto = motor.simular(ANTECIPACAO, decimal("0.02"), List.of(duplicata("1", 45, "10000.00")));
        var custos = CalculoCustosDesconto.calcular(desconto, new PremissasCustos(REGIME_GERAL_PJ, Optional.of(decimal("10.00"))));

        assertThat(custos.iof()).isEqualTo(new IofCalculado("DESCONTO_PJ_DECRETO_12499_2025", ANTECIPACAO,
                decimal("9700.00"), decimal("0.000082"), decimal("0.0038"), decimal("35.79"), decimal("36.86")));
        assertThat(((IofCalculado) custos.iof()).valorTotal()).isEqualTo(decimal("72.65"));
        assertThat(custos.valorAposIofAntesDeTarifa()).contains(decimal("9627.35"));
        assertThat(custos.valorLiquidoEstimado()).contains(decimal("9617.35"));
        assertThat(custos.motivosSemLiquido()).isEmpty();
        assertThat(desconto.saldoRemanescenteTotal()).isEqualTo(decimal("10000.00"));
    }

    @Test
    void afericaoInclusivaDoSimplesUsaValoresAposJurosDeTodosOsIuds() {
        var duplicatas = List.of(duplicata("2", 90, "15957.45"), duplicata("1", 30, "15306.12"));
        var taxa = decimal("0.02");
        var desconto = motor.simular(ANTECIPACAO, taxa, duplicatas);
        var custos = CalculoCustosDesconto.calcular(desconto, SIMPLES_SEM_TARIFA);

        assertThat(custos.iof()).isEqualTo(new IofCalculado("DESCONTO_PJ_DECRETO_12499_2025", ANTECIPACAO,
                decimal("30000.00"), decimal("0.0000274"), decimal("0.0038"), decimal("49.32"), decimal("114.00")));
        assertThat(custos.valorLiquidoEstimado()).contains(decimal("29836.68"));
        assertThat(CalculoCustosDesconto.calcular(motor.simular(ANTECIPACAO, taxa, duplicatas.reversed()), SIMPLES_SEM_TARIFA))
                .isEqualTo(custos);
    }

    @Test
    void ultrapassarLimiteEmUmCentavoAplicaAliquotaGeralAoLoteTodo() {
        var desconto = motor.simular(ANTECIPACAO, BigDecimal.ZERO,
                List.of(duplicata("1", 30, "15000.00"), duplicata("2", 90, "15000.01")));
        var custos = CalculoCustosDesconto.calcular(desconto, SIMPLES_SEM_TARIFA);

        assertThat(custos.iof()).isEqualTo(new IofCalculado("DESCONTO_PJ_DECRETO_12499_2025", ANTECIPACAO,
                decimal("30000.01"), decimal("0.000082"), decimal("0.0038"), decimal("147.60"), decimal("114.00")));
        assertThat(custos.valorLiquidoEstimado()).contains(decimal("29738.41"));
    }

    @ParameterizedTest
    @CsvSource({"364,29.85", "365,29.93", "366,29.93"})
    void limitaSomenteComponenteDiarioPorIud(int dias, String diarioEsperado) {
        var desconto = motor.simular(ANTECIPACAO, BigDecimal.ZERO,
                List.of(duplicata("1", dias, "1000.00"), duplicata("2", 30, "1000.00")));
        var iof = (IofCalculado) CalculoCustosDesconto.calcular(desconto, PJ_SEM_TARIFA).iof();

        assertThat(iof.valorDiario()).isEqualTo(decimal(diarioEsperado).add(decimal("2.46")));
        assertThat(iof.valorAdicional()).isEqualTo(decimal("7.60"));
    }

    @Test
    void arredondaMeioCentavoParaCimaNaConsolidacaoDoComponente() {
        var iof = (IofCalculado) CalculoCustosDesconto.calcular(desconto("2500.00", 1), PJ_SEM_TARIFA).iof();

        assertThat(iof.valorDiario()).isEqualTo(decimal("0.21"));
        assertThat(iof.valorAdicional()).isEqualTo(decimal("9.50"));
    }

    @Test
    void somaFracoesDeCentavoDeCadaIudAntesDeArredondarCadaComponente() {
        var desconto = motor.simular(ANTECIPACAO, BigDecimal.ZERO,
                List.of(duplicata("1", 31, "1.00"), duplicata("2", 31, "1.00")));
        var iof = (IofCalculado) CalculoCustosDesconto.calcular(desconto, PJ_SEM_TARIFA).iof();

        assertThat(iof.valorDiario()).isEqualTo(decimal("0.01"));
        assertThat(iof.valorAdicional()).isEqualTo(decimal("0.01"));
        assertThat(iof.valorTotal()).isEqualTo(decimal("0.02"));
    }

    @Test
    void dataAnteriorAoRecorteImpedeIofELiquidoMesmoComTarifaZero() {
        var desconto = motor.simular(ANTECIPACAO.minusDays(1), BigDecimal.ZERO, List.of(duplicata("1", 45, "100.00")));
        var custos = CalculoCustosDesconto.calcular(desconto, PJ_SEM_TARIFA);

        assertThat(custos.iof()).isEqualTo(new IofIndeterminado(VIGENCIA_FISCAL_FORA_DO_RECORTE));
        assertThat(custos.valorAposIofAntesDeTarifa()).isEmpty();
        assertThat(custos.valorLiquidoEstimado()).isEmpty();
        assertThat(custos.motivosSemLiquido()).containsExactly(IOF_INDETERMINADO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"29999.99", "30000.00"})
    void opcaoPeloSimplesDesconhecidaImpedeIofQuandoPodeMudarAliquota(String base) {
        var custos = CalculoCustosDesconto.calcular(desconto(base, 30),
                new PremissasCustos(DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS, Optional.empty()));

        assertThat(custos.iof()).isEqualTo(new IofIndeterminado(OPCAO_PELO_SIMPLES_DESCONHECIDA));
        assertThat(custos.valorAposIofAntesDeTarifa()).isEmpty();
        assertThat(custos.valorLiquidoEstimado()).isEmpty();
        assertThat(custos.motivosSemLiquido()).containsExactlyInAnyOrder(IOF_INDETERMINADO, TARIFA_DESCONHECIDA);
    }

    @Test
    void calculaAcimaDoLimiteQuandoSoAOpcaoPeloSimplesEDesconhecida() {
        var custos = CalculoCustosDesconto.calcular(desconto("30000.01", 30),
                new PremissasCustos(DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS, Optional.of(BigDecimal.ZERO)));

        assertThat(custos.premissas().enquadramento()).isEqualTo(DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS);
        assertThat(((IofCalculado) custos.iof()).aliquotaDiaria()).isEqualTo(decimal("0.000082"));
        assertThat(custos.valorLiquidoEstimado()).contains(decimal("29812.21"));
    }

    @ParameterizedTest
    @CsvSource({
            "30000.00,DESCONHECIDO,ENQUADRAMENTO_DESCONHECIDO",
            "30000.01,DESCONHECIDO,ENQUADRAMENTO_DESCONHECIDO",
            "30000.00,FORA_DO_RECORTE,ENQUADRAMENTO_FORA_DO_RECORTE",
            "30000.01,FORA_DO_RECORTE,ENQUADRAMENTO_FORA_DO_RECORTE"
    })
    void exigePertencaAoRecorteTributarioIndependentementeDoValor(String base, EnquadramentoIof enquadramento,
            MotivoIofIndeterminado motivo) {
        var custos = CalculoCustosDesconto.calcular(desconto(base, 30),
                new PremissasCustos(enquadramento, Optional.of(BigDecimal.ZERO)));

        assertThat(custos.iof()).isEqualTo(new IofIndeterminado(motivo));
        assertThat(custos.valorAposIofAntesDeTarifa()).isEmpty();
        assertThat(custos.valorLiquidoEstimado()).isEmpty();
        assertThat(custos.motivosSemLiquido()).containsExactly(IOF_INDETERMINADO);
    }

    @Test
    void distingueTarifaZeroDeDesconhecidaSemAlterarIof() {
        var desconto = desconto("1000.00", 30);
        var custosSemTarifa = CalculoCustosDesconto.calcular(desconto, PJ_SEM_TARIFA);
        var custosTarifaDesconhecida = CalculoCustosDesconto.calcular(desconto,
                new PremissasCustos(REGIME_GERAL_PJ, Optional.empty()));

        assertThat(custosTarifaDesconhecida.iof()).isEqualTo(custosSemTarifa.iof());
        assertThat(custosTarifaDesconhecida.valorAposIofAntesDeTarifa()).contains(decimal("993.74"));
        assertThat(custosTarifaDesconhecida.valorLiquidoEstimado()).isEmpty();
        assertThat(custosTarifaDesconhecida.motivosSemLiquido()).containsExactly(TARIFA_DESCONHECIDA);
        assertThat(custosSemTarifa.premissas().tarifa()).contains(decimal("0.00"));
        assertThat(custosSemTarifa.valorLiquidoEstimado()).contains(decimal("993.74"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"993.74", "993.75"})
    void tarifaQueConsomeOLiquidoPreservaCustosSemValorEstimado(String tarifa) {
        var custos = CalculoCustosDesconto.calcular(desconto("1000.00", 30),
                new PremissasCustos(REGIME_GERAL_PJ, Optional.of(decimal(tarifa))));

        assertThat(custos.valorAposIofAntesDeTarifa()).contains(decimal("993.74"));
        assertThat(custos.premissas().tarifa()).contains(decimal(tarifa));
        assertThat(custos.valorLiquidoEstimado()).isEmpty();
        assertThat(custos.motivosSemLiquido()).containsExactly(VALOR_LIQUIDO_NAO_POSITIVO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "0.001"})
    void rejeitaTarifaNegativaOuComFracaoDeCentavo(String tarifa) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PremissasCustos(REGIME_GERAL_PJ, Optional.of(decimal(tarifa))));
    }

    @Test
    void exigeEnquadramentoExplicitoMesmoQuandoDesconhecido() {
        assertThatNullPointerException().isThrownBy(() -> new PremissasCustos(null, Optional.empty()));
    }

    private MotorSimulacaoDescontoDuplicatas.SimulacaoDesconto desconto(String saldo, int dias) {
        return motor.simular(ANTECIPACAO, BigDecimal.ZERO, List.of(duplicata("1", dias, saldo)));
    }

    private static DuplicataParaDesconto duplicata(String iud, int dias, String saldo) {
        return new DuplicataParaDesconto(iud, ANTECIPACAO.plusDays(dias), decimal(saldo));
    }

    private static BigDecimal decimal(String valor) { return new BigDecimal(valor); }
}
