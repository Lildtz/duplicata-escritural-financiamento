package br.com.duplicataescritural.financiamento.planejamento.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Duplicata;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Medida;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.MedidasFinanceiras;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Selecionada;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca.ENCONTRADO;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca.LIMITE_ATINGIDO;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.PARAMETROS_INVALIDOS;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.EstadoMedida.COMPROVADO;
import static br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.MotivoExclusao.AUSENTE_NA_FOTOGRAFIA;
import static br.com.duplicataescritural.financiamento.planejamento.aplicacao.PlanejamentoFixture.*;
import static br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.*;
import static br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.MotivoFinanceiro.SALDO_REMANESCENTE_DESCONHECIDO;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof.SIMPLES_NACIONAL_COMPROVADO;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoIofIndeterminado.VIGENCIA_FISCAL_FORA_DO_RECORTE;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServicoPlanejamentoFinanciamentoTests {
    @Test
    void painelAtendidoComMenorExcedenteELeituraUnicaPorIud() {
        var fixture = painel(C_100);
        var busca = fixture.servico().planejar(RECIBO, SACADOR, iudsPainel(), pedido("380", "60", 30));

        assertThat(busca.estado()).isEqualTo(ENCONTRADO);
        var resultado = (Atendido) busca.valor();
        var composicao = resultado.composicao();
        assertThat(composicao.duplicatas()).extracting(Selecionada::iud).containsExactly(A_200.iud(), B_100.iud(), C_100.iud());
        assertThat(composicao.liquido()).isEqualByComparingTo("387.50");
        assertThat(resultado.excedente()).isEqualByComparingTo("7.50");
        assertThat(composicao.desconto().saldoRemanescenteTotal()).isEqualByComparingTo("400.00");
        assertThat(composicao.desconto().duplicatas()).allSatisfy(linha -> assertThat(linha.diasCorridos()).isEqualTo(30));
        var iof = (IofCalculado) composicao.custos().iof();
        assertThat(iof.valorDiario()).isEqualByComparingTo("0.98");
        assertThat(iof.valorAdicional()).isEqualByComparingTo("1.52");
        assertThat(composicao.concentracao().grupos()).satisfiesExactly(
                grupo -> assertThat(grupo.participacaoPercentual()).isEqualByComparingTo("50"),
                grupo -> assertThat(grupo.participacaoPercentual()).isEqualByComparingTo("25"),
                grupo -> assertThat(grupo.participacaoPercentual()).isEqualByComparingTo("25"));
        var escopo = resultado.evidencias().triagemNominal().escopo();
        assertThat(escopo.referenciaEm()).isEqualTo(REFERENCIA);
        assertThat(escopo.quantidadeEncontrada()).isEqualTo(4);
        assertThat(escopo.quantidadeNaCarteira()).isEqualTo(5);
        verify(fixture.gateway).listarAgendas(PRIMEIRA);
        verify(fixture.gateway).consultarAgenda(AGENDA, PRIMEIRA);
        verify(fixture.gateway).consultarCarteira(AGENDA, CARTEIRA);
        for (var iud : iudsPainel()) verify(fixture.gateway).consultarDuplicata(AGENDA, CARTEIRA, iud, null, PRIMEIRA);
        verifyNoMoreInteractions(fixture.gateway);
    }

    @Test
    void painelInsuficienteMostraMelhorLiquidoQueRespeitaTetos() {
        var resultado = (InsuficienteNoRecorte) painel(C_100).servico()
                .planejar(RECIBO, SACADOR, iudsPainel(), pedido("800", "60", 30)).valor();
        assertThat(resultado.motivo()).isEqualTo(MotivoInsuficiencia.ALVO_NAO_ATINGIDO);
        var diagnostico = resultado.diagnostico().orElseThrow();
        assertThat(diagnostico.melhorComposicao().duplicatas()).extracting(Selecionada::iud)
                .containsExactly(A_300.iud(), B_100.iud(), C_100.iud());
        assertThat(diagnostico.melhorComposicao().liquido()).isEqualByComparingTo("486.87");
        assertThat(diagnostico.faltaParaAlvo()).isEqualByComparingTo("313.13");
    }

    @Test
    void painelSemComposicaoAdmissivelNaoTemDiagnosticoMonetario() {
        var resultado = (InsuficienteNoRecorte) painel(C_100).servico()
                .planejar(RECIBO, SACADOR, iudsPainel(), pedido("380", "40", 30)).valor();
        assertThat(resultado.motivo()).isEqualTo(MotivoInsuficiencia.CONCENTRACAO_EXCEDIDA);
        assertThat(resultado.diagnostico()).isEmpty();
    }

    @Test
    void painelIndeterminadoPreservaMotivosMesmoComAlternativaCalculavel() {
        var desconhecida = new Duplicata(C_100.iud(), C_100.cnpjSacado(), C_100.valorFace(), C_100.unidade(), DESCONHECIDAS);
        var resultado = (Indeterminado) painel(desconhecida).servico()
                .planejar(RECIBO, SACADOR, iudsPainel(), pedido("380", "100", 30)).valor();
        assertThat(resultado.evidencias().impedimentosFinanceiros()).singleElement().satisfies(item -> {
            assertThat(item.iud()).isEqualTo(C_100.iud());
            assertThat(item.motivos()).contains(SALDO_REMANESCENTE_DESCONHECIDO);
        });
    }

    @Test
    void painelConsultaBloqueadaInterrompeOLote() {
        var fixture = painel(C_100);
        when(fixture.gateway.consultarDuplicata(AGENDA, CARTEIRA, A_200.iud(), null, PRIMEIRA))
                .thenThrow(new FalhaRegistradora(RECURSO_NAO_ENCONTRADO));

        assertThatThrownBy(() -> fixture.servico().planejar(RECIBO, SACADOR, iudsPainel(), pedido("380", "60", 30)))
                .isInstanceOfSatisfying(FalhaRegistradora.class, erro -> assertThat(erro.motivo()).isEqualTo(RECURSO_NAO_ENCONTRADO));
        verify(fixture.gateway).consultarDuplicata(AGENDA, CARTEIRA, A_300.iud(), null, PRIMEIRA);
        verify(fixture.gateway, never()).consultarDuplicata(AGENDA, CARTEIRA, B_100.iud(), null, PRIMEIRA);
    }

    @Test
    void prazoIndividualIncluiLimiteEExcluiDiaSeguinteEAusente() {
        var longo = duplicata(6, SACADO_C, "100.00", 31);
        var fixture = new PlanejamentoFixture(B_100, longo);
        fixture.responderPorIud(A_200.iud(), List.of());
        var resultado = (Atendido) fixture.servico().planejar(RECIBO, SACADOR,
                List.of(B_100.iud(), longo.iud(), A_200.iud()), pedido("80", "100", 30)).valor();

        assertThat(resultado.composicao().duplicatas()).extracting(Selecionada::iud).containsExactly(B_100.iud());
        assertThat(resultado.evidencias().prazosExcedidos()).containsExactly(new PrazoExcedido(longo.iud(), 31));
        assertThat(resultado.evidencias().triagemNominal().exclusoes()).singleElement()
                .satisfies(item -> assertThat(item.motivo()).isEqualTo(AUSENTE_NA_FOTOGRAFIA));
    }

    @Test
    void comparaConcentracaoExataMesmoComPercentualExibidoIgualAoTeto() {
        var maior = duplicata(6, SACADO_A, "5000.01", 30);
        var menor = duplicata(7, SACADO_B, "4999.99", 30);
        var fixture = new PlanejamentoFixture(maior, menor);
        var iuds = List.of(maior.iud(), menor.iud());
        var noLimite = fixture.servico().planejar(RECIBO, SACADOR, iuds, pedido("9000", "50.0001", 30)).valor();
        assertThat(noLimite).isInstanceOfSatisfying(Atendido.class, resultado ->
                assertThat(resultado.composicao().concentracao().grupos().getFirst().participacaoPercentual()).isEqualByComparingTo("50"));

        var acima = (InsuficienteNoRecorte) fixture.servico()
                .planejar(RECIBO, SACADOR, iuds, pedido("9000", "50", 30)).valor();
        assertThat(acima.motivo()).isEqualTo(MotivoInsuficiencia.CONCENTRACAO_EXCEDIDA);
    }

    @Test
    void desempataPorQuantidadeEIudIndependenteDaOrdemDoPedido() {
        var metade1 = duplicata(6, SACADO_A, "50.00", 30);
        var metade2 = duplicata(7, SACADO_A, "50.00", 30);
        var fixture = new PlanejamentoFixture(B_100, C_100, metade1, metade2);
        var iuds = List.of(C_100.iud(), metade1.iud(), B_100.iud(), metade2.iud());
        var pedido = pedido("80", "100", 30);
        var primeiro = (Atendido) fixture.servico().planejar(RECIBO, SACADOR, iuds, pedido).valor();
        var segundo = fixture.servico().planejar(RECIBO, SACADOR, iuds.reversed(), pedido).valor();
        assertThat(primeiro.composicao().duplicatas()).extracting(Selecionada::iud).containsExactly(B_100.iud());
        assertThat(segundo).isEqualTo(primeiro);
    }

    @ParameterizedTest
    @CsvSource({"30000.00, 0.0000274", "30000.01, 0.000082"})
    void aplicaFaixaDeIofSobreAComposicaoInteira(String valor, String aliquota) {
        var item = duplicata(6, SACADO_A, "15000.00", 30);
        var outro = duplicata(7, SACADO_B, new BigDecimal(valor).subtract(item.valorFace()).toPlainString(), 30);
        var pedido = new Pedido(new BigDecimal("29000"), BigDecimal.ZERO,
                new PremissasCustos(SIMPLES_NACIONAL_COMPROVADO, Optional.of(BigDecimal.ZERO)), Optional.empty(), OptionalInt.empty());
        var resultado = (Atendido) new PlanejamentoFixture(item, outro).servico()
                .planejar(RECIBO, SACADOR, List.of(item.iud(), outro.iud()), pedido).valor();
        assertThat(((IofCalculado) resultado.composicao().custos().iof()).aliquotaDiaria()).isEqualByComparingTo(aliquota);
    }

    @Test
    void vigenciaFiscalForaDoRecorteGeraIndeterminacao() {
        var fixture = new PlanejamentoFixture(Instant.parse("2025-07-16T12:00:00Z"), B_100);
        var resultado = (Indeterminado) fixture.servico()
                .planejar(RECIBO, SACADOR, List.of(B_100.iud()), pedido("80", "100", 400)).valor();
        assertThat(resultado.motivoIof()).contains(VIGENCIA_FISCAL_FORA_DO_RECORTE);
    }

    @Test
    void usaSaldoComprovadoETaxaInformadaParaAtingirAlvoExato() {
        var medidas = new MedidasFinanceiras(new Medida(COMPROVADO, new BigDecimal("100.00")),
                new Medida(COMPROVADO, new BigDecimal("200.00")), DESCONHECIDA, new Medida(COMPROVADO, BigDecimal.ZERO));
        var item = new Duplicata(A_300.iud(), A_300.cnpjSacado(), A_300.valorFace(), A_300.unidade(), medidas);
        var base = pedido("86.39", "100", 30);
        var pedido = new Pedido(base.valorAlvoLiquido(), new BigDecimal("0.03"), base.premissasCustos(),
                base.concentracaoNominalMaximaPorSacado(), base.prazoMaximoDiasCorridos());
        var resultado = (Atendido) new PlanejamentoFixture(item).servico()
                .planejar(RECIBO, SACADOR, List.of(item.iud()), pedido).valor();

        assertThat(resultado.composicao().liquido()).isEqualByComparingTo("86.39");
        assertThat(resultado.excedente()).isZero();
        assertThat(resultado.composicao().desconto().encargoFinanceiroTotal()).isEqualByComparingTo("3.00");
        assertThat(resultado.composicao().concentracao().totalNominalConsiderado()).isEqualByComparingTo("300.00");
    }

    @Test
    void avaliaDezCandidatasERejeitaOnzeAntesDeConsultar() {
        var itens = IntStream.rangeClosed(1, 11).mapToObj(i -> duplicata(i, SACADO_A, "100.00", 30)).toList();
        var fixture = new PlanejamentoFixture(itens.toArray(Duplicata[]::new));
        var iuds = itens.stream().map(Duplicata::iud).toList();
        var pedido = pedido("900", "100", 30);

        assertThatThrownBy(() -> fixture.servico().planejar(RECIBO, SACADOR, iuds, pedido))
                .isInstanceOfSatisfying(FalhaRegistradora.class, erro -> assertThat(erro.motivo()).isEqualTo(PARAMETROS_INVALIDOS));
        verifyNoInteractions(fixture.gateway);
        var resultado = (Atendido) fixture.servico().planejar(RECIBO, SACADOR, iuds.subList(0, 10), pedido).valor();
        assertThat(resultado.composicao().duplicatas()).hasSize(10);
    }

    @Test
    void aoEsgotarPrazoDaExecucaoDescartaResultado() {
        var relogio = mock(java.util.function.LongSupplier.class);
        when(relogio.getAsLong()).thenReturn(0L, Duration.ofSeconds(15).toNanos());
        var resultado = painel(C_100).servico(relogio).planejar(RECIBO, SACADOR, iudsPainel(), pedido("380", "60", 30));
        assertThat(resultado.estado()).isEqualTo(LIMITE_ATINGIDO);
        assertThat(resultado.valor()).isNull();
    }
}
