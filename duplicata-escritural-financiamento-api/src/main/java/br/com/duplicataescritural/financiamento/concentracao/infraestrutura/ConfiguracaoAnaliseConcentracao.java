package br.com.duplicataescritural.financiamento.concentracao.infraestrutura;

import br.com.duplicataescritural.financiamento.concentracao.aplicacao.ServicoAnaliseConcentracao;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica;
import br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoAnaliseConcentracao {
    @Bean
    ServicoAnaliseConcentracao servicoAnaliseConcentracao(MotorElegibilidade elegibilidade) {
        return new ServicoAnaliseConcentracao(new HistoricoAgendasSimulado()::buscar, new ValidadorPosicaoHistorica(),
                elegibilidade, new AnalisadorConcentracaoSacado());
    }
}
