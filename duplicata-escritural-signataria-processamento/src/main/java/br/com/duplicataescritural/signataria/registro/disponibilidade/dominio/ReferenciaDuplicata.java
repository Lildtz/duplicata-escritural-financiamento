package br.com.duplicataescritural.signataria.registro.disponibilidade.dominio;

import java.util.Objects;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;

public record ReferenciaDuplicata(String origemEscrituracao, UUID duplicataId, UUID sacadorId, Cnpj cnpjSacador) {
    public ReferenciaDuplicata {
        if (origemEscrituracao == null || origemEscrituracao.isBlank()) {
            throw new IllegalArgumentException("Origem de Escrituração obrigatória");
        }
        Objects.requireNonNull(duplicataId, "UUID da duplicata obrigatório");
        Objects.requireNonNull(sacadorId, "UUID do Sacador obrigatório");
        Objects.requireNonNull(cnpjSacador, "CNPJ do Sacador obrigatório");
    }
}
