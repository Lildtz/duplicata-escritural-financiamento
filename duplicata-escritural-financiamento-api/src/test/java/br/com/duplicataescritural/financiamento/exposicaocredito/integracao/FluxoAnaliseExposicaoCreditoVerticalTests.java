package br.com.duplicataescritural.financiamento.exposicaocredito.integracao;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Calculada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Indeterminada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.MotivoSemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.SemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.ServicoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoSacado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Motivo;
import br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.ConfiguracaoAnaliseExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado;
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

import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_ALOCACAO_AUSENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_AMORTIZADA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_COBERTURA_DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_OPERACAO_AUSENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_SEM_OPERACOES;
import static org.assertj.core.api.Assertions.assertThat;

class FluxoAnaliseExposicaoCreditoVerticalTests {
    private static final Instant INSTANTE = Instant.parse("2030-01-15T12:00:00Z");

    private static ConfigurableApplicationContext contexto;
    private static ServicoAnaliseExposicaoCredito servico;

    @BeforeAll
    static void iniciarBancoDup() {
        String credencialDeTeste = UUID.randomUUID().toString() + UUID.randomUUID();
        var propriedades = Map.<String, Object>of(
                "financiamento.signataria.token", credencialDeTeste,
                "financiamento.signataria.url-base", "http://127.0.0.1:1");
        contexto = new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE)
                .initializers(ctx -> ctx.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("vertical-exposicao-credito", propriedades)))
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR")
                .run("--spring.profiles.active=local", "--management.tracing.sampling.probability=0.0");
        servico = contexto.getBean(ServicoAnaliseExposicaoCredito.class);
    }

    @AfterAll
    static void encerrarBancoDup() {
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void calculaExposicaoDaPosicaoCompletaComOsBeansDoBancoDup() {
        assertThat(contexto.getBeansOfType(ConfiguracaoAnaliseExposicaoCredito.class)).hasSize(1);
        assertThat(contexto.getBeansOfType(HistoricoExposicaoCreditoSimulado.class)).hasSize(1);
        assertThat(contexto.getBeansOfType(ValidadorPosicaoHistoricaExposicao.class)).hasSize(1);
        assertThat(contexto.getBeansOfType(AnalisadorExposicaoCredito.class)).hasSize(1);
        assertThat(contexto.getBeansOfType(ServicoAnaliseExposicaoCredito.class)).hasSize(1);

        var referencia = referencia(POSICAO_COMPLETA);
        assertThat(servico.analisar(POSICAO_COMPLETA).orElseThrow()).isInstanceOfSatisfying(Calculada.class, resultado -> {
            assertThat(resultado.referencia()).isEqualTo(referencia);
            assertThat(resultado.quantidadeOperacoes()).isEqualTo(2);
            assertThat(resultado.exposicao().escopo()).isEqualTo(referencia.escopo());
            assertThat(resultado.exposicao().exposicaoTotal()).isEqualTo(new BigDecimal("60.00"));
            assertThat(resultado.exposicao().grupos()).containsExactly(
                    new ExposicaoSacado("12ABC34502DE06", new BigDecimal("35.00"), new BigDecimal("58.33")),
                    new ExposicaoSacado("12ABC34501DE35", new BigDecimal("25.00"), new BigDecimal("41.67")));
        });
    }

    @ParameterizedTest
    @MethodSource("posicoesSemBase")
    void distingueMotivosDeExposicaoZeroEmPosicoesCompletas(UUID id, MotivoSemBase motivo) {
        assertThat(servico.analisar(id).orElseThrow()).isInstanceOfSatisfying(SemBase.class, resultado -> {
            assertThat(resultado.referencia()).isEqualTo(referencia(id));
            assertThat(resultado.motivo()).isEqualTo(motivo);
            assertThat(resultado.exposicaoTotal()).isEqualTo(new BigDecimal("0.00"));
        });
    }

    static Stream<Arguments> posicoesSemBase() {
        return Stream.of(
                Arguments.of(POSICAO_SEM_OPERACOES, MotivoSemBase.SEM_OPERACOES),
                Arguments.of(POSICAO_AMORTIZADA, MotivoSemBase.SEM_SALDO_DE_PRINCIPAL));
    }

    @ParameterizedTest
    @MethodSource("posicoesRejeitadas")
    void preservaDiagnosticoDaPosicaoRejeitadaSemResultadoFinanceiro(UUID id, Estado estado, Motivo motivo) {
        assertThat(servico.analisar(id)).contains(new Indeterminada(referencia(id), CompletudeDeclarada.COMPLETA,
                estado, false, List.of(motivo)));
    }

    static Stream<Arguments> posicoesRejeitadas() {
        return Stream.of(
                Arguments.of(POSICAO_OPERACAO_AUSENTE, Estado.INCOMPLETA, Motivo.OPERACAO_ESPERADA_AUSENTE),
                Arguments.of(POSICAO_ALOCACAO_AUSENTE, Estado.INCOMPLETA, Motivo.ALOCACAO_ESPERADA_AUSENTE),
                Arguments.of(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE, Motivo.OPERACAO_REPETIDA),
                Arguments.of(POSICAO_COBERTURA_DESCONHECIDA, Estado.COBERTURA_DESCONHECIDA, Motivo.MANIFESTO_AUSENTE));
    }

    @Test
    void retornaAusenciaParaPosicaoInexistente() {
        assertThat(servico.analisar(new UUID(0, 999))).isEmpty();
    }

    private static ReferenciaPosicao referencia(UUID id) {
        return new ReferenciaPosicao(new Escopo(id, "CARTEIRA_SIMULADA", INSTANTE), "BANCO_DUP_SIMULADO", "1");
    }
}
