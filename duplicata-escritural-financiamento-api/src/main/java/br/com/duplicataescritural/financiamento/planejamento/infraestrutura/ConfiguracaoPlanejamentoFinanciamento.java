package br.com.duplicataescritural.financiamento.planejamento.infraestrutura;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoPlanejamentoFinanciamento {
    @Bean
    ServicoPlanejamentoFinanciamento servicoPlanejamentoFinanciamento(ServicoJornadaRde jornada,
            ServicoSelecaoNominalRde selecao) {
        return new ServicoPlanejamentoFinanciamento(jornada, selecao);
    }
}
