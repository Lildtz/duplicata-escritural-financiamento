package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.AmortizacaoPorSacador;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.Indicadores;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.JanelaVencimentos;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.PontualidadePorSacado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Estorno;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Liquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Movimento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.CoberturaTemporal;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.EventoEsperado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.ManifestoCobertura;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class AnalisadorIndicadoresLiquidacoesTests {
    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final String SACADOR = "11222333000181";
    private static final String FILIAL_SACADOR = "11222333000262";
    private static final String SACADO = "12ABC34501DE35";
    private static final String FILIAL_SACADO = "12ABC34502DE11";
    private static final LocalDate INICIO = LocalDate.of(2030, 1, 1);
    private static final LocalDate VENCIMENTO = LocalDate.of(2030, 1, 10);
    private static final Instant CONHECIMENTO = Instant.parse("2030-01-15T12:00:00Z");
    private static final Cortes CORTES = new Cortes(VENCIMENTO.plusDays(2), CONHECIMENTO);
    private static final JanelaVencimentos JANELA = new JanelaVencimentos(VENCIMENTO, VENCIMENTO);
    private static final ObrigacaoLiquidacao OBRIGACAO = obrigacao(1, SACADOR, SACADO, VENCIMENTO, "100.00");

    private final AnalisadorIndicadoresLiquidacoes analisador = new AnalisadorIndicadoresLiquidacoes();
    private final ValidadorPosicaoHistoricaLiquidacoes validador = new ValidadorPosicaoHistoricaLiquidacoes();

    @ParameterizedTest
    @CsvSource({"-1,100,100.00,1", "0,100,100.00,1", "1,100,0.00,0", "0,40,40.00,0"})
    void apuraAmortizacaoEPontualidadePelaDataDeVencimento(int dias, String pagou, String amortizado, int pontual) {
        var pagamento = liquidacao(OBRIGACAO, "L1", pagou, VENCIMENTO.plusDays(dias));

        assertIndicadoresDeUmaObrigacao(calcular(pagamento), amortizado, pontual);
    }

    @Test
    void incluiObrigacaoVencidaSemPagamentosComIndicadoresZero() {
        var indicadores = calcular();

        assertIndicadoresDeUmaObrigacao(indicadores, "0.00", 0);
        assertThat(indicadores.semBase()).isFalse();
    }

    @Test
    void consideraParcelasQueCompletamOPrincipalNoVencimento() {
        var primeira = liquidacao(OBRIGACAO, "L1", "0.01", VENCIMENTO.minusDays(1));
        var segunda = liquidacao(OBRIGACAO, "L2", "99.99", VENCIMENTO);

        assertIndicadoresDeUmaObrigacao(calcular(segunda, primeira), "100.00", 1);
    }

    @ParameterizedTest
    @CsvSource({"-1,false,80.00,0", "0,false,80.00,0", "1,false,100.00,0", "1,true,100.00,0",
            "2,false,100.00,0", "3,false,100.00,1"})
    void estornoAfetaPosicaoNoVencimentoOuSustentacaoConformeDataEfetiva(int dias, boolean novaQuitacao,
            String amortizado, int pontual) {
        var pagamento = liquidacao(OBRIGACAO, "L1", "100", VENCIMENTO.minusDays(2));
        var estorno = new Estorno(movimento(OBRIGACAO, "E1", "20", VENCIMENTO.plusDays(dias), CONHECIMENTO, null),
                pagamento.movimento().chave());
        var eventos = new ArrayList<EventoLiquidacao>(List.of(estorno, pagamento));
        if (novaQuitacao) {
            eventos.add(liquidacao(OBRIGACAO, "L2", "20", VENCIMENTO.plusDays(dias + 1)));
        }

        assertIndicadoresDeUmaObrigacao(calcular(eventos.toArray(EventoLiquidacao[]::new)), amortizado, pontual);
    }

    @Test
    void reaberturaERequitacaoNoMesmoDiaAposVencimentoEliminamSustentacaoEmQualquerPermutacao() {
        var pagamento = liquidacao(OBRIGACAO, "L1", "100", VENCIMENTO);
        var data = VENCIMENTO.plusDays(1);
        var estorno = new Estorno(movimento(OBRIGACAO, "E1", "20", data, CONHECIMENTO, 1L),
                pagamento.movimento().chave());
        var novaQuitacao = new Liquidacao(movimento(OBRIGACAO, "L2", "20", data, CONHECIMENTO, 2L));
        var fatosDaOrigem = List.<EventoLiquidacao>of(pagamento, estorno, novaQuitacao);
        List<List<EventoLiquidacao>> permutacoes = List.of(fatosDaOrigem, List.of(pagamento, novaQuitacao, estorno),
                List.of(estorno, pagamento, novaQuitacao), List.of(estorno, novaQuitacao, pagamento),
                List.of(novaQuitacao, pagamento, estorno), List.of(novaQuitacao, estorno, pagamento));

        for (var entrega : permutacoes) {
            var posicao = posicao(List.of(OBRIGACAO), fatosDaOrigem, entrega, CORTES, "1");
            var validacao = validador.validar(posicao);
            assertThat(validacao.projecoes().get(OBRIGACAO.referencia()).saldoPrincipal())
                    .isEqualTo(new BigDecimal("0.00"));
            assertIndicadoresDeUmaObrigacao(analisador.calcular(validacao, JANELA), "100.00", 0);
        }
    }

    @Test
    void reposicaoNoProprioVencimentoRestauraPosicaoConsideradaParaPontualidade() {
        var pagamento = liquidacao(OBRIGACAO, "L1", "100", VENCIMENTO.minusDays(1));
        var estorno = new Estorno(movimento(OBRIGACAO, "E1", "20", VENCIMENTO, CONHECIMENTO, 1L),
                pagamento.movimento().chave());
        var reposicao = new Liquidacao(movimento(OBRIGACAO, "L2", "20", VENCIMENTO, CONHECIMENTO, 2L));

        assertIndicadoresDeUmaObrigacao(calcular(reposicao, pagamento, estorno), "100.00", 1);
    }

    @Test
    void incluiPagamentoEfetivoNoVencimentoQuandoRegistradoNoLimiteDeConhecimentoDaPosicaoPosterior() {
        var pagamento = liquidacao(OBRIGACAO, "L1", "100", VENCIMENTO);
        var eventos = List.<EventoLiquidacao>of(pagamento);
        var antesDoRegistro = new Cortes(CORTES.efetividade(), CONHECIMENTO.minusNanos(1));
        var anterior = posicao(List.of(OBRIGACAO), eventos, List.of(), antesDoRegistro, "1");
        var posterior = posicao(List.of(OBRIGACAO), eventos, eventos, CORTES, "2");

        assertIndicadoresDeUmaObrigacao(calcular(anterior, JANELA), "0.00", 0);
        assertIndicadoresDeUmaObrigacao(calcular(posterior, JANELA), "100.00", 1);
    }

    @Test
    void ignoraEstornoRegistradoAposOCorteDeConhecimento() {
        var pagamento = liquidacao(OBRIGACAO, "L1", "100", VENCIMENTO);
        var estorno = new Estorno(movimento(OBRIGACAO, "E1", "20", VENCIMENTO.plusDays(1),
                CONHECIMENTO.plusNanos(1), null), pagamento.movimento().chave());

        assertIndicadoresDeUmaObrigacao(calcular(estorno, pagamento), "100.00", 1);
    }

    @Test
    void agregaDenominadoresDistintosPorCnpjCompletoEOrdenaFiliais() {
        var primeira = obrigacao(1, SACADOR, SACADO, VENCIMENTO, "10");
        var segunda = obrigacao(2, SACADOR, FILIAL_SACADO, VENCIMENTO, "20");
        var terceira = obrigacao(3, FILIAL_SACADOR, SACADO, VENCIMENTO, "70");
        var quarta = obrigacao(4, FILIAL_SACADOR, SACADO, VENCIMENTO, "30");
        var pagamentos = List.<EventoLiquidacao>of(liquidacao(primeira, "L1", "10", VENCIMENTO),
                liquidacao(segunda, "L2", "10", VENCIMENTO));
        var posicao = posicao(List.of(quarta, segunda, terceira, primeira), pagamentos, pagamentos.reversed(), CORTES, "1");

        var indicadores = calcular(posicao, JANELA);

        assertThat(indicadores.porSacador()).containsExactly(
                new AmortizacaoPorSacador(SACADOR, 2, decimal("30.00"), decimal("20.00"), decimal("66.67")),
                new AmortizacaoPorSacador(FILIAL_SACADOR, 2, decimal("100.00"), decimal("0.00"), decimal("0.00")));
        assertThat(indicadores.porSacado()).containsExactly(
                new PontualidadePorSacado(SACADO, 3, 1, 2, decimal("33.33")),
                new PontualidadePorSacado(FILIAL_SACADO, 1, 0, 1, decimal("0.00")));
        assertThat(calcular(posicao, JANELA)).isEqualTo(indicadores);
    }

    @Test
    void arredondaSomentePercentualComHalfUp() {
        var obrigacao = obrigacao(1, SACADOR, SACADO, VENCIMENTO, "8.00");
        var eventos = List.<EventoLiquidacao>of(liquidacao(obrigacao, "L1", "1.01", VENCIMENTO));
        var indicadores = calcular(posicao(List.of(obrigacao), eventos, eventos, CORTES, "1"), JANELA);

        assertThat(indicadores.porSacador()).containsExactly(new AmortizacaoPorSacador(SACADOR, 1,
                decimal("8.00"), decimal("1.01"), decimal("12.63")));
    }

    @Test
    void incluiLimitesDaJanelaEExcluiObrigacoesForaDela() {
        var fim = CORTES.efetividade();
        var obrigacoes = List.of(OBRIGACAO, obrigacao(2, SACADOR, SACADO, fim, "50"),
                obrigacao(3, SACADOR, SACADO, VENCIMENTO.minusDays(1), "10"),
                obrigacao(4, SACADOR, SACADO, fim.plusDays(1), "20"));
        var posicao = posicao(obrigacoes, List.of(), List.of(), CORTES, "1");

        var indicadores = calcular(posicao, new JanelaVencimentos(VENCIMENTO, fim));

        assertThat(indicadores.porSacador()).containsExactly(new AmortizacaoPorSacador(SACADOR, 2,
                decimal("150.00"), decimal("0.00"), decimal("0.00")));
        assertThat(indicadores.porSacado()).containsExactly(new PontualidadePorSacado(SACADO, 2, 0, 2, decimal("0.00")));
    }

    private Indicadores calcular(EventoLiquidacao... eventos) {
        var movimentos = List.of(eventos);
        return calcular(posicao(List.of(OBRIGACAO), movimentos, movimentos, CORTES, "1"), JANELA);
    }

    private Indicadores calcular(PosicaoHistoricaLiquidacoes posicao, JanelaVencimentos janela) {
        var validacao = validador.validar(posicao);
        assertThat(validacao.estado()).isEqualTo(Estado.VALIDA);
        return analisador.calcular(validacao, janela);
    }

    private static PosicaoHistoricaLiquidacoes posicao(List<ObrigacaoLiquidacao> obrigacoes,
            List<? extends EventoLiquidacao> fatosDaOrigem, List<EventoLiquidacao> recebidos, Cortes cortes, String versao) {
        var esperados = obrigacoes.stream().collect(Collectors.toMap(ObrigacaoLiquidacao::referencia,
                obrigacao -> fatosDaOrigem.stream().map(EventoLiquidacao::movimento)
                        .filter(movimento -> movimento.obrigacao().equals(obrigacao.referencia()))
                        .collect(Collectors.toMap(Movimento::chave,
                                movimento -> new EventoEsperado(movimento.dataEfetiva(), movimento.registradoNaOrigemEm())))));
        var cobertura = new CoberturaTemporal(INICIO, cortes.efetividade(), cortes.conhecimento());
        return new PosicaoHistoricaLiquidacoes(new UUID(0, 100), ORIGEM, versao, cortes, CompletudeDeclarada.COMPLETA,
                new ManifestoCobertura(esperados, Optional.of(cobertura)), obrigacoes, recebidos);
    }

    private static ObrigacaoLiquidacao obrigacao(int id, String sacador, String sacado, LocalDate vencimento,
            String principal) {
        return new ObrigacaoLiquidacao(new Referencia(ORIGEM, new UUID(0, id), sacador), sacado, INICIO,
                vencimento, decimal(principal));
    }

    private static Liquidacao liquidacao(ObrigacaoLiquidacao obrigacao, String id, String valor, LocalDate data) {
        return new Liquidacao(movimento(obrigacao, id, valor, data, CONHECIMENTO, null));
    }

    private static Movimento movimento(ObrigacaoLiquidacao obrigacao, String id, String valor, LocalDate data,
            Instant registro, Long sequencia) {
        return new Movimento(new Chave(ORIGEM, id), obrigacao.referencia(), decimal(valor), data, registro, sequencia);
    }

    private static BigDecimal decimal(String valor) {
        return new BigDecimal(valor);
    }

    private static void assertIndicadoresDeUmaObrigacao(Indicadores indicadores, String amortizado, int pontual) {
        assertThat(indicadores.porSacador()).containsExactly(new AmortizacaoPorSacador(SACADOR, 1,
                decimal("100.00"), decimal(amortizado), decimal(amortizado)));
        assertThat(indicadores.porSacado()).containsExactly(new PontualidadePorSacado(SACADO, 1, pontual, 1 - pontual,
                decimal(pontual == 1 ? "100.00" : "0.00")));
    }
}
