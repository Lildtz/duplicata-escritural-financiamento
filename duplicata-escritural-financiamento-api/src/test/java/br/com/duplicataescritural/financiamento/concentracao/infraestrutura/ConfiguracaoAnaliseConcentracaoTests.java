package br.com.duplicataescritural.financiamento.concentracao.infraestrutura;

import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Calculada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.ServicoAnaliseConcentracao;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ConfiguracaoAnaliseConcentracaoTests {
    private final ApplicationContextRunner contexto =
            new ApplicationContextRunner().withUserConfiguration(ConfiguracaoAnaliseConcentracao.class);

    @Test
    void disponibilizaServicoNoPerfilLocalComMotorExistente() {
        contexto.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .withBean(MotorElegibilidade.class, MotorElegibilidade::new)
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(ServicoAnaliseConcentracao.class);
                    assertThat(ctx.getBean(ServicoAnaliseConcentracao.class)
                            .analisar(HistoricoAgendasSimulado.POSICAO_VAZIA).orElseThrow())
                            .isInstanceOf(Calculada.class);
                });
    }

    @Test
    void naoExigeMotorNemDisponibilizaSimulacaoForaDoPerfilLocal() {
        contexto.run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ServicoAnaliseConcentracao.class));
    }
}
