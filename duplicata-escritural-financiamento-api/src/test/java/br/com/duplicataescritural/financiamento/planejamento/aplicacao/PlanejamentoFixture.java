package br.com.duplicataescritural.financiamento.planejamento.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.LongSupplier;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof.REGIME_GERAL_PJ;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class PlanejamentoFixture {
    static final Recibo RECIBO = new Recibo("processamento");
    static final String AGENDA = "agenda";
    static final String CARTEIRA = "carteira";
    static final String SACADOR = "00TESTE0000100";
    static final String SACADO_A = "00TESTE1000100";
    static final String SACADO_B = "00TESTE1000200";
    static final String SACADO_C = "00TESTE3000100";
    static final Instant REFERENCIA = Instant.parse("2026-06-11T02:59:59Z");
    static final LocalDate DATA_COMERCIAL = LocalDate.of(2026, 6, 10);
    static final Paginacao PRIMEIRA = new Paginacao(1, 25);
    static final Medida DESCONHECIDA = new Medida(EstadoMedida.DESCONHECIDO, null);
    static final MedidasFinanceiras DESCONHECIDAS =
            new MedidasFinanceiras(DESCONHECIDA, DESCONHECIDA, DESCONHECIDA, DESCONHECIDA);
    static final Duplicata A_300 = duplicata(1, SACADO_A, "300.00", 30);
    static final Duplicata A_200 = duplicata(2, SACADO_A, "200.00", 30);
    static final Duplicata B_100 = duplicata(3, SACADO_B, "100.00", 30);
    static final Duplicata C_100 = duplicata(4, SACADO_C, "100.00", 30);
    static final Duplicata FORA_DO_LOTE = duplicata(5, SACADO_C, "200.02", 30);
    private static final Duplicata VENCIDA = duplicata(6, SACADO_C, "50.00", -1);

    final GatewayRde gateway = mock(GatewayRde.class);
    private final ServicoJornadaRde jornada = new ServicoJornadaRde(gateway);
    private final ServicoSelecaoNominalRde selecao =
            new ServicoSelecaoNominalRde(jornada, new MotorElegibilidade(), new AnalisadorConcentracaoSacado());
    private final Fotografia fotografia;

    PlanejamentoFixture(Duplicata... itens) {
        this(REFERENCIA, itens);
    }

    PlanejamentoFixture(Instant referencia, Duplicata... itens) {
        fotografia = new Fotografia(referencia, referencia.plusSeconds(1), VersaoFotografia.VERSIONADA);
        configurar(gateway, RECIBO.idProcessamento(), SACADOR, fotografia, List.of(itens));
    }

    private static void configurar(GatewayRde gateway, String recibo, String sacador, Fotografia fotografia,
            List<Duplicata> duplicatas) {
        var total = duplicatas.stream().map(Duplicata::valorFace).reduce(BigDecimal.ZERO, BigDecimal::add);
        var sacados = duplicatas.stream().map(Duplicata::cnpjSacado).distinct().toList();
        var carteira = new Carteira(CARTEIRA, sacador, duplicatas.size(), sacados);
        when(gateway.listarAgendas(PRIMEIRA)).thenReturn(pagina(
                List.of(new Agenda(AGENDA, recibo, "Agenda fictícia", EstadoAgenda.DISPONIVEL, fotografia.referenciaEm())), fotografia));
        when(gateway.consultarAgenda(AGENDA, PRIMEIRA))
                .thenReturn(new DetalheAgenda(AGENDA, recibo, "Agenda fictícia", pagina(List.of(carteira), fotografia)));
        when(gateway.consultarCarteira(AGENDA, CARTEIRA)).thenReturn(new ResumoCarteira(
                AGENDA, CARTEIRA, sacador, duplicatas.size(), duplicatas.size(), total, DESCONHECIDAS, fotografia));
        for (var item : duplicatas) {
            when(gateway.consultarDuplicata(AGENDA, CARTEIRA, item.iud(), null, PRIMEIRA))
                    .thenReturn(new BuscaDuplicata(pagina(List.of(item), fotografia), fotografia));
        }
    }

    static PlanejamentoFixture painel(Duplicata quartoItem) {
        return new PlanejamentoFixture(A_300, A_200, B_100, quartoItem, FORA_DO_LOTE);
    }

    public static List<String> iudsPainel() {
        return List.of(A_300.iud(), A_200.iud(), B_100.iud(), C_100.iud());
    }

    public static void configurarPainel(GatewayRde gateway, String recibo, String sacador, boolean saldoDesconhecido) {
        var quarto = saldoDesconhecido
                ? new Duplicata(C_100.iud(), C_100.cnpjSacado(), C_100.valorFace(), C_100.unidade(), DESCONHECIDAS)
                : C_100;
        configurar(gateway, recibo, sacador, new Fotografia(REFERENCIA, REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA),
                List.of(A_300, A_200, B_100, quarto, FORA_DO_LOTE));
    }

    public static String configurarPainelComInelegivel(GatewayRde gateway, String recibo, String sacador) {
        configurar(gateway, recibo, sacador, new Fotografia(REFERENCIA, REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA),
                List.of(A_300, A_200, B_100, C_100, FORA_DO_LOTE, VENCIDA));
        return VENCIDA.iud();
    }

    ServicoPlanejamentoFinanciamento servico() {
        return new ServicoPlanejamentoFinanciamento(jornada, selecao);
    }

    ServicoPlanejamentoFinanciamento servico(LongSupplier nanos) {
        return new ServicoPlanejamentoFinanciamento(jornada, selecao, nanos);
    }

    void responderPorIud(String iud, List<Duplicata> itens) {
        when(gateway.consultarDuplicata(AGENDA, CARTEIRA, iud, null, PRIMEIRA))
                .thenReturn(new BuscaDuplicata(pagina(itens, fotografia), fotografia));
    }

    private static <T> Pagina<T> pagina(List<T> itens, Fotografia fotografia) {
        return new Pagina<>(itens, PRIMEIRA, itens.size(), itens.isEmpty() ? 0 : 1, fotografia.consultadaEm());
    }

    static Pedido pedido(String alvo, String concentracaoMaxima, int prazo) {
        return new Pedido(new BigDecimal(alvo), BigDecimal.ZERO,
                new PremissasCustos(REGIME_GERAL_PJ, Optional.of(new BigDecimal("10.00"))),
                Optional.of(new BigDecimal(concentracaoMaxima)), OptionalInt.of(prazo));
    }

    static Duplicata duplicata(int numero, String sacado, String nominal, int prazo) {
        String iud = String.format(Locale.ROOT, "%020d", numero);
        var valorFace = new BigDecimal(nominal);
        var unidade = new Unidade(DATA_COMERCIAL.plusDays(prazo), 1, valorFace, DESCONHECIDAS);
        var medidas = new MedidasFinanceiras(new Medida(EstadoMedida.COMPROVADO, valorFace), DESCONHECIDA,
                DESCONHECIDA, new Medida(EstadoMedida.COMPROVADO, BigDecimal.ZERO));
        return new Duplicata(iud, sacado, valorFace, unidade, medidas);
    }
}
