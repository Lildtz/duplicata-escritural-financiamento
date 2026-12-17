package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record DuplicataNominal(UUID idDuplicata, String cnpjSacador, String cnpjSacado, BigDecimal valorNominal) {
    private static final Pattern CNPJ_COMPLETO = Pattern.compile("[A-Z0-9]{12}[0-9]{2}");

    public DuplicataNominal {
        Objects.requireNonNull(idDuplicata, "Identificador da duplicata obrigatório");
        Objects.requireNonNull(valorNominal, "Valor nominal obrigatório");
        validarCnpj(cnpjSacador, "CNPJ do sacador deve estar no formato completo e canônico");
        validarCnpj(cnpjSacado, "CNPJ do sacado deve estar no formato completo e canônico");
        valorNominal = normalizarValorNominal(valorNominal);
    }

    static BigDecimal normalizarValorNominal(BigDecimal valorNominal) {
        if (valorNominal.signum() <= 0) {
            throw new IllegalArgumentException("Valor nominal deve ser positivo");
        }
        try {
            return valorNominal.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException falha) {
            throw new IllegalArgumentException("Valor nominal deve ser representável em centavos", falha);
        }
    }

    static void validarCnpj(String cnpj, String mensagem) {
        if (cnpj == null || !CNPJ_COMPLETO.matcher(cnpj).matches()) {
            throw new IllegalArgumentException(mensagem);
        }
    }
}
