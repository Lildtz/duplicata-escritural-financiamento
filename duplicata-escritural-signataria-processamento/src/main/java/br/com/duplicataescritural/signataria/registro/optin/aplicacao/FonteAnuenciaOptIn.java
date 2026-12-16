package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.util.Optional;

import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;

public interface FonteAnuenciaOptIn {
    Optional<AnuenciaOptIn> buscar(Financiador financiador, Sacador sacador, String codigoAutorizacao);
}
