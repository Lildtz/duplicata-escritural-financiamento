package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record ObrigacaoLiquidacao(Referencia referencia, String cnpjSacado, LocalDate inicio,
        LocalDate vencimento, BigDecimal principalExigivel) {
    private static final Pattern CNPJ_COMPLETO = Pattern.compile("[A-Z0-9]{12}[0-9]{2}");

    public ObrigacaoLiquidacao {
        Objects.requireNonNull(referencia, "Referência da obrigação obrigatória");
        validarCnpj(cnpjSacado, "CNPJ do sacado");
        Objects.requireNonNull(inicio, "Início da obrigação obrigatório");
        Objects.requireNonNull(vencimento, "Vencimento obrigatório");
        if (vencimento.isBefore(inicio)) {
            throw new IllegalArgumentException("Vencimento anterior ao início da obrigação");
        }
        principalExigivel = principalEmCentavos(principalExigivel);
    }

    public record Referencia(String origemEscrituracao, UUID idDuplicata, String cnpjSacador) {
        public Referencia {
            validarIdentificador(origemEscrituracao, "Origem da escrituração");
            if (idDuplicata == null || idDuplicata.equals(new UUID(0, 0))) {
                throw new IllegalArgumentException("UUID da duplicata inválido");
            }
            validarCnpj(cnpjSacador, "CNPJ do sacador");
        }
    }

    private static void validarCnpj(String cnpj, String campo) {
        if (cnpj == null || !CNPJ_COMPLETO.matcher(cnpj).matches()) {
            throw new IllegalArgumentException(campo + " deve estar no formato completo e canônico");
        }
    }

    static void validarIdentificador(String valor, String campo) {
        if (valor == null || valor.isBlank() || !valor.equals(valor.strip())) {
            throw new IllegalArgumentException(campo + " inválido");
        }
    }

    static BigDecimal principalEmCentavos(BigDecimal valor) {
        if (valor == null || valor.signum() <= 0) {
            throw new IllegalArgumentException("Valor de principal deve ser positivo");
        }
        try {
            return valor.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException falha) {
            throw new IllegalArgumentException("Valor de principal deve ser representável em centavos", falha);
        }
    }
}
