package br.com.duplicataescritural.financiamento.simulacao.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.SimulacaoDesconto;

/** IOF-Crédito e tarifa deduzida na liberação de uma operação simulada de desconto. */
public final class CalculoCustosDesconto {
    private static final String REGRA_FISCAL = "DESCONTO_PJ_DECRETO_12499_2025";
    private static final LocalDate PRIMEIRA_DATA_SUPORTADA = LocalDate.of(2025, 7, 17);
    private static final long LIMITE_DIAS_IOF = 365;
    private static final BigDecimal LIMITE_SIMPLES_POR_OPERACAO = new BigDecimal("30000.00");
    private static final BigDecimal ALIQUOTA_DIARIA_GERAL = new BigDecimal("0.000082");
    private static final BigDecimal ALIQUOTA_DIARIA_SIMPLES = new BigDecimal("0.0000274");
    private static final BigDecimal ALIQUOTA_ADICIONAL = new BigDecimal("0.0038");

    private CalculoCustosDesconto() { }

    public static CustosDesconto calcular(SimulacaoDesconto desconto, PremissasCustos premissas) {
        var iof = calcularIof(desconto, premissas.enquadramento());
        var motivos = new ArrayList<MotivoSemLiquido>();
        if (premissas.tarifa().isEmpty()) {
            motivos.add(MotivoSemLiquido.TARIFA_DESCONHECIDA);
        }
        if (!(iof instanceof IofCalculado calculado)) {
            motivos.add(MotivoSemLiquido.IOF_INDETERMINADO);
            return new CustosDesconto(premissas, iof, Optional.empty(), Optional.empty(), motivos);
        }

        var valorAposIof = calculado.baseOperacao().subtract(calculado.valorTotal());
        var liquido = premissas.tarifa().map(valorAposIof::subtract);
        if (liquido.isPresent() && liquido.get().signum() <= 0) {
            motivos.add(MotivoSemLiquido.VALOR_LIQUIDO_NAO_POSITIVO);
            liquido = Optional.empty();
        }
        return new CustosDesconto(premissas, calculado, Optional.of(valorAposIof), liquido, motivos);
    }

    private static ResultadoIof calcularIof(SimulacaoDesconto desconto, EnquadramentoIof enquadramento) {
        var dataAntecipacao = desconto.dataAntecipacao();
        if (dataAntecipacao.isBefore(PRIMEIRA_DATA_SUPORTADA)) {
            return new IofIndeterminado(MotivoIofIndeterminado.VIGENCIA_FISCAL_FORA_DO_RECORTE);
        }
        if (enquadramento == EnquadramentoIof.DESCONHECIDO) {
            return new IofIndeterminado(MotivoIofIndeterminado.ENQUADRAMENTO_DESCONHECIDO);
        }
        if (enquadramento == EnquadramentoIof.FORA_DO_RECORTE) {
            return new IofIndeterminado(MotivoIofIndeterminado.ENQUADRAMENTO_FORA_DO_RECORTE);
        }

        var baseOperacao = desconto.valorAntecipadoTotalAntesDeTributosETarifas();
        boolean dentroDoLimite = baseOperacao.compareTo(LIMITE_SIMPLES_POR_OPERACAO) <= 0;
        if (dentroDoLimite && enquadramento == EnquadramentoIof.DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS) {
            return new IofIndeterminado(MotivoIofIndeterminado.OPCAO_PELO_SIMPLES_DESCONHECIDA);
        }
        var aliquotaDiaria = dentroDoLimite && enquadramento == EnquadramentoIof.SIMPLES_NACIONAL_COMPROVADO
                ? ALIQUOTA_DIARIA_SIMPLES : ALIQUOTA_DIARIA_GERAL;

        var somaDiaria = BigDecimal.ZERO;
        for (var duplicata : desconto.duplicatas()) {
            long diasTributados = Math.min(duplicata.diasCorridos(), LIMITE_DIAS_IOF);
            var contribuicao = duplicata.valorAntecipadoAntesDeTributosETarifas().multiply(aliquotaDiaria)
                    .multiply(BigDecimal.valueOf(diasTributados));
            somaDiaria = somaDiaria.add(contribuicao);
        }
        var adicional = baseOperacao.multiply(ALIQUOTA_ADICIONAL);
        return new IofCalculado(REGRA_FISCAL, dataAntecipacao, baseOperacao, aliquotaDiaria, ALIQUOTA_ADICIONAL,
                somaDiaria.setScale(2, RoundingMode.HALF_UP), adicional.setScale(2, RoundingMode.HALF_UP));
    }

    public enum EnquadramentoIof {
        REGIME_GERAL_PJ, SIMPLES_NACIONAL_COMPROVADO, DESCONHECIDO_ENTRE_REGIMES_SUPORTADOS,
        DESCONHECIDO, FORA_DO_RECORTE
    }

    public record PremissasCustos(EnquadramentoIof enquadramento, Optional<BigDecimal> tarifa) {
        public PremissasCustos {
            Objects.requireNonNull(enquadramento, "Enquadramento do IOF obrigatório");
            Objects.requireNonNull(tarifa, "Informe a tarifa ou declare seu desconhecimento");
            tarifa = tarifa.map(valor -> {
                if (valor.signum() < 0 || valor.stripTrailingZeros().scale() > 2) {
                    throw new IllegalArgumentException("Tarifa deve ser não negativa e representável em centavos");
                }
                return valor.setScale(2, RoundingMode.UNNECESSARY);
            });
        }
    }

    public sealed interface ResultadoIof permits IofCalculado, IofIndeterminado { }

    public record IofCalculado(String regraFiscal, LocalDate dataAntecipacao, BigDecimal baseOperacao,
            BigDecimal aliquotaDiaria, BigDecimal aliquotaAdicional, BigDecimal valorDiario, BigDecimal valorAdicional)
            implements ResultadoIof {
        public BigDecimal valorTotal() { return valorDiario.add(valorAdicional); }
    }

    public record IofIndeterminado(MotivoIofIndeterminado motivo) implements ResultadoIof { }

    public enum MotivoIofIndeterminado {
        VIGENCIA_FISCAL_FORA_DO_RECORTE, OPCAO_PELO_SIMPLES_DESCONHECIDA,
        ENQUADRAMENTO_DESCONHECIDO, ENQUADRAMENTO_FORA_DO_RECORTE
    }

    public record CustosDesconto(PremissasCustos premissas, ResultadoIof iof,
            Optional<BigDecimal> valorAposIofAntesDeTarifa, Optional<BigDecimal> valorLiquidoEstimado,
            List<MotivoSemLiquido> motivosSemLiquido) {
        public CustosDesconto { motivosSemLiquido = List.copyOf(motivosSemLiquido); }
    }

    public enum MotivoSemLiquido { TARIFA_DESCONHECIDA, IOF_INDETERMINADO, VALOR_LIQUIDO_NAO_POSITIVO }
}
