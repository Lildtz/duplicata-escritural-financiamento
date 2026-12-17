package br.com.duplicataescritural.financiamento.simulacao.infraestrutura;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoSimulacaoDescontoRde {
    @Bean
    ServicoSimulacaoDescontoRde servicoSimulacaoDescontoRde(ServicoJornadaRde jornada, ServicoSelecaoNominalRde selecao) {
        return new ServicoSimulacaoDescontoRde(jornada, selecao, new MotorSimulacaoDescontoDuplicatas());
    }
}
