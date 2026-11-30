package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class AnalisadorConcentracaoSacado {
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO_NOMINAL = BigDecimal.ZERO.setScale(2);
    private static final Comparator<ConcentracaoSacado> ORDEM_DOS_GRUPOS =
            Comparator.comparing(ConcentracaoSacado::totalNominal, Comparator.reverseOrder())
                    .thenComparing(ConcentracaoSacado::cnpjSacado);

    public ConcentracaoNominal analisar(ConjuntoNominalValidado conjunto) {
        Objects.requireNonNull(conjunto, "Conjunto nominal obrigatório");
        Map<String, TotaisSacado> totaisPorSacado = new HashMap<>();
        for (var duplicata : conjunto.duplicatas()) {
            totaisPorSacado.merge(duplicata.cnpjSacado(), new TotaisSacado(duplicata.valorNominal(), 1),
                    TotaisSacado::somar);
        }

        var totalConsiderado = totaisPorSacado.values().stream()
                .map(TotaisSacado::valorNominal)
                .reduce(ZERO_NOMINAL, BigDecimal::add);
        var grupos = totaisPorSacado.entrySet().stream()
                .map(grupo -> {
                    var totais = grupo.getValue();
                    var percentual = totais.valorNominal().multiply(CEM).divide(totalConsiderado, 2, RoundingMode.HALF_UP);
                    return new ConcentracaoSacado(grupo.getKey(), totais.valorNominal(), totais.quantidade(), percentual);
                })
                .sorted(ORDEM_DOS_GRUPOS)
                .toList();

        return new ConcentracaoNominal(conjunto.escopo(), totalConsiderado, grupos);
    }

    private record TotaisSacado(BigDecimal valorNominal, int quantidade) {
        TotaisSacado somar(TotaisSacado outros) {
            return new TotaisSacado(valorNominal.add(outros.valorNominal), quantidade + outros.quantidade);
        }
    }

    public record ConcentracaoNominal(EscopoConcentracao escopo, BigDecimal totalNominalConsiderado,
            List<ConcentracaoSacado> grupos) {
        public ConcentracaoNominal {
            grupos = List.copyOf(grupos);
        }
    }

    public record ConcentracaoSacado(String cnpjSacado, BigDecimal totalNominal, int quantidadeDuplicatas,
            BigDecimal participacaoPercentual) { }
}
