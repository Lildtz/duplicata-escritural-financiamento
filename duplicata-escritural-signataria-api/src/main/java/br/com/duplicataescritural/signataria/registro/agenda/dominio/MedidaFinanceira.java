package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record MedidaFinanceira(Estado estado, BigDecimal valor, Motivo motivo) {
    public static final BigDecimal ZERO = new BigDecimal("0.00");

    public enum Estado { COMPROVADO, DESCONHECIDO, CONTRADITÓRIO }

    public enum Motivo {
        FOTOGRAFIA_LEGADA, EVIDENCIA_AUSENTE, EVIDENCIA_INAPLICAVEL, MEDIDA_AUSENTE,
        COBERTURA_INSUFICIENTE, ALOCACAO_INSUFICIENTE, VALOR_INCOMPATIVEL, FATOS_INCOMPATIVEIS,
        EFEITOS_INCOMPATIVEIS, CONSOLIDACAO_INCOMPATIVEL, ITENS_INSUFICIENTES
    }

    public MedidaFinanceira {
        Objects.requireNonNull(estado);
        if (estado == Estado.COMPROVADO) {
            if (valor == null || valor.signum() < 0 || motivo != null) {
                throw new IllegalArgumentException("Medida comprovada exige valor não negativo");
            }
            valor = valor.setScale(2, RoundingMode.UNNECESSARY);
        } else if (valor != null || motivo == null) {
            throw new IllegalArgumentException("Medida sem comprovação exige motivo e ausência de valor");
        }
    }

    public static MedidaFinanceira comprovado(BigDecimal valor) {
        return new MedidaFinanceira(Estado.COMPROVADO, valor, null);
    }

    public static MedidaFinanceira desconhecido(Motivo motivo) {
        return new MedidaFinanceira(Estado.DESCONHECIDO, null, motivo);
    }

    public static MedidaFinanceira contraditorio(Motivo motivo) {
        return new MedidaFinanceira(Estado.CONTRADITÓRIO, null, motivo);
    }
}
