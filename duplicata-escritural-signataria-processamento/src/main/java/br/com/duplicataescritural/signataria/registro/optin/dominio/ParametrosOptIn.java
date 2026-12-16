package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.Instant;
import java.util.Objects;

public record ParametrosOptIn(Abrangencia abrangencia, Instant inicioVigencia, Instant fimVigencia) {
    public enum Abrangencia { AGENDA_ATIVA, AGENDA_HISTORICA }

    public ParametrosOptIn {
        Objects.requireNonNull(abrangencia, "Abrangência obrigatória");
        Objects.requireNonNull(inicioVigencia, "Início de vigência obrigatório");
        Objects.requireNonNull(fimVigencia, "Fim de vigência obrigatório");
        if (!inicioVigencia.isBefore(fimVigencia)) {
            throw new IllegalArgumentException("Fim da vigência deve ser posterior ao início");
        }
    }

    public boolean vigenteEm(Instant instante) {
        return !instante.isBefore(inicioVigencia) && instante.isBefore(fimVigencia);
    }
}
