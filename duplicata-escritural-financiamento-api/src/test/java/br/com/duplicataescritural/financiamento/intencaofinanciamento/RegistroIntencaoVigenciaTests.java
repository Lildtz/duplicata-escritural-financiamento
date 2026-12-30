package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RegistroIntencaoVigenciaTests {
    @Test
    void expiraNoInstanteLimite() {
        var revisao = new RevisaoIntencao();
        var limite = Instant.parse("2026-06-10T12:15:00Z");
        revisao.expiraEm = limite;
        assertThat(revisao.expiradaEm(limite.minus(1, ChronoUnit.MICROS))).isFalse();
        assertThat(revisao.expiradaEm(limite)).isTrue();
        assertThat(revisao.expiradaEm(limite.plus(1, ChronoUnit.MICROS))).isTrue();
    }
}
