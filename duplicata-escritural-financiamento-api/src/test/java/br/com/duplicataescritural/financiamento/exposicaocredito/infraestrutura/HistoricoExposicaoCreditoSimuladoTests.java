package br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura;

import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Motivo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_ALOCACAO_AUSENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_AMORTIZADA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_COBERTURA_DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_OPERACAO_AUSENTE;
import static br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado.POSICAO_SEM_OPERACOES;
import static org.assertj.core.api.Assertions.assertThat;

class HistoricoExposicaoCreditoSimuladoTests {
    private final HistoricoExposicaoCreditoSimulado historico = new HistoricoExposicaoCreditoSimulado();
    private final ValidadorPosicaoHistoricaExposicao validador = new ValidadorPosicaoHistoricaExposicao();

    @ParameterizedTest
    @MethodSource("posicoesCompletas")
    void disponibilizaPosicoesCompletasComOuSemExposicao(UUID id, int quantidadeOperacoes, String saldo) {
        var posicao = historico.buscar(id).orElseThrow();
        var validacao = validador.validar(posicao);
        var conjunto = validacao.conjuntoValidado().orElseThrow();

        assertThat(conjunto.escopo().idPosicao()).isEqualTo(id);
        assertThat(posicao.referencia().origem()).isEqualTo("BANCO_DUP_SIMULADO");
        assertThat(validacao.estado()).isEqualTo(Estado.COMPLETA);
        assertThat(conjunto.operacoes()).hasSize(quantidadeOperacoes);
        assertThat(new AnalisadorExposicaoCredito().analisar(conjunto).exposicaoTotal()).isEqualByComparingTo(saldo);
    }

    static Stream<Arguments> posicoesCompletas() {
        return Stream.of(
                Arguments.of(POSICAO_COMPLETA, 2, "60.00"),
                Arguments.of(POSICAO_SEM_OPERACOES, 0, "0.00"),
                Arguments.of(POSICAO_AMORTIZADA, 1, "0.00"));
    }

    @ParameterizedTest
    @MethodSource("posicoesRejeitadas")
    void mantemEvidenciaIndependenteDasOperacoesRecebidas(UUID id, Estado estado, Motivo motivo) {
        var posicao = historico.buscar(id).orElseThrow();
        var validacao = validador.validar(posicao);

        assertThat(posicao.referencia().escopo().idPosicao()).isEqualTo(id);
        assertThat(validacao.estado()).isEqualTo(estado);
        assertThat(validacao.motivos()).containsExactly(motivo);
        assertThat(validacao.conjuntoValidado()).isEmpty();
    }

    static Stream<Arguments> posicoesRejeitadas() {
        return Stream.of(
                Arguments.of(POSICAO_OPERACAO_AUSENTE, Estado.INCOMPLETA, Motivo.OPERACAO_ESPERADA_AUSENTE),
                Arguments.of(POSICAO_ALOCACAO_AUSENTE, Estado.INCOMPLETA, Motivo.ALOCACAO_ESPERADA_AUSENTE),
                Arguments.of(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE, Motivo.OPERACAO_REPETIDA),
                Arguments.of(POSICAO_COBERTURA_DESCONHECIDA, Estado.COBERTURA_DESCONHECIDA, Motivo.MANIFESTO_AUSENTE));
    }

    @Test
    void retornaAusenciaParaUuidInexistente() {
        assertThat(historico.buscar(new UUID(0, 999))).isEmpty();
    }
}
