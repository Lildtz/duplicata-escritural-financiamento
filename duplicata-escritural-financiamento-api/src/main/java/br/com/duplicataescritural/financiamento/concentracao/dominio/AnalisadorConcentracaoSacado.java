package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import static br.com.duplicataescritural.financiamento.concentracao.dominio.DuplicataNominal.normalizarValorNominal;
import static br.com.duplicataescritural.financiamento.concentracao.dominio.DuplicataNominal.validarCnpj;

public class AnalisadorConcentracaoSacado {
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO_NOMINAL = BigDecimal.ZERO.setScale(2);
    private static final Comparator<ConcentracaoSacado> ORDEM_DOS_GRUPOS =
            Comparator.comparing(ConcentracaoSacado::totalNominal, Comparator.reverseOrder())
                    .thenComparing(ConcentracaoSacado::cnpjSacado);

    public ConcentracaoNominal analisar(ConjuntoNominalValidado conjunto) {
        Objects.requireNonNull(conjunto, "Conjunto nominal obrigatório");
        var resumo = calcular(conjunto.duplicatas(), DuplicataNominal::cnpjSacado, DuplicataNominal::valorNominal);
        return new ConcentracaoNominal(conjunto.escopo(), resumo.totalNominalConsiderado(), resumo.grupos());
    }

    /** Calcula a concentração da seleção validada de uma única Carteira RDE. */
    public ResumoConcentracaoNominal analisarPorIud(List<DuplicataNominalPorIud> selecionadas) {
        var duplicatas = List.copyOf(selecionadas);
        var iuds = new HashSet<String>();
        for (var duplicata : duplicatas) {
            if (!iuds.add(duplicata.iud())) {
                throw new IllegalArgumentException("IUD repetido na seleção");
            }
        }
        return calcular(duplicatas, DuplicataNominalPorIud::cnpjSacado, DuplicataNominalPorIud::valorNominal);
    }

    private static <T> ResumoConcentracaoNominal calcular(List<T> duplicatas, Function<T, String> cnpjSacado,
            Function<T, BigDecimal> valorNominal) {
        Map<String, TotaisSacado> totaisPorSacado = new HashMap<>();
        for (var duplicata : duplicatas) {
            totaisPorSacado.merge(cnpjSacado.apply(duplicata), new TotaisSacado(valorNominal.apply(duplicata), 1),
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

        return new ResumoConcentracaoNominal(totalConsiderado, grupos);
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

    public record DuplicataNominalPorIud(String iud, String cnpjSacado, BigDecimal valorNominal) {
        public DuplicataNominalPorIud {
            if (iud == null || !iud.matches("[0-9]{20}")) {
                throw new IllegalArgumentException("IUD inválido");
            }
            Objects.requireNonNull(valorNominal, "Valor nominal obrigatório");
            validarCnpj(cnpjSacado, "CNPJ do sacado deve estar no formato completo e canônico");
            valorNominal = normalizarValorNominal(valorNominal);
        }
    }

    public record ResumoConcentracaoNominal(BigDecimal totalNominalConsiderado, List<ConcentracaoSacado> grupos) {
        public ResumoConcentracaoNominal { grupos = List.copyOf(grupos); }
    }

    public record ConcentracaoSacado(String cnpjSacado, BigDecimal totalNominal, int quantidadeDuplicatas,
            BigDecimal participacaoPercentual) { }
}
