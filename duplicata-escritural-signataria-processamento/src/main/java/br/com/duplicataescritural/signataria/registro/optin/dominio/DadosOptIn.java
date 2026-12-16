package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;

public record DadosOptIn(Financiador financiador, Sacador sacador, String codigoAutorizacao,
        LocalDate dataAutorizacao, ParametrosOptIn parametros) {

    public DadosOptIn {
        Objects.requireNonNull(financiador, "Financiador obrigatório");
        Objects.requireNonNull(sacador, "Sacador obrigatório");
        if (codigoAutorizacao == null || codigoAutorizacao.isBlank()) {
            throw new IllegalArgumentException("Código de autorização obrigatório");
        }
        Objects.requireNonNull(dataAutorizacao, "Data da autorização obrigatória");
        Objects.requireNonNull(parametros, "Parâmetros do Opt-in obrigatórios");
    }

    public record Financiador(UUID id, Cnpj documento) {
        public Financiador {
            Objects.requireNonNull(id, "Identidade interna do Financiador obrigatória");
            Objects.requireNonNull(documento, "Documento do Financiador obrigatório");
        }
    }

    public record Sacador(UUID id, Cnpj cnpj) {
        public Sacador {
            Objects.requireNonNull(id, "Identidade interna do Sacador obrigatória");
            Objects.requireNonNull(cnpj, "CNPJ do Sacador obrigatório");
        }
    }
}
