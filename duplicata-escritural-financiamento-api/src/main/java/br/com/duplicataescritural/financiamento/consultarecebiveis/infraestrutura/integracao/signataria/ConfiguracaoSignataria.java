package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import java.net.http.HttpClient;
import java.time.Clock;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import io.micrometer.common.KeyValues;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@Profile("local")
@EnableConfigurationProperties(ConexaoSignataria.class)
public class ConfiguracaoSignataria {
    @Bean
    RestClient clienteSignataria(ConexaoSignataria conexao, RestClient.Builder builder) {
        var http = HttpClient.newBuilder().connectTimeout(conexao.timeoutConexao())
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(conexao.timeoutLeitura());
        return builder.baseUrl(conexao.urlBase().toString()).requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + conexao.token())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE).build();
    }

    @Bean
    GatewayRegistradora gatewayRegistradora(@Qualifier("clienteSignataria") RestClient cliente) {
        return new GatewayRegistradoraHttp(cliente);
    }

    @Bean
    GatewayRde gatewayRde(@Qualifier("clienteSignataria") RestClient cliente) {
        var clienteRde = cliente.mutate().observationConvention(new DefaultClientRequestObservationConvention() {
            @Override
            public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext contexto) {
                // A URL expandida pode conter CNPJs e referências da fotografia.
                return KeyValues.empty();
            }
        }).build();
        return new GatewayRdeHttp(clienteRde);
    }

    @Bean
    ServicoJornadaRde servicoJornadaRde(GatewayRde gateway) {
        return new ServicoJornadaRde(gateway);
    }

    @Bean
    ServicoConsultaRecebiveis servicoConsultaRecebiveis(GatewayRegistradora registradora, ObservationRegistry observacoes) {
        return new ServicoConsultaRecebiveis(registradora, Clock.systemUTC(), observacoes);
    }
}
