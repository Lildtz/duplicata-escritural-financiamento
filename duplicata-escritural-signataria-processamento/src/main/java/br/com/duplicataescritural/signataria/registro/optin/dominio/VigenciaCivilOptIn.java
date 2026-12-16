package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

public final class VigenciaCivilOptIn {
    private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");

    private VigenciaCivilOptIn() { }

    public static Instant inicioDoDia(LocalDate dia) {
        return dia.atStartOfDay(ZONA).toInstant();
    }

    public static Instant fimExclusivo(LocalDate ultimoDia) {
        return inicioDoDia(ultimoDia.plusDays(1));
    }

    public static LocalDate dataInicial(Instant inicio) {
        return inicio.atZone(ZONA).toLocalDate();
    }

    public static LocalDate dataFinal(Instant fimExclusivo) {
        return dataInicial(fimExclusivo.minus(1, ChronoUnit.MICROS));
    }

    public static LimitesFim limitesDoFim(LocalDate ultimoDia) {
        return new LimitesFim(inicioDoDia(ultimoDia), fimExclusivo(ultimoDia));
    }

    public record LimitesFim(Instant inferiorExclusivo, Instant superiorInclusivo) { }
}
