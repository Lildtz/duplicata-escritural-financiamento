package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;

public class AnalisadorExposicaoCredito {
    private static final BigDecimal ZERO_EM_CENTAVOS = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final Comparator<ExposicaoSacado> ORDEM_DOS_GRUPOS =
            Comparator.comparing(ExposicaoSacado::exposicao, Comparator.reverseOrder())
                    .thenComparing(ExposicaoSacado::cnpjSacado);

    public ExposicaoCredito analisar(ConjuntoAlocacoesValidado conjunto) {
        Objects.requireNonNull(conjunto, "Conjunto de alocações obrigatório");
        Map<String, BigDecimal> saldosPorSacado = new HashMap<>();
        for (var operacao : conjunto.operacoes()) {
            for (var alocacao : operacao.alocacoes()) {
                saldosPorSacado.merge(alocacao.cnpjSacado(), alocacao.saldoDevedorPrincipal(), BigDecimal::add);
            }
        }
        var total = saldosPorSacado.values().stream().reduce(ZERO_EM_CENTAVOS, BigDecimal::add);
        if (total.signum() == 0) {
            return new ExposicaoCredito(conjunto.escopo(), total, List.of());
        }
        var grupos = saldosPorSacado.entrySet().stream()
                .map(grupo -> {
                    var exposicao = grupo.getValue();
                    var participacao = exposicao.multiply(CEM).divide(total, 2, RoundingMode.HALF_UP);
                    return new ExposicaoSacado(grupo.getKey(), exposicao, participacao);
                })
                .sorted(ORDEM_DOS_GRUPOS)
                .toList();
        return new ExposicaoCredito(conjunto.escopo(), total, grupos);
    }

    public record ExposicaoCredito(Escopo escopo, BigDecimal exposicaoTotal, List<ExposicaoSacado> grupos) {
        public ExposicaoCredito {
            grupos = List.copyOf(grupos);
        }
    }

    public record ExposicaoSacado(String cnpjSacado, BigDecimal exposicao, BigDecimal participacaoPercentual) { }
}
