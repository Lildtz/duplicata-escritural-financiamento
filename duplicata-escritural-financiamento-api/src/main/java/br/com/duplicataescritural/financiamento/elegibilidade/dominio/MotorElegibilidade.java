package br.com.duplicataescritural.financiamento.elegibilidade.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;

public class MotorElegibilidade {
    public AvaliacaoElegibilidade avaliar(DuplicataConsultada duplicata, LocalDate dataReferencia) {
        Objects.requireNonNull(duplicata, "Duplicata obrigatória");
        var avaliacao = avaliarNominal(duplicata.valorNominal(), duplicata.dataVencimento(), dataReferencia);
        return new AvaliacaoElegibilidade(duplicata, dataReferencia, avaliacao.resultado(), avaliacao.motivos());
    }

    public AvaliacaoNominal avaliarNominal(BigDecimal valorNominal, LocalDate vencimento, LocalDate dataReferencia) {
        Objects.requireNonNull(valorNominal, "Valor nominal obrigatório");
        Objects.requireNonNull(vencimento, "Vencimento obrigatório");
        Objects.requireNonNull(dataReferencia, "Data de referência obrigatória");

        var motivos = new ArrayList<Motivo>();
        if (valorNominal.signum() <= 0) {
            motivos.add(Motivo.VALOR_NOMINAL_NAO_POSITIVO);
        }
        if (valorNominal.stripTrailingZeros().scale() > 2) {
            motivos.add(Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO);
        }
        boolean valorInconsistente = !motivos.isEmpty();

        if (vencimento.isBefore(dataReferencia)) {
            motivos.add(Motivo.VENCIMENTO_ANTERIOR_A_REFERENCIA);
        } else if (vencimento.isEqual(dataReferencia)) {
            motivos.add(Motivo.VENCIMENTO_NA_DATA_REFERENCIA);
        }

        Resultado resultado;
        if (valorInconsistente) {
            resultado = Resultado.INDETERMINADO;
        } else if (!motivos.isEmpty()) {
            resultado = Resultado.INELEGIVEL;
        } else {
            resultado = Resultado.ELEGIVEL;
        }
        return new AvaliacaoNominal(dataReferencia, resultado, motivos);
    }

    public record AvaliacaoNominal(LocalDate dataReferencia, Resultado resultado, List<Motivo> motivos) {
        public AvaliacaoNominal {
            Objects.requireNonNull(dataReferencia);
            Objects.requireNonNull(resultado);
            motivos = List.copyOf(motivos);
        }
    }
}
