package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ConcentracaoSacado;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.infraestrutura.ConfiguracaoElegibilidade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.*;
import static br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServicoSelecaoNominalRdeTests {
    private static final Recibo RECIBO = new Recibo("processamento");
    private static final String SACADOR = "11222333000181";
    private static final String SACADO = "12ABC34501DE35";
    private static final String FILIAL = "12ABC34502DE06";
    private static final String IUD_1 = "00000000000000000001";
    private static final String IUD_2 = "00000000000000000002";
    private static final String IUD_3 = "00000000000000000003";
    private static final String IUD_4 = "00000000000000000004";
    private static final String IUD_5 = "00000000000000000005";
    private static final String IUD_6 = "00000000000000000006";
    private static final Instant REFERENCIA = Instant.parse("2030-01-11T02:59:59Z");
    private static final LocalDate DATA_COMERCIAL = LocalDate.of(2030, 1, 10);
    private static final LocalDate AMANHA = DATA_COMERCIAL.plusDays(1);
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(3), Duration.ofMillis(10), 12, 1);
    private static final Medida DESCONHECIDA = new Medida(EstadoMedida.DESCONHECIDO, null);
    private static final MedidasFinanceiras MEDIDAS =
            new MedidasFinanceiras(DESCONHECIDA, DESCONHECIDA, DESCONHECIDA, DESCONHECIDA);

    private final ServicoJornadaRde jornada = mock(ServicoJornadaRde.class);
    private final ServicoSelecaoNominalRde servico =
            new ServicoSelecaoNominalRde(jornada, new MotorElegibilidade(), new AnalisadorConcentracaoSacado());

    @Test
    void selecionaPorVencimentoEIudEConcentraSomenteOValorSelecionado() {
        var lote = List.of(item(IUD_3, SACADO, AMANHA, "20.00"), item(IUD_6, FILIAL, DATA_COMERCIAL.minusDays(1), "10.00"),
                item(IUD_1, SACADO, AMANHA.plusDays(1), "60.01"), ausente(IUD_4),
                item(IUD_2, FILIAL, AMANHA, "20.00"), item(IUD_5, FILIAL, DATA_COMERCIAL, "200.00"));

        var resultado = (Calculada) selecionar(lote, 7, "999.00").valor();

        assertThat(resultado.escopo()).isEqualTo(new EscopoSelecao("agenda", "carteira", SACADOR, REFERENCIA,
                VersaoFotografia.VERSIONADA, DATA_COMERCIAL, List.of(IUD_1, IUD_2, IUD_3, IUD_4, IUD_5, IUD_6), 5, 7));
        assertThat(resultado.selecionadas()).extracting(Selecionada::iud).containsExactly(IUD_2, IUD_3, IUD_1);
        assertThat(resultado.exclusoes()).containsExactly(
                new Exclusao(IUD_4, MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()),
                new Exclusao(IUD_5, MotivoExclusao.INELEGIVEL, List.of(VENCIMENTO_NA_DATA_REFERENCIA)),
                new Exclusao(IUD_6, MotivoExclusao.INELEGIVEL, List.of(VENCIMENTO_ANTERIOR_A_REFERENCIA)));
        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("100.01"));
        assertThat(resultado.concentracao().grupos()).containsExactly(
                new ConcentracaoSacado(SACADO, new BigDecimal("80.01"), 2, new BigDecimal("80.00")),
                new ConcentracaoSacado(FILIAL, new BigDecimal("20.00"), 1, new BigDecimal("20.00")));
        assertThat(selecionar(lote.reversed(), 7, "999.00")).isEqualTo(new Busca<>(EstadoBusca.ENCONTRADO, resultado));
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void nominalIndeterminadoBloqueiaSelecaoEConcentracaoEPreservaOsMotivos() {
        var lote = List.of(ausente(IUD_3), item(IUD_2, FILIAL, AMANHA, "10.00"),
                item(IUD_1, SACADO, DATA_COMERCIAL, "0.00"));

        var resultado = selecionar(lote, 2, "10.00");

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor()).isInstanceOfSatisfying(Indeterminada.class, selecao -> {
            assertThat(selecao.escopo().quantidadeEncontrada()).isEqualTo(2);
            assertThat(selecao.exclusoes()).containsExactly(
                    new Exclusao(IUD_1, MotivoExclusao.INDETERMINADO,
                            List.of(VALOR_NOMINAL_NAO_POSITIVO, VENCIMENTO_NA_DATA_REFERENCIA)),
                    new Exclusao(IUD_3, MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()));
        });
    }

    @Test
    void listaResolvidaSemCandidatasProduzNominalZeroSemGrupos() {
        var lote = List.of(ausente(IUD_2), item(IUD_1, SACADO, DATA_COMERCIAL, "25.00"));

        var resultado = (Calculada) selecionar(lote, 2, "40.00").valor();

        assertThat(resultado.selecionadas()).isEmpty();
        assertThat(resultado.exclusoes()).hasSize(2);
        assertThat(resultado.escopo().iudsSolicitados()).containsExactly(IUD_1, IUD_2);
        assertThat(resultado.escopo().quantidadeEncontrada()).isEqualTo(1);
        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("0.00"));
        assertThat(resultado.concentracao().grupos()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = EstadoBusca.class, names = "ENCONTRADO", mode = EnumSource.Mode.EXCLUDE)
    void preservaEstadoDaJornadaSemOferecerSelecao(EstadoBusca estado) {
        var iuds = List.of(IUD_1);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES)).thenReturn(new Busca<>(estado, null));

        assertThat(servico.selecionar(RECIBO, SACADOR, iuds, LIMITES)).isEqualTo(new Busca<>(estado, null));
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
    }

    @Test
    void propagaFalhaTipadaDaConsultaSemRepeticao() {
        var iuds = List.of(IUD_1);
        var falha = new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES)).thenThrow(falha);

        assertThatThrownBy(() -> servico.selecionar(RECIBO, SACADOR, iuds, LIMITES)).isSameAs(falha);
        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    @Test
    void disponibilizaSelecaoSomenteNoPerfilLocal() {
        var contexto = new ApplicationContextRunner().withUserConfiguration(ConfiguracaoElegibilidade.class)
                .withBean(ServicoConsultaRecebiveis.class, () -> mock(ServicoConsultaRecebiveis.class))
                .withBean(ServicoJornadaRde.class, () -> jornada);
        contexto.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .run(ctx -> assertThat(ctx).hasSingleBean(ServicoSelecaoNominalRde.class));
        contexto.run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(ServicoSelecaoNominalRde.class));
    }

    private Busca<SelecaoNominal> selecionar(List<ConsultaIud> consultas, long quantidadeNaCarteira, String totalNaCarteira) {
        var iuds = consultas.stream().map(ConsultaIud::iud).toList();
        var fotografia = new Fotografia(REFERENCIA, REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA);
        var carteira = new ResumoCarteira("agenda", "carteira", SACADOR, quantidadeNaCarteira, 1,
                new BigDecimal(totalNaCarteira), MEDIDAS, fotografia);
        when(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES))
                .thenReturn(new Busca<>(EstadoBusca.ENCONTRADO, new FotografiaConsultadaPorIuds(carteira, consultas)));

        var resultado = servico.selecionar(RECIBO, SACADOR, iuds, LIMITES);

        verify(jornada).consultarFotografiaPorIuds(RECIBO, SACADOR, iuds, LIMITES);
        return resultado;
    }

    private static ConsultaIud item(String iud, String sacado, LocalDate vencimento, String nominal) {
        var valor = new BigDecimal(nominal);
        var unidade = new Unidade(vencimento, 1, valor, MEDIDAS);
        return consulta(iud, List.of(new Duplicata(iud, sacado, valor, unidade, MEDIDAS)));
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
}
