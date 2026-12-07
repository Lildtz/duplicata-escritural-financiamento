package br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura;

import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.ServicoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoAnaliseExposicaoCredito {
    @Bean
    ValidadorPosicaoHistoricaExposicao validadorPosicaoHistoricaExposicao() {
        return new ValidadorPosicaoHistoricaExposicao();
    }

    @Bean
    AnalisadorExposicaoCredito analisadorExposicaoCredito() {
        return new AnalisadorExposicaoCredito();
    }

    @Bean
    ServicoAnaliseExposicaoCredito servicoAnaliseExposicaoCredito(HistoricoExposicaoCreditoSimulado historico,
            ValidadorPosicaoHistoricaExposicao validador, AnalisadorExposicaoCredito analisador) {
        return new ServicoAnaliseExposicaoCredito(historico::buscar, validador, analisador);
    }
}
