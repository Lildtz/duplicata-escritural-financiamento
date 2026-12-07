package br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura;

import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Calculada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.ServicoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_COMPLETA;
import static org.assertj.core.api.Assertions.assertThat;

class ConfiguracaoAnaliseExposicaoCreditoTests {
    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracaoAnaliseExposicaoCredito.class, HistoricoExposicaoCreditoSimulado.class);

    @Test
    void disponibilizaServicoComOsComponentesDaCapacidadeNoPerfilLocal() {
        contexto.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(HistoricoExposicaoCreditoSimulado.class)
                            .hasSingleBean(ValidadorPosicaoHistoricaExposicao.class)
                            .hasSingleBean(AnalisadorExposicaoCredito.class)
                            .hasSingleBean(ServicoAnaliseExposicaoCredito.class);
                    var servico = ctx.getBean(ServicoAnaliseExposicaoCredito.class);
                    assertThat(servico.analisar(POSICAO_COMPLETA).orElseThrow()).isInstanceOf(Calculada.class);
                });
    }

    @Test
    void restringeOsComponentesAoPerfilLocal() {
        contexto.run(ctx -> assertThat(ctx).hasNotFailed()
                .doesNotHaveBean(HistoricoExposicaoCreditoSimulado.class)
                .doesNotHaveBean(ValidadorPosicaoHistoricaExposicao.class)
                .doesNotHaveBean(AnalisadorExposicaoCredito.class)
                .doesNotHaveBean(ServicoAnaliseExposicaoCredito.class));
    }
}
