package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut;

public interface FonteImpedimentoOptOut {
    Optional<Evidencia> avaliar(Financiador financiador, String raizCnpjSacador, Instant referenciaEm);

    record Evidencia(ImpedimentoOptOut impedimento, String origem) {
        public Evidencia {
            Objects.requireNonNull(impedimento, "Impedimento obrigatório");
            if (origem == null || origem.isBlank()) {
                throw new IllegalArgumentException("Origem da evidência obrigatória");
            }
        }
    }
}
