package br.com.duplicataescritural.financiamento.simulacao.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Exclusao;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.MotivoExclusao;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo.*;
import static br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.*;
import static br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.MotivoFinanceiro.*;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof.REGIME_GERAL_PJ;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoSemLiquido.TARIFA_DESCONHECIDA;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServicoSimulacaoDescontoRdeTests {
    private static final Recibo RECIBO = new Recibo("processamento");
    private static final String SACADOR = "11222333000181";
    private static final String SACADO = "12ABC34501DE35";
    private static final String IUD_1 = "00000000000000000001";
    private static final String IUD_2 = "00000000000000000002";
    private static final String IUD_3 = "00000000000000000003";
    private static final Instant REFERENCIA = Instant.parse("2030-01-11T02:59:59Z");
    private static final LocalDate DATA_COMERCIAL = LocalDate.of(2030, 1, 10);
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(3), Duration.ofMillis(10), 12, 1);
    private static final BigDecimal TAXA = new BigDecimal("0.02");
    private static final Medida ZERO = comprovada("0.00");
    private static final Medida DESCONHECIDA = new Medida(EstadoMedida.DESCONHECIDO, null);
    private static final Medida CONTRADITORIA = new Medida(EstadoMedida.CONTRADITORIO, null);
    private static final MedidasFinanceiras DESCONHECIDAS =
            new MedidasFinanceiras(DESCONHECIDA, DESCONHECIDA, DESCONHECIDA, DESCONHECIDA);

    private final ServicoJornadaRde jornada = mock(ServicoJornadaRde.class);
    private final ServicoSelecaoNominalRde selecao =
            new ServicoSelecaoNominalRde(jornada, new MotorElegibilidade(), new AnalisadorConcentracaoSacado());
    private final ServicoSimulacaoDescontoRde servico =
            new ServicoSimulacaoDescontoRde(jornada, selecao, new MotorSimulacaoDescontoDuplicatas());

    @Test
    void compoeUmaLeituraComSelecaoNominalESaldoComprovadoDoIud() {
        var medidas = new MedidasFinanceiras(comprovada("9700.00"), comprovada("300.00"), DESCONHECIDA, ZERO);
        var lote = List.of(ausente(IUD_3), item(IUD_2, 0, "200.00", DESCONHECIDAS), item(IUD_1, 45, "10000", medidas));

        var resultado = simular(lote, VersaoFotografia.VERSIONADA, TAXA);

        assertThat(resultado).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.selecao().escopo().referenciaEm()).isEqualTo(REFERENCIA);
            assertThat(calculada.selecao().escopo().dataComercial()).isEqualTo(DATA_COMERCIAL);
            assertThat(calculada.selecao().concentracao().totalNominalConsiderado()).isEqualByComparingTo("10000");
            assertThat(calculada.selecao().exclusoes()).containsExactly(
                    new Exclusao(IUD_2, MotivoExclusao.INELEGIVEL, List.of(VENCIMENTO_NA_DATA_REFERENCIA)),
                    new Exclusao(IUD_3, MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()));
            assertThat(calculada.desconto().duplicatas()).singleElement().satisfies(linha -> {
                assertThat(linha.iud()).isEqualTo(IUD_1);
                assertThat(linha.diasCorridos()).isEqualTo(45);
                assertThat(linha.saldoRemanescente()).isEqualByComparingTo("9700.00");
                assertThat(linha.encargoFinanceiro()).isEqualByComparingTo("291.00");
                assertThat(linha.valorAntecipadoAntesDeTributosETarifas()).isEqualByComparingTo("9409.00");
            });
        });
    }

    @Test
    void preservaSelecaoVaziaSemProduzirSimulacaoZero() {
        assertThat(simular(List.of(ausente(IUD_1)), VersaoFotografia.VERSIONADA, TAXA))
                .isInstanceOfSatisfying(SemItens.class, resultado -> {
                    assertThat(resultado.selecao().selecionadas()).isEmpty();
                    assertThat(resultado.selecao().exclusoes()).containsExactly(
                            new Exclusao(IUD_1, MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()));
                });
    }

    @Test
    void preservaMotivosDaSelecaoNominalIndeterminada() {
        var lote = List.of(item(IUD_1, 45, "0.00", DESCONHECIDAS), item(IUD_2, 30, "100.00", livres("100.00")));
        assertThat(simular(lote, VersaoFotografia.VERSIONADA, TAXA)).isInstanceOfSatisfying(Indeterminada.class,
                resultado -> {
                    assertThat(resultado.selecao()).isInstanceOf(ServicoSelecaoNominalRde.Indeterminada.class);
                    assertThat(resultado.selecao().exclusoes()).containsExactly(
                            new Exclusao(IUD_1, MotivoExclusao.INDETERMINADO, List.of(VALOR_NOMINAL_NAO_POSITIVO)));
                    assertThat(resultado.impedimentos()).isEmpty();
                });
    }

    @Test
    void fotografiaLegadaImpedeDescontoPorIud() {
        var lote = List.of(item(IUD_1, 45, "100.00", DESCONHECIDAS));
        assertThat(simular(lote, VersaoFotografia.LEGADA, TAXA)).isInstanceOfSatisfying(Indeterminada.class,
                resultado -> assertThat(resultado.impedimentos()).containsExactly(
                        new ImpedimentoFinanceiro(IUD_1, List.of(FOTOGRAFIA_LEGADA))));
    }

    @Test
    void conservaMotivosDeInsuficienciaEImpedimentoNoMesmoLoteSemSimulacaoParcial() {
        var lote = List.of(item(IUD_1, 10, "100.00", livres("100.00")),
                item(IUD_2, 20, "100.00", DESCONHECIDAS), item(IUD_3, 30, "100.00", livres("0.00")));

        assertThat(simular(lote, VersaoFotografia.VERSIONADA, TAXA)).isInstanceOfSatisfying(Indeterminada.class,
                resultado -> assertThat(resultado.impedimentos()).containsExactly(
                        new ImpedimentoFinanceiro(IUD_2,
                                List.of(SALDO_REMANESCENTE_DESCONHECIDO, PRINCIPAL_SOB_EFEITOS_DESCONHECIDO)),
                        new ImpedimentoFinanceiro(IUD_3, List.of(SALDO_REMANESCENTE_ZERO))));
    }

    @Test
    void distingueContradicaoDeclaradaEIncompatibilidadeEntreMedidasComprovadas() {
        var contraditorias = new MedidasFinanceiras(CONTRADITORIA, CONTRADITORIA, CONTRADITORIA, CONTRADITORIA);
        var incompativeis = new MedidasFinanceiras(comprovada("10.00"), DESCONHECIDA, comprovada("8.00"), ZERO);
        var lote = List.of(item(IUD_1, 10, "100.00", contraditorias), item(IUD_2, 20, "100.00", incompativeis));

        assertThat(simular(lote, VersaoFotografia.VERSIONADA, TAXA)).isInstanceOfSatisfying(Indeterminada.class,
                resultado -> assertThat(resultado.impedimentos()).containsExactly(
                        new ImpedimentoFinanceiro(IUD_1, List.of(SALDO_REMANESCENTE_CONTRADITORIO,
                                PRINCIPAL_SOB_EFEITOS_CONTRADITORIO, PRINCIPAL_COMPROMETIDO_CONTRADITORIO,
                                PRINCIPAL_PAGO_CONTRADITORIO)),
                        new ImpedimentoFinanceiro(IUD_2, List.of(MEDIDAS_COMPROVADAS_INCOMPATIVEIS))));
    }

    @Test
    void bloqueiaLoteQuandoSaldoZeroOuEfeitosPositivosSaoComprovados() {
        var comEfeitos = new MedidasFinanceiras(comprovada("100.00"), DESCONHECIDA, DESCONHECIDA, comprovada("5.00"));
        var lote = List.of(item(IUD_1, 10, "100.00", livres("100.00")),
                item(IUD_2, 20, "100.00", comEfeitos), item(IUD_3, 30, "100.00", livres("0.00")));

        assertThat(simular(lote, VersaoFotografia.VERSIONADA, TAXA)).isInstanceOfSatisfying(Impedida.class,
                resultado -> assertThat(resultado.impedimentos()).containsExactly(
                        new ImpedimentoFinanceiro(IUD_2, List.of(PRINCIPAL_SOB_EFEITOS_POSITIVO)),
                        new ImpedimentoFinanceiro(IUD_3, List.of(SALDO_REMANESCENTE_ZERO))));
    }

    @Test
    void identificaTodosOsIudsComAntecipacaoNaoPositiva() {
        var lote = List.of(item(IUD_1, 10, "100.00", livres("100.00")),
                item(IUD_2, 30, "100.00", livres("100.00")), item(IUD_3, 60, "100.00", livres("100.00")));

        assertThat(simular(lote, VersaoFotografia.VERSIONADA, BigDecimal.ONE)).isInstanceOfSatisfying(Impedida.class,
                resultado -> assertThat(resultado.impedimentos()).containsExactly(
                        new ImpedimentoFinanceiro(IUD_2, List.of(VALOR_ANTECIPADO_NAO_POSITIVO)),
                        new ImpedimentoFinanceiro(IUD_3, List.of(VALOR_ANTECIPADO_NAO_POSITIVO))));
    }

    @Test
    void validaTaxaAusenteOuNegativaAntesDeConsultar() {
        var iuds = List.of(IUD_1);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> servico.simular(RECIBO, SACADOR, iuds, new BigDecimal("-0.01"), LIMITES));
        assertThatNullPointerException().isThrownBy(() -> servico.simular(RECIBO, SACADOR, iuds, null, LIMITES));
        verifyNoInteractions(jornada);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoBusca.class, names = "ENCONTRADO", mode = EnumSource.Mode.EXCLUDE)
    void preservaEstadoDaJornadaSemResultadoFinanceiro(EstadoBusca estado) {
        var busca = new Busca<FotografiaConsultadaPorIuds>(estado, null);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD_1), LIMITES)).thenReturn(busca);

        assertThat(servico.simular(RECIBO, SACADOR, List.of(IUD_1), TAXA, LIMITES)).isEqualTo(busca);
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD_1), LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @ParameterizedTest
    @EnumSource(value = FalhaRegistradora.Motivo.class, names = {"RECURSO_NAO_ENCONTRADO", "TIMEOUT", "RESPOSTA_INCOMPATIVEL"})
    void propagaFalhaTipadaSemRepetirConsulta(FalhaRegistradora.Motivo motivo) {
        var falha = new FalhaRegistradora(motivo);
        var iuds = List.of(IUD_1, IUD_2);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES)).thenThrow(falha);

        assertThatThrownBy(() -> servico.simular(RECIBO, SACADOR, iuds, TAXA, LIMITES)).isSameAs(falha);
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void compoeCustosAPartirDaMesmaLeituraComDataComercialDaFotografia() {
        var iuds = disponibilizarFotografia(List.of(item(IUD_1, 45, "10000.00", livres("10000.00"))),
                VersaoFotografia.VERSIONADA);
        var premissas = new PremissasCustos(REGIME_GERAL_PJ, Optional.empty());

        var busca = servico.simularComCustos(RECIBO, SACADOR, iuds, TAXA, premissas, LIMITES);

        assertThat(busca.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(busca.valor().simulacao()).isInstanceOf(Calculada.class);
        assertThat(busca.valor().custos()).hasValueSatisfying(custos -> {
            assertThat(custos.iof()).isInstanceOfSatisfying(IofCalculado.class,
                    iof -> assertThat(iof.dataAntecipacao()).isEqualTo(DATA_COMERCIAL));
            assertThat(custos.valorAposIofAntesDeTarifa()).isPresent();
            assertThat(custos.valorLiquidoEstimado()).isEmpty();
            assertThat(custos.motivosSemLiquido()).containsExactly(TARIFA_DESCONHECIDA);
        });
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void omiteCustosQuandoADuplicataSelecionadaNaoTemBaseFinanceira() {
        var iuds = disponibilizarFotografia(List.of(item(IUD_1, 45, "100.00", DESCONHECIDAS)),
                VersaoFotografia.VERSIONADA);
        var premissas = new PremissasCustos(REGIME_GERAL_PJ, Optional.of(BigDecimal.ZERO));

        var busca = servico.simularComCustos(RECIBO, SACADOR, iuds, TAXA, premissas, LIMITES);

        assertThat(busca.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(busca.valor().simulacao()).isInstanceOf(Indeterminada.class);
        assertThat(busca.valor().custos()).isEmpty();
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void preservaBuscaSemFotografiaNoFluxoComCustos() {
        var iuds = List.of(IUD_1);
        var busca = new Busca<FotografiaConsultadaPorIuds>(EstadoBusca.LIMITE_ATINGIDO, null);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES)).thenReturn(busca);
        var premissas = new PremissasCustos(REGIME_GERAL_PJ, Optional.of(BigDecimal.ZERO));

        assertThat(servico.simularComCustos(RECIBO, SACADOR, iuds, TAXA, premissas, LIMITES)).isEqualTo(busca);
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void exigePremissasDeCustosAntesDeConsultar() {
        assertThatNullPointerException()
                .isThrownBy(() -> servico.simularComCustos(RECIBO, SACADOR, List.of(IUD_1), TAXA, null, LIMITES));
        verifyNoInteractions(jornada);
    }

    private List<String> disponibilizarFotografia(List<ConsultaIud> lote, VersaoFotografia versao) {
        var iuds = lote.stream().map(ConsultaIud::iud).toList();
        var fotografia = new Fotografia(REFERENCIA, REFERENCIA.plusSeconds(1), versao);
        var carteira = new ResumoCarteira("agenda", "carteira", SACADOR, 4, 1,
                new BigDecimal("11000.00"), DESCONHECIDAS, fotografia);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES))
                .thenReturn(new Busca<>(EstadoBusca.ENCONTRADO, new FotografiaConsultadaPorIuds(carteira, lote)));
        return iuds;
    }

    private ResultadoSimulacao simular(List<ConsultaIud> lote, VersaoFotografia versao, BigDecimal taxa) {
        var iuds = disponibilizarFotografia(lote, versao);
        var resultado = servico.simular(RECIBO, SACADOR, iuds, taxa, LIMITES);

        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        return resultado.valor();
    }

    private static ConsultaIud item(String iud, int dias, String nominal, MedidasFinanceiras medidas) {
        var valorFace = new BigDecimal(nominal);
        var unidade = new Unidade(DATA_COMERCIAL.plusDays(dias), 2, valorFace, DESCONHECIDAS);
        return consulta(iud, List.of(new Duplicata(iud, SACADO, valorFace, unidade, medidas)));
    }

    private static ConsultaIud ausente(String iud) {
        return consulta(iud, List.of());
    }

    private static ConsultaIud consulta(String iud, List<Duplicata> itens) {
        var consultadaEm = REFERENCIA.plusSeconds(2);
        var pagina = new Pagina<>(itens, new Paginacao(1, 1), itens.size(), itens.size(), consultadaEm);
        var fotografia = new Fotografia(REFERENCIA, consultadaEm, VersaoFotografia.VERSIONADA);
        return new ConsultaIud(iud, new BuscaDuplicata(pagina, fotografia));
    }

    private static MedidasFinanceiras livres(String saldo) {
        return new MedidasFinanceiras(comprovada(saldo), DESCONHECIDA, DESCONHECIDA, ZERO);
    }

    private static Medida comprovada(String valor) {
        return new Medida(EstadoMedida.COMPROVADO, new BigDecimal(valor));
    }
}
