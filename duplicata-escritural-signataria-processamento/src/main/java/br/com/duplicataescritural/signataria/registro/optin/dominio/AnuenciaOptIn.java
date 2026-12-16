package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.LocalDate;
import java.util.Objects;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;

// A aplicação deverá obter a evidência de uma fonte independente do informe.
public record AnuenciaOptIn(Financiador financiador, Sacador sacador, String codigoAutorizacao,
        LocalDate dataAutorizacao, ParametrosOptIn parametrosAutorizados) {
    public AnuenciaOptIn {
        Objects.requireNonNull(financiador, "Financiador da anuência obrigatório");
        Objects.requireNonNull(sacador, "Sacador da anuência obrigatório");
        if (codigoAutorizacao == null || codigoAutorizacao.isBlank()) {
            throw new IllegalArgumentException("Código de autorização obrigatório");
        }
        Objects.requireNonNull(dataAutorizacao, "Data da anuência obrigatória");
        Objects.requireNonNull(parametrosAutorizados, "Parâmetros da anuência obrigatórios");
    }

    public boolean correspondeA(DadosOptIn informe) {
        return financiador.equals(informe.financiador()) && sacador.equals(informe.sacador())
                && codigoAutorizacao.equals(informe.codigoAutorizacao()) && dataAutorizacao.equals(informe.dataAutorizacao())
                && parametrosAutorizados.equals(informe.parametros());
    }
}
