package br.com.duplicataescritural.financiamento.simulacao.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Simulação de desconto comercial simples em BRL sobre saldos remanescentes já validados. */
public final class MotorSimulacaoDescontoDuplicatas {
    private static final BigDecimal DIAS_DO_MES_DE_REFERENCIA = BigDecimal.valueOf(30);
    private static final BigDecimal ZERO_EM_CENTAVOS = new BigDecimal("0.00");
    private static final Comparator<DuplicataParaDesconto> ORDEM =
            Comparator.comparing(DuplicataParaDesconto::vencimento).thenComparing(DuplicataParaDesconto::iud);

    /** A taxa é uma fração decimal por 30 dias. 0,02 representa 2% a.m. */
    public SimulacaoDesconto simular(LocalDate dataAntecipacao, BigDecimal taxaDescontoMensal,
            List<DuplicataParaDesconto> duplicatas) {
        Objects.requireNonNull(dataAntecipacao, "Data de antecipação obrigatória");
        validarTaxaDescontoMensal(taxaDescontoMensal);
        var ordenadas = new ArrayList<>(List.copyOf(duplicatas));
        if (ordenadas.isEmpty()) {
            throw new IllegalArgumentException("Informe ao menos uma duplicata para simular o desconto");
        }

        ordenadas.sort(ORDEM);
        var iuds = new HashSet<String>();
        var linhas = new ArrayList<DescontoPorDuplicata>(ordenadas.size());
        var iudsSemAntecipacaoPositiva = new ArrayList<String>();
        var saldoRemanescenteTotal = ZERO_EM_CENTAVOS;
        var encargoFinanceiroTotal = ZERO_EM_CENTAVOS;
        for (var duplicata : ordenadas) {
            if (!iuds.add(duplicata.iud())) {
                throw new IllegalArgumentException("IUD duplicado na simulação");
            }
            var linha = calcularDesconto(duplicata, dataAntecipacao, taxaDescontoMensal);
            if (linha.valorAntecipadoAntesDeTributosETarifas().signum() <= 0) {
                iudsSemAntecipacaoPositiva.add(linha.iud());
                continue;
            }
            linhas.add(linha);
            saldoRemanescenteTotal = saldoRemanescenteTotal.add(linha.saldoRemanescente());
            encargoFinanceiroTotal = encargoFinanceiroTotal.add(linha.encargoFinanceiro());
        }
        if (!iudsSemAntecipacaoPositiva.isEmpty()) {
            throw new ValorAntecipadoNaoPositivo(iudsSemAntecipacaoPositiva);
        }

        return new SimulacaoDesconto(dataAntecipacao, taxaDescontoMensal, linhas, saldoRemanescenteTotal,
                encargoFinanceiroTotal, saldoRemanescenteTotal.subtract(encargoFinanceiroTotal));
    }

    public static void validarTaxaDescontoMensal(BigDecimal taxaDescontoMensal) {
        Objects.requireNonNull(taxaDescontoMensal, "Taxa de desconto mensal obrigatória");
        if (taxaDescontoMensal.signum() < 0) {
            throw new IllegalArgumentException("Taxa de desconto mensal deve ser não negativa");
        }
    }

    private DescontoPorDuplicata calcularDesconto(DuplicataParaDesconto duplicata, LocalDate dataAntecipacao,
            BigDecimal taxaDescontoMensal) {
        long diasCorridos = ChronoUnit.DAYS.between(dataAntecipacao, duplicata.vencimento());
        if (diasCorridos <= 0) {
            throw new IllegalArgumentException("Vencimento deve ser posterior à data de antecipação");
        }

        var encargoFinanceiro = duplicata.saldoRemanescente().multiply(taxaDescontoMensal)
                .multiply(BigDecimal.valueOf(diasCorridos)).divide(DIAS_DO_MES_DE_REFERENCIA, 2, RoundingMode.HALF_UP);
        var valorAntecipado = duplicata.saldoRemanescente().subtract(encargoFinanceiro);
        return new DescontoPorDuplicata(duplicata.iud(), duplicata.vencimento(), diasCorridos,
                duplicata.saldoRemanescente(), encargoFinanceiro, valorAntecipado);
    }

    public static final class ValorAntecipadoNaoPositivo extends IllegalArgumentException {
        private final List<String> iuds;

        private ValorAntecipadoNaoPositivo(List<String> iuds) {
            super("Valor antecipado antes de tributos e tarifas deve ser positivo");
            this.iuds = List.copyOf(iuds);
        }

        public List<String> iuds() { return iuds; }
    }

    public record DuplicataParaDesconto(String iud, LocalDate vencimento, BigDecimal saldoRemanescente) {
        public DuplicataParaDesconto {
            Objects.requireNonNull(iud, "IUD obrigatório");
            Objects.requireNonNull(vencimento, "Vencimento obrigatório");
            Objects.requireNonNull(saldoRemanescente, "Saldo remanescente obrigatório");
            if (iud.isBlank()) {
                throw new IllegalArgumentException("IUD deve ser preenchido");
            }
            if (saldoRemanescente.signum() <= 0 || saldoRemanescente.stripTrailingZeros().scale() > 2) {
                throw new IllegalArgumentException("Saldo remanescente deve ser positivo e representável em centavos");
            }
            saldoRemanescente = saldoRemanescente.setScale(2, RoundingMode.UNNECESSARY);
        }
    }

    public record DescontoPorDuplicata(String iud, LocalDate vencimento, long diasCorridos,
            BigDecimal saldoRemanescente, BigDecimal encargoFinanceiro, BigDecimal valorAntecipadoAntesDeTributosETarifas) { }

    public record SimulacaoDesconto(LocalDate dataAntecipacao, BigDecimal taxaDescontoMensal,
            List<DescontoPorDuplicata> duplicatas, BigDecimal saldoRemanescenteTotal, BigDecimal encargoFinanceiroTotal,
            BigDecimal valorAntecipadoTotalAntesDeTributosETarifas) {
        public SimulacaoDesconto {
            duplicatas = List.copyOf(duplicatas);
        }
    }
}
