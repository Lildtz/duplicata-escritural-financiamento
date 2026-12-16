package br.com.duplicataescritural.signataria.seguranca;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;

public record FinanciadorAutenticado(UUID id, Optional<Cnpj> documento) implements ParticipanteAutenticado {
    public FinanciadorAutenticado(UUID id) {
        this(id, Optional.empty());
    }

    public FinanciadorAutenticado {
        Objects.requireNonNull(id);
        Objects.requireNonNull(documento);
    }

    @Override
    public String toString() {
        return "FinanciadorAutenticado[id=" + id + "]";
    }
}
