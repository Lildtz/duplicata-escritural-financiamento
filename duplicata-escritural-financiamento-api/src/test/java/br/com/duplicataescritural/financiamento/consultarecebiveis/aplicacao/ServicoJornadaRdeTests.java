package br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import org.junit.jupiter.api.Test;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServicoJornadaRdeTests {
    private static final Instant REFERENCIA = Instant.parse("2026-12-09T00:00:00Z");
    private static final String SACADOR = "12ABC34501DE35";
    private static final String FINANCIADOR = "11222333000181";
    private static final String IUD = "00000000000000000001";
    private static final Recibo RECIBO = new Recibo("processo");
    private static final Paginacao PRIMEIRA = new Paginacao(1, 1);
    private static final Paginacao SEGUNDA = new Paginacao(2, 1);
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(3), Duration.ofSeconds(1), 8, 1);

    private final GatewayRde gateway = mock(GatewayRde.class);
    private final AtomicLong nanos = new AtomicLong();
    private final ServicoJornadaRde jornada = new ServicoJornadaRde(gateway, nanos::get,
            duracao -> nanos.addAndGet(duracao.toNanos()));

    @Test
    void resultadoIndeterminadoDeSubmissaoPropagaSemRepeticaoNemBusca() {
        var solicitacao = new SolicitacaoAgenda("opt-in", SACADOR, "Agenda", true, null, null, null, null);
        var falha = new FalhaRegistradora(TIMEOUT, true);
        when(gateway.solicitarAgenda(solicitacao)).thenThrow(falha);
        assertThatThrownBy(() -> jornada.solicitarAgenda(solicitacao)).isSameAs(falha);
        verify(gateway).solicitarAgenda(solicitacao);
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void acompanhaAtePrazoSemIniciarLeituraNoLimiteERetomaComMesmoRecibo() {
        var pendente = new ProcessamentoAgenda("processo", EstadoProcessamentoAgenda.PROCESSANDO, REFERENCIA, REFERENCIA);
        var concluido = new ProcessamentoAgenda("processo", EstadoProcessamentoAgenda.CONCLUIDO, REFERENCIA, REFERENCIA);
        when(gateway.consultarProcessamentoAgenda("processo")).thenReturn(pendente, pendente, pendente, concluido);

        assertThat(jornada.acompanharAgenda(RECIBO, LIMITES))
                .isEqualTo(new Acompanhamento<>(RECIBO, EstadoAcompanhamento.LIMITE_ATINGIDO, pendente));
        assertThat(jornada.acompanharAgenda(RECIBO, LIMITES))
                .isEqualTo(new Acompanhamento<>(RECIBO, EstadoAcompanhamento.TERMINAL, concluido));
        verify(gateway, times(4)).consultarProcessamentoAgenda("processo");
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void tetoDeConsultasInterrompePollingAntesDaEspera() {
        var pendente = new ProcessamentoAgenda("processo", EstadoProcessamentoAgenda.PROCESSANDO, REFERENCIA, REFERENCIA);
        when(gateway.consultarProcessamentoAgenda("processo")).thenReturn(pendente);
        var umaConsulta = new Limites(LIMITES.prazo(), LIMITES.intervalo(), 1, 1);

        assertThat(jornada.acompanharAgenda(RECIBO, umaConsulta).estado()).isEqualTo(EstadoAcompanhamento.LIMITE_ATINGIDO);
        assertThat(nanos.get()).isZero();
        verify(gateway).consultarProcessamentoAgenda("processo");
    }

    @Test
    void distingueProcessamentoNaoVisivelDeRejeicaoTerminal() {
        var rejeitado = new ProcessamentoOptIn("processo", TipoComandoOptIn.OPT_IN, EstadoComandoOptIn.REJEITADO,
                REFERENCIA, REFERENCIA, null, MotivoComandoOptIn.ANUENCIA_NAO_VALIDADA);
        when(gateway.consultarProcessamentoOptIn("processo")).thenReturn(Optional.empty()).thenReturn(Optional.of(rejeitado));

        assertThat(jornada.acompanharOptIn(RECIBO, LIMITES).estado()).isEqualTo(EstadoAcompanhamento.NAO_VISIVEL);
        assertThat(jornada.acompanharOptIn(RECIBO, LIMITES))
                .isEqualTo(new Acompanhamento<>(RECIBO, EstadoAcompanhamento.TERMINAL, rejeitado));
        assertThat(nanos.get()).isZero();
    }

    @Test
    void rejeitaReciboDeOutroComandoEOpcaoDeCancelamentoDoOptInErrado() {
        var concluido = new ProcessamentoOptIn("processo", TipoComandoOptIn.OPT_OUT_FINANCIADOR,
                EstadoComandoOptIn.CONCLUIDO, REFERENCIA, REFERENCIA, "outro-opt-in", null);
        when(gateway.consultarProcessamentoOptIn("processo")).thenReturn(Optional.of(concluido));
        incompativel(() -> jornada.acompanharOptIn(RECIBO, LIMITES));
        incompativel(() -> jornada.acompanharOptOut(RECIBO, "opt-in-esperado", LIMITES));
    }

    @Test
    void optInPaginadoBuscaPeloIdentificadorExatoComCnpjCompleto() {
        var outro = new OptIn("outro-opt-in", "mesmo-codigo", null, EstadoOptIn.APROVADO_SACADOR, null, null);
        var esperado = new OptIn("opt-in", "mesmo-codigo", null, EstadoOptIn.PENDENTE_APROVACAO, null, null);
        when(gateway.consultarOptIns(FINANCIADOR, SACADOR, PRIMEIRA)).thenReturn(pagina(outro, PRIMEIRA, 2));
        when(gateway.consultarOptIns(FINANCIADOR, SACADOR, SEGUNDA)).thenReturn(pagina(esperado, SEGUNDA, 2));

        assertThat(jornada.localizarOptIn(FINANCIADOR, SACADOR, "opt-in", LIMITES).valor()).isEqualTo(esperado);
    }

    @Test
    void encadeiaSegundaPaginaEPreservaFotografiaSemRecalcularMedidas() {
        listagemEDetalhe("processo", SACADOR);
        var carteira = resumo();
        var buscaIud = buscaIud(REFERENCIA, VersaoFotografia.VERSIONADA);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(carteira);
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(buscaIud);

        assertThat(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES))
                .isEqualTo(new Busca<>(EstadoBusca.ENCONTRADO, new FotografiaConsultada(carteira, buscaIud)));
    }

    @Test
    void limiteDePaginasEsgotaSemExporFotografiaParcial() {
        listagemEDetalhe("processo", SACADOR);
        var soUmaPagina = new Limites(LIMITES.prazo(), LIMITES.intervalo(), 1, 1);
        assertThat(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, soUmaPagina))
                .isEqualTo(new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null));
        verify(gateway).listarAgendas(PRIMEIRA);
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void detalheDeOutroProcessamentoOuSacadorBloqueiaAConsulta() {
        listagemEDetalhe("outra-referencia", SACADOR);
        incompativel(() -> jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES));
        listagemEDetalhe("processo", "12ABC34501DF16");
        incompativel(() -> jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES));
        verify(gateway, never()).consultarCarteira(anyString(), anyString());
    }

    @Test
    void rejeitaFotografiasDeReferenciasOuVersoesDiferentes() {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(
                buscaIud(REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA), buscaIud(REFERENCIA, VersaoFotografia.LEGADA));

        incompativel(() -> jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES));
        incompativel(() -> jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES));
    }

    @Test
    void propaga404DaUltimaLeituraSemRetornarResumoParcial() {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        var falha = new FalhaRegistradora(RECURSO_NAO_ENCONTRADO);
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenThrow(falha);

        assertThatThrownBy(() -> jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES)).isSameAs(falha);
        verify(gateway).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA);
    }

    private void listagemEDetalhe(String processoDetalhe, String cnpjDetalhe) {
        var outra = new Agenda("outra", "outro-processo", "Agenda", EstadoAgenda.DISPONIVEL, REFERENCIA);
        var agenda = new Agenda("agenda", "processo", "Agenda", EstadoAgenda.DISPONIVEL, REFERENCIA);
        when(gateway.listarAgendas(PRIMEIRA)).thenReturn(pagina(outra, PRIMEIRA, 2));
        when(gateway.listarAgendas(SEGUNDA)).thenReturn(pagina(agenda, SEGUNDA, 2));
        var carteira = new Carteira("carteira", cnpjDetalhe, 1, List.of());
        when(gateway.consultarAgenda("agenda", PRIMEIRA)).thenReturn(
                new DetalheAgenda("agenda", processoDetalhe, "Agenda", pagina(carteira, PRIMEIRA, 1)));
    }

    private static ResumoCarteira resumo() {
        var desconhecida = new Medida(EstadoMedida.DESCONHECIDO, null);
        var comprovada = new Medida(EstadoMedida.COMPROVADO, new BigDecimal("80.01"));
        var contraditoria = new Medida(EstadoMedida.CONTRADITORIO, null);
        return new ResumoCarteira("agenda", "carteira", SACADOR, 1, 1, new BigDecimal("100.01"),
                new MedidasFinanceiras(comprovada, desconhecida, desconhecida, contraditoria),
                new Fotografia(REFERENCIA, REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA));
    }

    private static BuscaDuplicata buscaIud(Instant referencia, VersaoFotografia versao) {
        return new BuscaDuplicata(new Pagina<>(List.of(), PRIMEIRA, 0, 0, REFERENCIA.plusSeconds(2)),
                new Fotografia(referencia, REFERENCIA.plusSeconds(2), versao));
    }

    private static <T> Pagina<T> pagina(T item, Paginacao paginacao, int total) {
        return new Pagina<>(List.of(item), paginacao, total, total, REFERENCIA);
    }

    private static void incompativel(Runnable chamada) {
        assertThatThrownBy(chamada::run).isInstanceOfSatisfying(FalhaRegistradora.class,
                falha -> assertThat(falha.motivo()).isEqualTo(RESPOSTA_INCOMPATIVEL));
    }
}
