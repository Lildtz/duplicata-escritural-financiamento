package br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Calculada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Indeterminada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.MotivoSemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.SemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoSacado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.OperacaoRecebida;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Motivo;
import br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura.HistoricoExposicaoCreditoSimulado;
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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServicoAnaliseExposicaoCreditoTests {
    private final HistoricoExposicaoCreditoSimulado historico = new HistoricoExposicaoCreditoSimulado();
    private final ValidadorPosicaoHistoricaExposicao validador = new ValidadorPosicaoHistoricaExposicao();
    private final AnalisadorExposicaoCredito analisador = new AnalisadorExposicaoCredito();
    private final ServicoAnaliseExposicaoCredito servico =
            new ServicoAnaliseExposicaoCredito(historico::buscar, validador, analisador);

    @Test
    void calculaExposicaoPositivaEPreservaReferenciaCompletaEValoresDoMotor() {
        var conjunto = validador.validar(historico.buscar(POSICAO_COMPLETA).orElseThrow())
                .conjuntoValidado().orElseThrow();
        var escopo = new Escopo(POSICAO_COMPLETA, "CARTEIRA_SIMULADA", Instant.parse("2030-01-15T12:00:00Z"));
        var referencia = new ReferenciaPosicao(escopo, "BANCO_DUP_SIMULADO", "1");

        var resultado = servico.analisar(POSICAO_COMPLETA).orElseThrow();

        assertThat(resultado).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.referencia()).isEqualTo(referencia);
            assertThat(calculada.quantidadeOperacoes()).isEqualTo(2);
            assertThat(calculada.exposicao()).isEqualTo(analisador.analisar(conjunto));
            assertThat(calculada.exposicao().exposicaoTotal()).isEqualTo(new BigDecimal("60.00"));
            assertThat(calculada.exposicao().grupos()).containsExactly(
                    new ExposicaoSacado("12ABC34502DE06", new BigDecimal("35.00"), new BigDecimal("58.33")),
                    new ExposicaoSacado("12ABC34501DE35", new BigDecimal("25.00"), new BigDecimal("41.67")));
        });
    }

    @Test
    void retornaSemOperacoesParaPosicaoComprovadamenteVazia() {
        var referencia = historico.buscar(POSICAO_SEM_OPERACOES).orElseThrow().referencia();
        var resultado = servicoSemCalculo(historico::buscar).analisar(POSICAO_SEM_OPERACOES).orElseThrow();

        verificarSemBase(resultado, referencia, MotivoSemBase.SEM_OPERACOES);
    }

    @Test
    void retornaSemSaldoDePrincipalParaPosicaoComOperacaoAmortizada() {
        var referencia = historico.buscar(POSICAO_AMORTIZADA).orElseThrow().referencia();
        var resultado = servico.analisar(POSICAO_AMORTIZADA).orElseThrow();

        verificarSemBase(resultado, referencia, MotivoSemBase.SEM_SALDO_DE_PRINCIPAL);
    }

    @Test
    void retornaSemSaldoDePrincipalParaOperacaoComPrincipalContratadoZero() {
        var amortizada = historico.buscar(POSICAO_AMORTIZADA).orElseThrow();
        var recebida = amortizada.operacoesRecebidas().getFirst();
        var alocacao = recebida.alocacoes().getFirst();
        var alocacaoSemPrincipal = new AlocacaoPrincipal(alocacao.idAlocacao(), alocacao.duplicata(),
                alocacao.cnpjSacado(), BigDecimal.ZERO, BigDecimal.ZERO);
        var operacaoSemPrincipal = new OperacaoRecebida(recebida.idOperacao(), BigDecimal.ZERO, BigDecimal.ZERO,
                List.of(alocacaoSemPrincipal));
        var posicao = new PosicaoHistoricaExposicao(amortizada.referencia(), amortizada.completudeDeclarada(),
                amortizada.manifesto(), List.of(operacaoSemPrincipal));
        var servicoComPrincipalZero = new ServicoAnaliseExposicaoCredito(id -> Optional.of(posicao), validador, analisador);

        var resultado = servicoComPrincipalZero.analisar(POSICAO_AMORTIZADA).orElseThrow();

        verificarSemBase(resultado, posicao.referencia(), MotivoSemBase.SEM_SALDO_DE_PRINCIPAL);
    }

    @ParameterizedTest
    @MethodSource("posicoesRejeitadas")
    void preservaSomenteReferenciaEDiagnosticoParaPosicoesRejeitadas(UUID id, Estado estado, Motivo motivo) {
        var posicao = historico.buscar(id).orElseThrow();

        var resultado = servicoSemCalculo(historico::buscar).analisar(id).orElseThrow();

        assertThat(resultado).isEqualTo(new Indeterminada(posicao.referencia(), posicao.completudeDeclarada(),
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
    void preservaCoberturaReconciliadaEDiagnosticoQuandoDeclaracaoEConciliacaoFinanceiraImpedemAnalise() {
        var completa = historico.buscar(POSICAO_COMPLETA).orElseThrow();
        var recebida = completa.operacoesRecebidas().getFirst();
        var divergente = new OperacaoRecebida(recebida.idOperacao(), recebida.principalContratado(), BigDecimal.ZERO,
                recebida.alocacoes());
        var posicao = new PosicaoHistoricaExposicao(completa.referencia(), CompletudeDeclarada.PARCIAL,
                completa.manifesto(), List.of(divergente, completa.operacoesRecebidas().getLast()));

        var resultado = servicoSemCalculo(id -> Optional.of(posicao)).analisar(POSICAO_COMPLETA).orElseThrow();

        assertThat(resultado).isEqualTo(new Indeterminada(posicao.referencia(), CompletudeDeclarada.PARCIAL,
                Estado.INCONSISTENTE, true, List.of(Motivo.COMPLETUDE_DECLARADA_PARCIAL, Motivo.OPERACAO_NAO_RECONCILIADA)));
    }

    @Test
    void retornaAusenciaParaPosicaoInexistente() {
        assertThat(servicoSemCalculo(historico::buscar).analisar(new UUID(0, 999))).isEmpty();
    }

    @Test
    void rejeitaIdentificadorDivergenteRetornadoPelaFonte() {
        var servicoComFonteDivergente = servicoSemCalculo(id -> historico.buscar(POSICAO_SEM_OPERACOES));

        assertThatIllegalStateException().isThrownBy(() -> servicoComFonteDivergente.analisar(POSICAO_COMPLETA))
                .withMessageContaining("identificador divergente");
    }

    @Test
    void rejeitaIdentificadorNuloAntesDaConsulta() {
        var servicoSemConsulta = servicoSemCalculo(id -> {
            throw new AssertionError("A consulta exige identificador");
        });

        assertThatNullPointerException().isThrownBy(() -> servicoSemConsulta.analisar(null))
                .withMessageContaining("Identificador da posição obrigatório");
    }

    @Test
    void propagaFalhaInesperadaDaFonte() {
        var falha = new IllegalStateException("Fonte simulada em falha");
        var servicoComFalha = servicoSemCalculo(id -> {
            throw falha;
        });

        assertThatThrownBy(() -> servicoComFalha.analisar(POSICAO_COMPLETA)).isSameAs(falha);
    }

    @Test
    void rejeitaResultadoCalculadoSeEscopoDoMotorDivergirDaReferencia() {
        var completa = (Calculada) servico.analisar(POSICAO_COMPLETA).orElseThrow();
        var outraReferencia = historico.buscar(POSICAO_AMORTIZADA).orElseThrow().referencia();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Calculada(outraReferencia, completa.exposicao(), completa.quantidadeOperacoes()))
                .withMessageContaining("Escopo da exposição diverge");
    }

    @Test
    void rejeitaExposicaoZeroNaVarianteCalculada() {
        var posicao = historico.buscar(POSICAO_AMORTIZADA).orElseThrow();
        var conjunto = validador.validar(posicao).conjuntoValidado().orElseThrow();
        var exposicao = analisador.analisar(conjunto);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Calculada(posicao.referencia(), exposicao, conjunto.operacoes().size()))
                .withMessageContaining("exposição positiva");
    }

    private ServicoAnaliseExposicaoCredito servicoSemCalculo(Function<UUID, Optional<PosicaoHistoricaExposicao>> fonte) {
        var motor = new AnalisadorExposicaoCredito() {
            @Override
            public ExposicaoCredito analisar(ConjuntoAlocacoesValidado conjunto) {
                throw new AssertionError("O motor só deve receber uma posição validada com operações");
            }
        };
        return new ServicoAnaliseExposicaoCredito(fonte, validador, motor);
    }

    private static void verificarSemBase(AnaliseExposicaoCredito resultado, ReferenciaPosicao referencia,
            MotivoSemBase motivo) {
        assertThat(resultado).isInstanceOfSatisfying(SemBase.class, semBase -> {
            assertThat(semBase.referencia()).isEqualTo(referencia);
            assertThat(semBase.motivo()).isEqualTo(motivo);
            assertThat(semBase.exposicaoTotal()).isEqualTo(new BigDecimal("0.00"));
        });
    }
}
