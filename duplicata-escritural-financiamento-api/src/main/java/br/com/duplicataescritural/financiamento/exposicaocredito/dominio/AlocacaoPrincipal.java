package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Parcela do principal da operação atribuída analiticamente ao sacado. Valores em BRL. */
public record AlocacaoPrincipal(UUID idAlocacao, ReferenciaDuplicata duplicata, String cnpjSacado,
        BigDecimal principalContratado, BigDecimal saldoDevedorPrincipal) {
    private static final Pattern CNPJ_COMPLETO = Pattern.compile("[A-Z0-9]{12}[0-9]{2}");

    public AlocacaoPrincipal {
        Objects.requireNonNull(idAlocacao, "Identificador da alocação obrigatório");
        Objects.requireNonNull(duplicata, "Referência da duplicata obrigatória");
        validarCnpj(cnpjSacado, "CNPJ do sacado");
        principalContratado = valorEmCentavos(principalContratado, "Principal contratado da alocação");
        saldoDevedorPrincipal = valorEmCentavos(saldoDevedorPrincipal, "Saldo de principal da alocação");
        if (saldoDevedorPrincipal.compareTo(principalContratado) > 0) {
            throw new IllegalArgumentException("Saldo de principal da alocação superior ao principal contratado");
        }
    }

    public record ReferenciaDuplicata(String origemEscrituracao, UUID idDuplicata, String cnpjSacador) {
        public ReferenciaDuplicata {
            if (origemEscrituracao == null || origemEscrituracao.isBlank()
                    || !origemEscrituracao.equals(origemEscrituracao.strip())) {
                throw new IllegalArgumentException("Origem da escrituração inválida");
            }
            Objects.requireNonNull(idDuplicata, "Identificador da duplicata obrigatório");
            validarCnpj(cnpjSacador, "CNPJ do sacador");
        }
    }

    static BigDecimal valorEmCentavos(BigDecimal valor, String campo) {
        if (valor == null || valor.signum() < 0) {
            throw new IllegalArgumentException(campo + " deve ser informado e não negativo");
        }
        try {
            return valor.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException falha) {
            throw new IllegalArgumentException(campo + " deve ser representável em centavos", falha);
        }
    }

    private static void validarCnpj(String cnpj, String campo) {
        if (cnpj == null || !CNPJ_COMPLETO.matcher(cnpj).matches()) {
            throw new IllegalArgumentException(campo + " deve estar no formato completo e canônico");
        }
        if (cnpj.chars().distinct().count() == 1
                || digitoVerificador(cnpj, 12) != cnpj.charAt(12) - '0'
                || digitoVerificador(cnpj, 13) != cnpj.charAt(13) - '0') {
            throw new IllegalArgumentException(campo + " possui dígitos verificadores inválidos");
        }
    }

    private static int digitoVerificador(String cnpj, int tamanhoBase) {
        int soma = 0;
        for (int i = 0; i < tamanhoBase; i++) {
            int peso = 2 + (tamanhoBase - 1 - i) % 8;
            soma += (cnpj.charAt(i) - '0') * peso;
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }
}
