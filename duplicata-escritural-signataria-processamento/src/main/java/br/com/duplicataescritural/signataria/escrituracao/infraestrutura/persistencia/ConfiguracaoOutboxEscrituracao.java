package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConfiguracaoProcessamento;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
public class ConfiguracaoOutboxEscrituracao {
    public static final String PILOTO = "signataria.escrituracao.kafka.habilitado";

    @Bean
    OutboxEscrituracao outboxEscrituracao(JdbcClient jdbc, FonteTempoOperacional tempo,
            ConfiguracaoProcessamento processamento, Environment ambiente) {
        boolean habilitada = ambiente.acceptsProfiles(Profiles.of("local"))
                && "true".equalsIgnoreCase(ambiente.getProperty(PILOTO));
        if (habilitada && !processamento.habilitado()) {
            throw new IllegalStateException("O piloto Kafka exige a recuperação PostgreSQL da Escrituração ativa");
        }
        return new OutboxEscrituracao(jdbc, tempo, habilitada);
    }
}
