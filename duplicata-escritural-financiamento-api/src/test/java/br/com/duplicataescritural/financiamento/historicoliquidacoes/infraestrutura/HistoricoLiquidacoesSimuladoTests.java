package br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura;

import java.math.BigDecimal;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Motivo;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COBERTURA_DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_SEM_MOVIMENTOS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HistoricoLiquidacoesSimuladoTests {
    private final HistoricoLiquidacoesSimulado historico = new HistoricoLiquidacoesSimulado();
    private final ValidadorPosicaoHistoricaLiquidacoes validador = new ValidadorPosicaoHistoricaLiquidacoes();

    @Test
    void reconstroiLiquidacoesParcialETotalDeSacadoresDistintos() {
        var posicao = historico.buscar(POSICAO_COMPLETA).orElseThrow();
        var resultado = validador.validar(posicao);

        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isTrue();
        assertThat(posicao.obrigacoesRecebidas().stream().map(ObrigacaoLiquidacao::referencia)
                .map(ObrigacaoLiquidacao.Referencia::cnpjSacador))
                .containsExactlyInAnyOrder("11222333000181", "11222333000262");
        assertThat(resultado.projecoes().values()).satisfiesExactlyInAnyOrder(projecao -> {
            assertThat(projecao.situacao()).isEqualTo(PARCIALMENTE_LIQUIDADA);
            assertThat(projecao.saldoPrincipal()).isEqualTo(new BigDecimal("60.00"));
        }, projecao -> {
            assertThat(projecao.situacao()).isEqualTo(LIQUIDADA);
            assertThat(projecao.saldoPrincipal()).isEqualTo(new BigDecimal("0.00"));
        });
    }

    @Test
    void reconciliaPosicaoAnteriorSemMovimentosParaAMesmaDuplicata() {
        var anterior = historico.buscar(POSICAO_SEM_MOVIMENTOS).orElseThrow();
        var posterior = historico.buscar(POSICAO_COMPLETA).orElseThrow();
        var obrigacao = anterior.obrigacoesRecebidas().getFirst();
        var resultado = validador.validar(anterior);

        assertThat(posterior.obrigacoesRecebidas()).contains(obrigacao);
        assertThat(anterior.cortes().efetividade()).isBefore(posterior.cortes().efetividade());
        assertThat(anterior.manifesto().obrigacoes().get(obrigacao.referencia())).isEmpty();
        assertThat(resultado.validaSemMovimentos()).isTrue();
        assertThat(resultado.posicao()).isSameAs(anterior);
        assertThat(resultado.posicao().manifesto().coberturaTemporal()).isPresent();
        assertThat(resultado.projecoes().values()).singleElement().satisfies(projecao -> {
            assertThat(projecao.situacao()).isEqualTo(EM_ABERTO);
            assertThat(projecao.principalAmortizadoLiquido()).isEqualTo(new BigDecimal("0.00"));
        });
    }

    @Test
    void preservaManifestoQuandoEntregaParcialOuDivergenteBloqueiaAPosicaoToda() {
        var completa = historico.buscar(POSICAO_COMPLETA).orElseThrow();
        var incompleta = historico.buscar(POSICAO_INCOMPLETA).orElseThrow();
        var inconsistente = historico.buscar(POSICAO_INCONSISTENTE).orElseThrow();

        assertThat(incompleta.manifesto()).isSameAs(completa.manifesto());
        assertThat(inconsistente.manifesto()).isSameAs(completa.manifesto());
        assertThat(incompleta.eventosRecebidos()).hasSize(1);
        assertThat(inconsistente.eventosRecebidos()).hasSize(3);
        var resultadoIncompleto = validador.validar(incompleta);
        var resultadoInconsistente = validador.validar(inconsistente);
        assertThat(resultadoIncompleto.estado()).isEqualTo(Estado.INCOMPLETA);
        assertThat(resultadoIncompleto.motivos()).containsExactly(Motivo.EVENTO_ESPERADO_AUSENTE);
        assertThat(resultadoIncompleto.projecoes()).isEmpty();
        assertThat(resultadoInconsistente.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultadoInconsistente.motivos()).containsExactly(Motivo.CONFLITO_DE_IDEMPOTENCIA);
        assertThat(resultadoInconsistente.projecoes()).isEmpty();
    }

    @Test
    void mantemCoberturaDesconhecidaMesmoQuandoEventosConferem() {
        var posicao = historico.buscar(POSICAO_COBERTURA_DESCONHECIDA).orElseThrow();
        var resultado = validador.validar(posicao);

        assertThat(resultado.estado()).isEqualTo(Estado.COBERTURA_DESCONHECIDA);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isFalse();
        assertThat(resultado.motivos()).containsExactly(Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA,
                Motivo.COBERTURA_TEMPORAL_NAO_INFORMADA);
        assertThat(resultado.projecoes()).isEmpty();
    }

    @Test
    void preservaFixtureImutavelEConsultaRepetivel() {
        var posicao = historico.buscar(POSICAO_COMPLETA).orElseThrow();

        assertThatThrownBy(() -> posicao.eventosRecebidos().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(historico.buscar(POSICAO_COMPLETA)).containsSame(posicao);
        assertThat(new HistoricoLiquidacoesSimulado().buscar(POSICAO_COMPLETA)).contains(posicao);
        assertThat(historico.buscar(new UUID(0, 999))).isEmpty();
    }

    @Test
    void disponibilizaFonteSomenteNoPerfilLocal() {
        var contexto = new ApplicationContextRunner().withUserConfiguration(HistoricoLiquidacoesSimulado.class);

        contexto.run(ctx -> assertThat(ctx).doesNotHaveBean(HistoricoLiquidacoesSimulado.class));
        contexto.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .run(ctx -> assertThat(ctx).hasSingleBean(HistoricoLiquidacoesSimulado.class));
    }
}
