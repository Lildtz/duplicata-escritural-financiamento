package br.com.duplicataescritural.financiamento.historicoliquidacoes.integracao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.ServicoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.ConfiguracaoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Calculada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Indeterminada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.ReferenciaAnalise;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.SemBase;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.ServicoAnaliseIndicadoresLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.AmortizacaoPorSacador;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.JanelaVencimentos;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.PontualidadePorSacado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Motivo;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.ConfiguracaoAnaliseIndicadoresLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COBERTURA_DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura.HistoricoLiquidacoesSimulado.POSICAO_SEM_MOVIMENTOS;
import static org.assertj.core.api.Assertions.assertThat;

class FluxoHistoricoLiquidacoesVerticalTests {
    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final String VERSAO = "1";
    private static final LocalDate VENCIMENTO = LocalDate.of(2030, 1, 10);
    private static final Cortes CORTES = new Cortes(VENCIMENTO, Instant.parse("2030-01-12T12:00:00Z"));
    private static final JanelaVencimentos JANELA = new JanelaVencimentos(VENCIMENTO, VENCIMENTO);

    private static ConfigurableApplicationContext contexto;
    private static HistoricoLiquidacoesSimulado historico;
    private static ServicoAnaliseIndicadoresLiquidacoes servico;

    @BeforeAll
    static void iniciarBancoDup() {
        String credencialDeTeste = UUID.randomUUID().toString() + UUID.randomUUID();
        contexto = iniciar("local", Map.of("financiamento.signataria.token", credencialDeTeste,
                "financiamento.signataria.url-base", "http://127.0.0.1:1"));
        historico = contexto.getBean(HistoricoLiquidacoesSimulado.class);
        servico = contexto.getBean(ServicoAnaliseIndicadoresLiquidacoes.class);
    }

    @AfterAll
    static void encerrarBancoDup() {
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void calculaIndicadoresDaPosicaoCompletaUsandoOsBeansDoBancoDup() {
        assertThat(contexto.getBeansOfType(ConfiguracaoAnaliseIndicadoresLiquidacoes.class)).hasSize(1);
        assertThat(historico.buscar(POSICAO_COMPLETA)).hasValueSatisfying(posicao -> {
            assertThat(posicao.idPosicao()).isEqualTo(POSICAO_COMPLETA);
            assertThat(posicao.versao()).isEqualTo(VERSAO);
            assertThat(posicao.cortes()).isEqualTo(CORTES);
        });

        var analise = servico.analisar(POSICAO_COMPLETA, JANELA, CORTES).orElseThrow();

        assertThat(analise).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.referencia()).isEqualTo(
                    new ReferenciaAnalise(POSICAO_COMPLETA, ORIGEM, VERSAO, CORTES, JANELA));
            assertThat(calculada.indicadores().porSacador()).containsExactly(
                    new AmortizacaoPorSacador("11222333000181", 1,
                            new BigDecimal("100.00"), new BigDecimal("40.00"), new BigDecimal("40.00")),
                    new AmortizacaoPorSacador("11222333000262", 1,
                            new BigDecimal("200.00"), new BigDecimal("200.00"), new BigDecimal("100.00")));
            assertThat(calculada.indicadores().porSacado()).containsExactly(
                    new PontualidadePorSacado("12ABC34501DE35", 2, 1, 1, new BigDecimal("50.00")));
        });
        assertThat(servico.analisar(POSICAO_COMPLETA, JANELA, CORTES)).contains(analise);
    }

    @Test
    void devolveSemBaseQuandoPosicaoCompletaSemMovimentosAntecedeVencimento() {
        var posicao = historico.buscar(POSICAO_SEM_MOVIMENTOS).orElseThrow();
        var cortes = posicao.cortes();
        var janela = new JanelaVencimentos(cortes.efetividade(), cortes.efetividade());
        assertThat(posicao.obrigacoesRecebidas()).singleElement()
                .satisfies(obrigacao -> assertThat(obrigacao.vencimento()).isAfter(cortes.efetividade()));

        var analise = servico.analisar(POSICAO_SEM_MOVIMENTOS, janela, cortes);

        assertThat(analise).contains(new SemBase(
                new ReferenciaAnalise(POSICAO_SEM_MOVIMENTOS, ORIGEM, VERSAO, cortes, janela)));
    }

    @ParameterizedTest
    @MethodSource("posicoesBloqueadas")
    void bloqueiaPosicaoSemExporIndicadoresFinanceiros(UUID id, Estado estado, List<Motivo> motivos) {
        var analise = servico.analisar(id, JANELA, CORTES).orElseThrow();

        assertThat(analise).isEqualTo(new Indeterminada(
                new ReferenciaAnalise(id, ORIGEM, VERSAO, CORTES, JANELA), estado, motivos));
    }

    private static Stream<Arguments> posicoesBloqueadas() {
        return Stream.of(
                Arguments.of(POSICAO_INCOMPLETA, Estado.INCOMPLETA, List.of(Motivo.EVENTO_ESPERADO_AUSENTE)),
                Arguments.of(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE, List.of(Motivo.CONFLITO_DE_IDEMPOTENCIA)),
                Arguments.of(POSICAO_COBERTURA_DESCONHECIDA, Estado.COBERTURA_DESCONHECIDA,
                        List.of(Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA, Motivo.COBERTURA_TEMPORAL_NAO_INFORMADA)));
    }

    @Test
    void naoDisponibilizaComponentesDasAnalisesHistoricasForaDoPerfilLocal() {
        try (var semPerfilLocal = iniciar("teste-sem-integracao", Map.of())) {
            assertThat(semPerfilLocal.getBeansOfType(HistoricoLiquidacoesSimulado.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(ConfiguracaoAnaliseIndicadoresLiquidacoes.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(ServicoAnaliseIndicadoresLiquidacoes.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(HistoricoExposicaoCreditoSimulado.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(ConfiguracaoAnaliseExposicaoCredito.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(ValidadorPosicaoHistoricaExposicao.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(AnalisadorExposicaoCredito.class)).isEmpty();
            assertThat(semPerfilLocal.getBeansOfType(ServicoAnaliseExposicaoCredito.class)).isEmpty();
        }
    }

    private static ConfigurableApplicationContext iniciar(String perfil, Map<String, Object> propriedades) {
        return new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE)
                .initializers(ctx -> ctx.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("vertical-historico-liquidacoes", propriedades)))
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR")
                .run("--spring.profiles.active=" + perfil, "--management.tracing.sampling.probability=0.0");
    }
}
