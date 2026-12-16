package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("signataria.opt-in.processamento")
public record PoliticaProcessamentoOptIn(@DefaultValue("1s") Duration polling, @DefaultValue("3") int maximoTentativas,
        @DefaultValue("5s") Duration esperaSegundaTentativa, @DefaultValue("30s") Duration esperaTerceiraTentativa,
        @DefaultValue("60s") Duration duracaoReserva, @DefaultValue("10s") Duration timeoutExecucao) {

    public PoliticaProcessamentoOptIn {
        if (polling == null || polling.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("Intervalo de polling de Opt-in deve ter ao menos um milissegundo");
        }
        if (maximoTentativas < 1 || maximoTentativas > 3) {
            throw new IllegalArgumentException("Máximo de tentativas de Opt-in deve estar entre 1 e 3");
        }
        for (var intervalo : new Duration[]{esperaSegundaTentativa, esperaTerceiraTentativa, duracaoReserva, timeoutExecucao}) {
            if (intervalo == null || intervalo.isZero() || intervalo.isNegative() || intervalo.getNano() % 1_000 != 0) {
                throw new IllegalArgumentException("Intervalos de Opt-in devem ser positivos e representáveis em microssegundos");
            }
        }
        if (timeoutExecucao.getNano() != 0 || timeoutExecucao.getSeconds() > Integer.MAX_VALUE
                || duracaoReserva.compareTo(timeoutExecucao) <= 0) {
            throw new IllegalArgumentException("Timeout de Opt-in exige segundos inteiros e deve ser menor que a reserva");
        }
    }

    public Duration esperaApos(int tentativa) {
        return tentativa == 1 ? esperaSegundaTentativa : esperaTerceiraTentativa;
    }
}
