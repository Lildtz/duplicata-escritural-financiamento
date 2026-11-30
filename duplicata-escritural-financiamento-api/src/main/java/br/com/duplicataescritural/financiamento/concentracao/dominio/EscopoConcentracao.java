package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record EscopoConcentracao(UUID idConjunto, String identificadorUniverso, Instant referenciaEm) {
    public EscopoConcentracao {
        Objects.requireNonNull(idConjunto, "Identificador do conjunto obrigatório");
        Objects.requireNonNull(referenciaEm, "Instante de referência obrigatório");
        if (identificadorUniverso == null || identificadorUniverso.isBlank()) {
            throw new IllegalArgumentException("Identificador do universo obrigatório");
        }
    }
}
