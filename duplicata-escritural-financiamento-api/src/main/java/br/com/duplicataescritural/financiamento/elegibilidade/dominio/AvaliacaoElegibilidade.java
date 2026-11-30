package br.com.duplicataescritural.financiamento.elegibilidade.dominio;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;

public record AvaliacaoElegibilidade(DuplicataConsultada duplicata, LocalDate dataReferencia,
        Resultado resultado, List<Motivo> motivos) {
    public enum Resultado { ELEGIVEL, INELEGIVEL, INDETERMINADO }
    public enum Motivo {
        VALOR_NOMINAL_NAO_POSITIVO,
        VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO,
        VENCIMENTO_ANTERIOR_A_REFERENCIA,
        VENCIMENTO_NA_DATA_REFERENCIA
    }

    public AvaliacaoElegibilidade {
        Objects.requireNonNull(duplicata);
        Objects.requireNonNull(dataReferencia);
        Objects.requireNonNull(resultado);
        motivos = List.copyOf(motivos);
    }
}
