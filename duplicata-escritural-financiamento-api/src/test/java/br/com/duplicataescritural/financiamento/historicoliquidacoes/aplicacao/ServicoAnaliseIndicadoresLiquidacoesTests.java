package br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Calculada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Indeterminada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.ReferenciaAnalise;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.SemBase;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.AmortizacaoPorSacador;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.JanelaVencimentos;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.PontualidadePorSacado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.EventoEsperado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.ManifestoCobertura;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Motivo;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.ConfiguracaoAnaliseIndicadoresLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COBERTURA_DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCONSISTENTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ServicoAnaliseIndicadoresLiquidacoesTests {
    private final HistoricoLiquidacoesSimulado historico = new HistoricoLiquidacoesSimulado();
    private final ServicoAnaliseIndicadoresLiquidacoes servico = new ServicoAnaliseIndicadoresLiquidacoes(historico::buscar);
    private final PosicaoHistoricaLiquidacoes completa = historico.buscar(POSICAO_COMPLETA).orElseThrow();
    private final JanelaVencimentos janela = new JanelaVencimentos(completa.cortes().efetividade(),
            completa.cortes().efetividade());

    @Test
    void calculaPosicaoSimuladaEPreservaReferenciaVersaoCortesEJanela() {
        var resultado = servico.analisar(POSICAO_COMPLETA, janela, completa.cortes()).orElseThrow();

        assertThat(resultado).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.referencia()).isEqualTo(referencia(completa, janela));
            assertThat(calculada.indicadores().porSacador()).extracting(AmortizacaoPorSacador::percentual)
                    .containsExactly(new BigDecimal("40.00"), new BigDecimal("100.00"));
            assertThat(calculada.indicadores().porSacado()).containsExactly(
                    new PontualidadePorSacado("12ABC34501DE35", 2, 1, 1, new BigDecimal("50.00")));
        });
    }

    @Test
    void devolveSemBaseParaJanelaSemObrigacoesMesmoComPosicaoValida() {
        var anterior = janela.inicio().minusDays(1);
        var semVencimentos = new JanelaVencimentos(anterior, anterior);

        assertThat(servico.analisar(POSICAO_COMPLETA, semVencimentos, completa.cortes()))
                .contains(new SemBase(referencia(completa, semVencimentos)));
    }

    @Test
    void devolvePercentuaisZeroQuandoHaObrigacoesSemNenhumaQuitacao() {
        var semMovimentos = completa.obrigacoesRecebidas().stream().collect(Collectors.toMap(
                ObrigacaoLiquidacao::referencia, obrigacao -> Map.<Chave, EventoEsperado>of()));
        var posicao = new PosicaoHistoricaLiquidacoes(POSICAO_COMPLETA, completa.origem(), "2", completa.cortes(),
                completa.completudeDeclarada(), new ManifestoCobertura(semMovimentos, completa.manifesto().coberturaTemporal()),
                completa.obrigacoesRecebidas(), List.of());
        var servicoSemMovimentos = new ServicoAnaliseIndicadoresLiquidacoes(id -> Optional.of(posicao));

        var resultado = servicoSemMovimentos.analisar(POSICAO_COMPLETA, janela, posicao.cortes()).orElseThrow();

        assertThat(resultado).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.referencia().versao()).isEqualTo("2");
            assertThat(calculada.indicadores().porSacador()).extracting(AmortizacaoPorSacador::percentual)
                    .containsExactly(new BigDecimal("0.00"), new BigDecimal("0.00"));
            assertThat(calculada.indicadores().porSacado()).containsExactly(
                    new PontualidadePorSacado("12ABC34501DE35", 2, 0, 2, new BigDecimal("0.00")));
        });
    }

    @ParameterizedTest
    @MethodSource("posicoesBloqueadas")
    void bloqueiaIntegralmentePosicaoInvalidaComMotivosEReferencia(UUID id, Estado estado, List<Motivo> motivos) {
        var posicao = historico.buscar(id).orElseThrow();
        var resultado = servico.analisar(id, janela, posicao.cortes()).orElseThrow();

        assertThat(resultado).isEqualTo(new Indeterminada(referencia(posicao, janela), estado, motivos));
    }

    private static Stream<Arguments> posicoesBloqueadas() {
        return Stream.of(
                Arguments.of(POSICAO_INCOMPLETA, Estado.INCOMPLETA, List.of(Motivo.EVENTO_ESPERADO_AUSENTE)),
                Arguments.of(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE, List.of(Motivo.CONFLITO_DE_IDEMPOTENCIA)),
                Arguments.of(POSICAO_COBERTURA_DESCONHECIDA, Estado.COBERTURA_DESCONHECIDA,
                        List.of(Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA, Motivo.COBERTURA_TEMPORAL_NAO_INFORMADA)));
    }

    @Test
    void rejeitaJanelaInvertida() {
        var inicio = janela.inicio().plusDays(1);

        assertThatIllegalArgumentException().isThrownBy(() -> new JanelaVencimentos(inicio, janela.fim()))
                .withMessageContaining("invertida");
    }

    @Test
    void rejeitaFimDaJanelaPosteriorAoCorteEfetivo() {
        var foraDoCorte = new JanelaVencimentos(janela.inicio(), janela.fim().plusDays(1));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> servico.analisar(POSICAO_COMPLETA, foraDoCorte, completa.cortes()))
                .withMessageContaining("posterior ao corte efetivo");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejeitaMisturaDeCortesDaConsultaComOsDaPosicao(boolean alteraEfetividade) {
        var cortes = completa.cortes();
        var divergentes = alteraEfetividade
                ? new Cortes(cortes.efetividade().plusDays(1), cortes.conhecimento())
                : new Cortes(cortes.efetividade(), cortes.conhecimento().plusNanos(1));

        assertThatIllegalArgumentException().isThrownBy(() -> servico.analisar(POSICAO_COMPLETA, janela, divergentes))
                .withMessageContaining("diferentes dos cortes da posição histórica");
    }

    @Test
    void devolveAusenciaQuandoPosicaoNaoFoiEncontrada() {
        assertThat(servico.analisar(new UUID(0, 999), janela, completa.cortes())).isEmpty();
    }

    @Test
    void rejeitaPosicaoRetornadaParaUuidDiferenteDoSolicitado() {
        var servicoComFonteDivergente = new ServicoAnaliseIndicadoresLiquidacoes(id -> {
            assertThat(id).isEqualTo(POSICAO_INCOMPLETA);
            return Optional.of(completa);
        });

        assertThatIllegalStateException()
                .isThrownBy(() -> servicoComFonteDivergente.analisar(POSICAO_INCOMPLETA, janela, completa.cortes()))
                .withMessage("Histórico retornou posição com identificador divergente");
    }

    @Test
    void disponibilizaComposicaoSomenteNoPerfilLocal() {
        var contexto = new ApplicationContextRunner()
                .withUserConfiguration(ConfiguracaoAnaliseIndicadoresLiquidacoes.class, HistoricoLiquidacoesSimulado.class);

        contexto.run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ServicoAnaliseIndicadoresLiquidacoes.class));
        contexto.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local")).run(ctx -> {
            assertThat(ctx).hasSingleBean(ServicoAnaliseIndicadoresLiquidacoes.class);
            var servicoLocal = ctx.getBean(ServicoAnaliseIndicadoresLiquidacoes.class);
            assertThat(servicoLocal.analisar(POSICAO_COMPLETA, janela, completa.cortes()))
                    .isEqualTo(servico.analisar(POSICAO_COMPLETA, janela, completa.cortes()));
        });
    }

    private static ReferenciaAnalise referencia(PosicaoHistoricaLiquidacoes posicao, JanelaVencimentos janela) {
        return new ReferenciaAnalise(posicao.idPosicao(), posicao.origem(), posicao.versao(), posicao.cortes(), janela);
    }
}
