package br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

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
    private static final String OUTRO_IUD = "00000000000000000002";
    private static final String TERCEIRO_IUD = "00000000000000000003";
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

    @ParameterizedTest
    @MethodSource("lotesInvalidos")
    void rejeitaLoteInvalidoAntesDeQualquerConsulta(List<String> lote) {
        assertThatThrownBy(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, lote, LIMITES))
                .isInstanceOfSatisfying(FalhaRegistradora.class,
                        falha -> assertThat(falha.motivo()).isEqualTo(PARAMETROS_INVALIDOS));
        verifyNoInteractions(gateway);
    }

    private static Stream<List<String>> lotesInvalidos() {
        return Stream.of(null, List.of(), List.of(IUD, IUD), Arrays.asList(IUD, null), List.of("123"),
                List.of("0000000000000000000A"), List.of(" " + IUD), iuds(11));
    }

    @Test
    void resolveUmaFotografiaEmOrdemComIudAusenteEUsaExatamenteOTetoDeConsultas() {
        listagemEDetalhe("processo", SACADOR);
        var carteira = resumo();
        var ausente = buscaIud(REFERENCIA, VersaoFotografia.VERSIONADA);
        var encontrado = encontrouIud(IUD);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(carteira);
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA)).thenReturn(ausente);
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(encontrado);

        var resultado = jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(OUTRO_IUD, IUD), comTeto(6));

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor().carteira()).isEqualTo(carteira);
        assertThat(resultado.valor().consultas()).containsExactly(new ConsultaIud(OUTRO_IUD, ausente),
                new ConsultaIud(IUD, encontrado));
        assertThatThrownBy(() -> resultado.valor().consultas().clear()).isInstanceOf(UnsupportedOperationException.class);
        var ordem = inOrder(gateway);
        ordem.verify(gateway).listarAgendas(PRIMEIRA);
        ordem.verify(gateway).listarAgendas(SEGUNDA);
        ordem.verify(gateway).consultarAgenda("agenda", PRIMEIRA);
        ordem.verify(gateway).consultarCarteira("agenda", "carteira");
        ordem.verify(gateway).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA);
        ordem.verify(gateway).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA);
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void aceitaDezIudsEmUmLoteMesmoQuandoNenhumPertenceAFotografia() {
        var lote = iuds(10);
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        var ausente = buscaIud(REFERENCIA, VersaoFotografia.VERSIONADA);
        when(gateway.consultarDuplicata(eq("agenda"), eq("carteira"), anyString(), isNull(), eq(PRIMEIRA)))
                .thenReturn(ausente);

        var resultado = jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, lote, comTeto(14));

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor().consultas()).containsExactlyElementsOf(
                lote.stream().map(iud -> new ConsultaIud(iud, ausente)).toList());
        verify(gateway, times(10)).consultarDuplicata(eq("agenda"), eq("carteira"), anyString(), isNull(), eq(PRIMEIRA));
    }

    @Test
    void esgotaOrcamentoGlobalEntreIudsSemEntregarResultadoParcial() {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(encontrouIud(IUD));

        assertThat(jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD, OUTRO_IUD), comTeto(5)))
                .isEqualTo(new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null));
        verify(gateway, never()).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void soEntregaLoteQuandoUltimaLeituraTerminaAntesDoPrazo(long nanosEmRelacaoAoPrazo) {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(encontrouIud(IUD));
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA)).thenAnswer(chamada -> {
            nanos.set(LIMITES.prazo().toNanos() + nanosEmRelacaoAoPrazo);
            return buscaIud(REFERENCIA, VersaoFotografia.VERSIONADA);
        });

        var resultado = jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD, OUTRO_IUD), LIMITES);

        if (nanosEmRelacaoAoPrazo < 0) {
            assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
            assertThat(resultado.valor().consultas()).hasSize(2);
        } else {
            assertThat(resultado).isEqualTo(new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null));
        }
    }

    @ParameterizedTest
    @EnumSource(value = FalhaRegistradora.Motivo.class, names = {"RECURSO_NAO_ENCONTRADO", "ACESSO_NEGADO", "TIMEOUT"})
    void propagaFalhaTipadaNoMeioDoLoteSemConsultarProximoIud(FalhaRegistradora.Motivo motivo) {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(encontrouIud(IUD));
        var falha = new FalhaRegistradora(motivo);
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA)).thenThrow(falha);

        assertThatThrownBy(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR,
                List.of(IUD, OUTRO_IUD, TERCEIRO_IUD), LIMITES)).isSameAs(falha);
        verify(gateway, never()).consultarDuplicata("agenda", "carteira", TERCEIRO_IUD, null, PRIMEIRA);
    }

    @Test
    void rejeitaSegundoResultadoVazioDeOutraReferenciaOuVersao() {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA)).thenReturn(encontrouIud(IUD));
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA)).thenReturn(
                buscaIud(REFERENCIA.plusSeconds(1), VersaoFotografia.VERSIONADA), buscaIud(REFERENCIA, VersaoFotografia.LEGADA));

        var lote = List.of(IUD, OUTRO_IUD);
        incompativel(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, lote, LIMITES));
        incompativel(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, lote, LIMITES));
    }

    @Test
    void rejeitaIudDivergenteOuMaisMembrosQueOCorrespondenteResumo() {
        listagemEDetalhe("processo", SACADOR);
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(resumo());
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA))
                .thenReturn(encontrouIud(OUTRO_IUD), encontrouIud(IUD));
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA)).thenReturn(encontrouIud(OUTRO_IUD));

        incompativel(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD), LIMITES));
        incompativel(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD, OUTRO_IUD), LIMITES));
    }

    @ParameterizedTest
    @CsvSource({"3, 40.01", "2, 39.99"})
    void rejeitaSomaAcimaDoResumoOuSomaInferiorComTodosOsMembros(int quantidadeCarteira, String nominalSegundoIud) {
        prepararLoteNominal(quantidadeCarteira, nominalSegundoIud);

        incompativel(() -> jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD, OUTRO_IUD), LIMITES));
    }

    @ParameterizedTest
    @CsvSource({"3, 39.99", "3, 40.00", "2, 40.00"})
    void aceitaSubtotalCompativelEIgualdadeNumericaComEscalasDiferentes(int quantidadeCarteira, String nominalSegundoIud) {
        prepararLoteNominal(quantidadeCarteira, nominalSegundoIud);

        var resultado = jornada.consultarFotografiaPorIuds(RECIBO, SACADOR, List.of(IUD, OUTRO_IUD), LIMITES);

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor().consultas()).hasSize(2);
    }

    private void prepararLoteNominal(int quantidadeCarteira, String nominalSegundoIud) {
        listagemEDetalhe("processo", SACADOR, quantidadeCarteira);
        var carteira = resumo(quantidadeCarteira, new BigDecimal("100.010"));
        when(gateway.consultarCarteira("agenda", "carteira")).thenReturn(carteira);
        when(gateway.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA))
                .thenReturn(encontrouIud(IUD, new BigDecimal("60.01")));
        when(gateway.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA))
                .thenReturn(encontrouIud(OUTRO_IUD, new BigDecimal(nominalSegundoIud)));
    }

    private static List<String> iuds(int quantidade) {
        return IntStream.rangeClosed(1, quantidade).mapToObj(numero -> "0".repeat(18) + (numero < 10 ? "0" : "") + numero)
                .toList();
    }

    private static Limites comTeto(int maxConsultas) {
        return new Limites(LIMITES.prazo(), LIMITES.intervalo(), maxConsultas, LIMITES.tamanhoPagina());
    }

    private static BuscaDuplicata encontrouIud(String iud) {
        return encontrouIud(iud, resumo().valorNominalTotal());
    }

    private static BuscaDuplicata encontrouIud(String iud, BigDecimal valorFace) {
        var medidas = resumo().medidas();
        var unidade = new Unidade(LocalDate.of(2027, 1, 1), 1, valorFace, medidas);
        var item = new Duplicata(iud, "11222333000181", valorFace, unidade, medidas);
        var consultadaEm = REFERENCIA.plusSeconds(2);
        return new BuscaDuplicata(new Pagina<>(List.of(item), PRIMEIRA, 1, 1, consultadaEm),
                new Fotografia(REFERENCIA, consultadaEm, VersaoFotografia.VERSIONADA));
    }

    private void listagemEDetalhe(String processoDetalhe, String cnpjDetalhe) {
        listagemEDetalhe(processoDetalhe, cnpjDetalhe, 1);
    }

    private void listagemEDetalhe(String processoDetalhe, String cnpjDetalhe, int quantidadeCarteira) {
        var outra = new Agenda("outra", "outro-processo", "Agenda", EstadoAgenda.DISPONIVEL, REFERENCIA);
        var agenda = new Agenda("agenda", "processo", "Agenda", EstadoAgenda.DISPONIVEL, REFERENCIA);
        when(gateway.listarAgendas(PRIMEIRA)).thenReturn(pagina(outra, PRIMEIRA, 2));
        when(gateway.listarAgendas(SEGUNDA)).thenReturn(pagina(agenda, SEGUNDA, 2));
        var carteira = new Carteira("carteira", cnpjDetalhe, quantidadeCarteira, List.of());
        when(gateway.consultarAgenda("agenda", PRIMEIRA)).thenReturn(
                new DetalheAgenda("agenda", processoDetalhe, "Agenda", pagina(carteira, PRIMEIRA, 1)));
    }

    private static ResumoCarteira resumo() {
        return resumo(1, new BigDecimal("100.01"));
    }

    private static ResumoCarteira resumo(int quantidadeCarteira, BigDecimal valorNominal) {
        var desconhecida = new Medida(EstadoMedida.DESCONHECIDO, null);
        var comprovada = new Medida(EstadoMedida.COMPROVADO, new BigDecimal("80.01"));
        var contraditoria = new Medida(EstadoMedida.CONTRADITORIO, null);
        return new ResumoCarteira("agenda", "carteira", SACADOR, quantidadeCarteira, quantidadeCarteira, valorNominal,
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
