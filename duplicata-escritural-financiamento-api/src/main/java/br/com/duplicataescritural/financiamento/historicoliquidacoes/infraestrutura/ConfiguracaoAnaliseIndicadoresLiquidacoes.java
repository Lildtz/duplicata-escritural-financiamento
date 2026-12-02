package br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.ServicoAnaliseIndicadoresLiquidacoes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class ConfiguracaoAnaliseIndicadoresLiquidacoes {
    @Bean
    ServicoAnaliseIndicadoresLiquidacoes servicoAnaliseIndicadoresLiquidacoes(HistoricoLiquidacoesSimulado historico) {
        return new ServicoAnaliseIndicadoresLiquidacoes(historico::buscar);
    }
}
