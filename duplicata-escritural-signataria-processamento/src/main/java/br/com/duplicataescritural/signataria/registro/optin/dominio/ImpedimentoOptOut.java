package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.Instant;
import java.util.Objects;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;

public record ImpedimentoOptOut(Financiador financiador, String raizCnpjSacador, Instant referenciaEm,
        Situacao situacao) {

    public enum Situacao { AUSENCIA_COMPROVADA, IMPEDIMENTO_COMPROVADO, INDETERMINADA }

    public ImpedimentoOptOut {
        Objects.requireNonNull(financiador, "Financiador da evidência obrigatório");
        if (raizCnpjSacador == null || !raizCnpjSacador.matches("[A-Z0-9]{8}")) {
            throw new IllegalArgumentException("Raiz canônica do CNPJ do Sacador obrigatória");
        }
        Objects.requireNonNull(referenciaEm, "Instante de referência obrigatório");
        Objects.requireNonNull(situacao, "Situação de impedimento obrigatória");
    }

    boolean comprovaAusenciaPara(Financiador beneficiario, Sacador sacador, Instant efetivadoEm) {
        return situacao == Situacao.AUSENCIA_COMPROVADA
                && financiador.equals(beneficiario)
                && sacador.cnpj().valor().startsWith(raizCnpjSacador)
                && referenciaEm.equals(efetivadoEm);
    }
}
