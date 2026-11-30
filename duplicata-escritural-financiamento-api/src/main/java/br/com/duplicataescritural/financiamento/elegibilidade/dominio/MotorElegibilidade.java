package br.com.duplicataescritural.financiamento.elegibilidade.dominio;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;

public class MotorElegibilidade {
    public AvaliacaoElegibilidade avaliar(DuplicataConsultada duplicata, LocalDate dataReferencia) {
        Objects.requireNonNull(duplicata, "Duplicata obrigatória");
        Objects.requireNonNull(dataReferencia, "Data de referência obrigatória");

        var motivos = new ArrayList<Motivo>();
        var valor = duplicata.valorNominal();
        if (valor.signum() <= 0) {
            motivos.add(Motivo.VALOR_NOMINAL_NAO_POSITIVO);
        }
        if (valor.stripTrailingZeros().scale() > 2) {
            motivos.add(Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO);
        }
        boolean valorInconsistente = !motivos.isEmpty();

        if (duplicata.dataVencimento().isBefore(dataReferencia)) {
            motivos.add(Motivo.VENCIMENTO_ANTERIOR_A_REFERENCIA);
        } else if (duplicata.dataVencimento().isEqual(dataReferencia)) {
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
        return new AvaliacaoElegibilidade(duplicata, dataReferencia, resultado, motivos);
    }
}
