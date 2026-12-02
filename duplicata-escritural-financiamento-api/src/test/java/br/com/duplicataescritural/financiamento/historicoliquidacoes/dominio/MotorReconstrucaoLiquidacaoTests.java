package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Estorno;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Liquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Movimento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.ProjecaoFinanceira;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class MotorReconstrucaoLiquidacaoTests {
    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final String CNPJ_SACADOR = "11222333000181";
    private static final String CNPJ_SACADO = "12ABC34501DE35";
    private static final UUID ID_DUPLICATA = new UUID(0, 1);
    private static final Referencia REFERENCIA = new Referencia(ORIGEM, ID_DUPLICATA, CNPJ_SACADOR);
    private static final LocalDate INICIO = LocalDate.of(2030, 1, 1);
    private static final LocalDate VENCIMENTO = INICIO.plusDays(9);
    private static final Instant CONHECIMENTO = Instant.parse("2030-01-15T12:00:00Z");
    private static final Cortes CORTES = new Cortes(VENCIMENTO.plusDays(5), CONHECIMENTO);
    private static final ObrigacaoLiquidacao OBRIGACAO = obrigacao(CNPJ_SACADO, new BigDecimal("100"));

    private final MotorReconstrucaoLiquidacao motor = new MotorReconstrucaoLiquidacao();

    @Test
    void projetaObrigacaoSemMovimentosEmAbertoNaDataDeInicio() {
        var cortes = new Cortes(INICIO, CONHECIMENTO);
        var resultado = motor.reconstruir(OBRIGACAO, List.of(), cortes);

        assertThat(resultado.obrigacao()).isEqualTo(REFERENCIA);
        assertThat(resultado.cortes()).isEqualTo(cortes);
        assertPosicao(resultado, "0.00", "100.00", EM_ABERTO);
    }

    @ParameterizedTest
    @CsvSource({"40.00,60.00,PARCIALMENTE_LIQUIDADA", "100.00,0.00,LIQUIDADA"})
    void projetaLiquidacaoParcialOuTotal(String valor, String saldo, SituacaoPagamento situacao) {
        assertPosicao(reconstruir(liquidacao("L1", valor, VENCIMENTO)), valor, saldo, situacao);
    }

    @Test
    void somaParcelasComPrecisaoEmCentavos() {
        var obrigacao = obrigacao(CNPJ_SACADO, new BigDecimal("0.30"));
        var resultado = motor.reconstruir(obrigacao,
                List.of(liquidacao("L1", "0.1", INICIO), liquidacao("L2", "0.200", VENCIMENTO)), CORTES);

        assertPosicao(resultado, "0.30", "0.00", LIQUIDADA);
    }

    @Test
    void rejeitaExcessoDePrincipalMesmoSeUmEstornoPosteriorRecompuserOSaldo() {
        var primeira = liquidacao("L1", "70", INICIO);
        var segunda = liquidacao("L2", "30.01", VENCIMENTO);
        var estorno = estorno("E1", "0.01", VENCIMENTO.plusDays(1), "L2");

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(primeira, segunda, estorno))
                .withMessageContaining("ultrapassa o principal exigível");
    }

    @ParameterizedTest
    @CsvSource({"60,20,40.00,60.00,PARCIALMENTE_LIQUIDADA", "60,60,0.00,100.00,EM_ABERTO",
            "100,20,80.00,20.00,PARCIALMENTE_LIQUIDADA", "100,100,0.00,100.00,EM_ABERTO"})
    void projetaEstornoParcialOuTotalInclusiveAposQuitacao(String liquidado, String estornado, String amortizado,
            String saldo, SituacaoPagamento situacao) {
        var liquidacao = liquidacao("L1", liquidado, VENCIMENTO);
        var estorno = estorno("E1", estornado, VENCIMENTO.plusDays(1), "L1");

        assertPosicao(reconstruir(liquidacao, estorno), amortizado, saldo, situacao);
    }

    @Test
    void reconstituiNovaQuitacaoEmQualquerPermutacaoDosTresMovimentos() {
        var liquidacao = liquidacao("L1", "100", VENCIMENTO);
        var estorno = estorno("E1", "40", VENCIMENTO.plusDays(1), "L1");
        var novaLiquidacao = liquidacao("L2", "40", VENCIMENTO.plusDays(2));
        var esperada = reconstruir(liquidacao, estorno, novaLiquidacao);

        assertPosicao(esperada, "100.00", "0.00", LIQUIDADA);
        assertThat(reconstruir(liquidacao, novaLiquidacao, estorno)).isEqualTo(esperada);
        assertThat(reconstruir(estorno, liquidacao, novaLiquidacao)).isEqualTo(esperada);
        assertThat(reconstruir(estorno, novaLiquidacao, liquidacao)).isEqualTo(esperada);
        assertThat(reconstruir(novaLiquidacao, liquidacao, estorno)).isEqualTo(esperada);
        assertThat(reconstruir(novaLiquidacao, estorno, liquidacao)).isEqualTo(esperada);
    }

    @Test
    void rejeitaEstornosCumulativosAcimaDoReversivelDaLiquidacaoOriginal() {
        var primeira = liquidacao("L1", "40", INICIO);
        var segunda = liquidacao("L2", "50", VENCIMENTO);
        var estornoParcial = estorno("E1", "25", VENCIMENTO.plusDays(1), "L1");
        var estornoExcedente = estorno("E2", "15.01", VENCIMENTO.plusDays(2), "L1");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> reconstruir(primeira, segunda, estornoParcial, estornoExcedente))
                .withMessageContaining("ultrapassa o valor reversível");
    }

    @Test
    void rejeitaLiquidacaoOriginalDeOutraDuplicata() {
        var outraDuplicata = new Referencia(ORIGEM, new UUID(0, 2), CNPJ_SACADOR);
        var liquidacao = new Liquidacao(new Movimento(chave("L1"), outraDuplicata, new BigDecimal("100"),
                VENCIMENTO, CONHECIMENTO, null));
        var estorno = estorno("E1", "10", VENCIMENTO.plusDays(1), "L1");

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao, estorno))
                .withMessageContaining("vinculado a outra obrigação");
    }

    @Test
    void rejeitaMovimentoDeOutraOrigemOuDeFilialComMesmoUuid() {
        var referencias = List.of(new Referencia("OUTRA_ORIGEM", ID_DUPLICATA, CNPJ_SACADOR),
                new Referencia(ORIGEM, ID_DUPLICATA, "11222333000262"));

        for (var referencia : referencias) {
            var liquidacao = new Liquidacao(new Movimento(chave("L1"), referencia, new BigDecimal("100"),
                    VENCIMENTO, CONHECIMENTO, null));
            assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao))
                    .withMessageContaining("vinculado a outra obrigação");
        }
    }

    @Test
    void rejeitaEstornoOrfao() {
        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(estorno("E1", "10", VENCIMENTO, "L1")))
                .withMessageContaining("Liquidação original ausente");
    }

    @ParameterizedTest
    @ValueSource(strings = {"E1", "E2"})
    void rejeitaEstornoQueReferenciaOutroEstornoOuAPropriaChave(String referencia) {
        var liquidacao = liquidacao("L1", "100", INICIO);
        var primeiro = estorno("E1", "20", VENCIMENTO, "L1");
        var invalido = estorno("E2", "10", VENCIMENTO.plusDays(1), referencia);

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao, primeiro, invalido))
                .withMessageContaining("Liquidação original ausente");
    }

    @ParameterizedTest
    @CsvSource({"0,1", "6,0", "2,0"})
    void rejeitaLiquidacaoOriginalInvisivelOuPosteriorAoEstorno(int diasEfetivos, int segundosDepoisDoCorte) {
        var liquidacao = new Liquidacao(movimento("L1", "100", VENCIMENTO.plusDays(diasEfetivos),
                CONHECIMENTO.plusSeconds(segundosDepoisDoCorte), null));
        var estorno = estorno("E1", "10", VENCIMENTO.plusDays(1), "L1");

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao, estorno))
                .withMessageContaining("ausente nos cortes ou posterior ao estorno");
    }

    @Test
    void deduplicaLiquidacaoEEstornoAntesDeValidarSequencia() {
        var liquidacao = liquidacao("L1", "75", VENCIMENTO);
        var estorno = estorno("E1", "25", VENCIMENTO.plusDays(1), "L1");

        assertPosicao(reconstruir(estorno, liquidacao, estorno, liquidacao), "50.00", "50.00", PARCIALMENTE_LIQUIDADA);
    }

    @Test
    void usaAOrigemComoParteDaChaveDoEvento() {
        var primeira = liquidacao("L1", "40", INICIO);
        var segunda = new Liquidacao(new Movimento(new Chave("OUTRA_FONTE", "L1"), REFERENCIA,
                new BigDecimal("60"), VENCIMENTO, CONHECIMENTO, null));
        var estorno = estorno("E1", "40", VENCIMENTO.plusDays(1), "L1");

        assertPosicao(reconstruir(primeira, segunda, estorno), "60.00", "40.00", PARCIALMENTE_LIQUIDADA);
    }

    @Test
    void consomeSomenteOReversivelDaOrigemReferenciadaEmQualquerOrdemDeEntrada() {
        var primeira = liquidacao("L1", "40", INICIO);
        var chaveOutraOrigem = new Chave("OUTRA_FONTE", "L1");
        var segunda = new Liquidacao(new Movimento(chaveOutraOrigem, REFERENCIA, new BigDecimal("60"),
                VENCIMENTO, CONHECIMENTO, null));
        var estorno = estorno("E1", "40", VENCIMENTO.plusDays(1), "L1");
        var permutacoes = List.of(List.of(primeira, segunda, estorno), List.of(primeira, estorno, segunda),
                List.of(segunda, primeira, estorno), List.of(segunda, estorno, primeira),
                List.of(estorno, primeira, segunda), List.of(estorno, segunda, primeira));

        for (var eventos : permutacoes) {
            assertPosicao(motor.reconstruir(OBRIGACAO, eventos, CORTES), "60.00", "40.00", PARCIALMENTE_LIQUIDADA);
        }

        var estornoExcedente = estorno("E2", "0.01", VENCIMENTO.plusDays(2), "L1");
        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(estorno, segunda, estornoExcedente, primeira))
                .withMessageContaining("Estorno ultrapassa o valor reversível");

        var estornoOutraOrigem = new Estorno(movimento("E3", "60", VENCIMENTO.plusDays(2), CONHECIMENTO, null),
                chaveOutraOrigem);
        assertPosicao(reconstruir(estornoOutraOrigem, estorno, segunda, primeira), "0.00", "100.00", EM_ABERTO);
    }

    @Test
    void rejeitaMesmaChaveComConteudoDivergenteMesmoQuandoUmaVersaoFicaForaDosCortes() {
        var original = liquidacao("L1", "40", VENCIMENTO);
        var divergente = new Liquidacao(movimento("L1", "50", VENCIMENTO, CONHECIMENTO.plusNanos(1), null));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(original, divergente))
                .withMessageContaining("Conflito de idempotência");
        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(divergente, original))
                .withMessageContaining("Conflito de idempotência");
    }

    @Test
    void trataRepresentacoesMonetariasEquivalentesComoReenvio() {
        var primeira = liquidacao("L1", "40.0", VENCIMENTO);
        var reenvio = liquidacao("L1", "40.00", VENCIMENTO);

        assertPosicao(reconstruir(primeira, reenvio), "40.00", "60.00", PARCIALMENTE_LIQUIDADA);
    }

    @Test
    void identificaConflitoMesmoSeAMesmaChaveForVinculadaAOutraObrigacao() {
        var outraDuplicata = new Referencia(ORIGEM, new UUID(0, 2), CNPJ_SACADOR);
        var original = liquidacao("L1", "40", VENCIMENTO);
        var divergente = new Liquidacao(new Movimento(chave("L1"), outraDuplicata, new BigDecimal("40"),
                VENCIMENTO, CONHECIMENTO, null));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(divergente, original))
                .withMessageContaining("Conflito de idempotência");
    }

    @Test
    void excluiEstornoEfetivoAposOCorteMesmoQuandoJaRegistrado() {
        var liquidacao = liquidacao("L1", "100", VENCIMENTO);
        var estorno = estorno("E1", "10", CORTES.efetividade().plusDays(1), "L1");

        assertPosicao(reconstruir(estorno, liquidacao), "100.00", "0.00", LIQUIDADA);
    }

    @Test
    void incluiLimitesDosDoisCortesEReconstituiPagamentoNoVencimentoRegistradoDepois() {
        var pagamento = new Liquidacao(movimento("L1", "100", VENCIMENTO, CONHECIMENTO, null));
        var eventos = List.of(pagamento);

        var antesDoRegistro = motor.reconstruir(OBRIGACAO, eventos, new Cortes(VENCIMENTO, CONHECIMENTO.minusNanos(1)));
        var noRegistro = motor.reconstruir(OBRIGACAO, eventos, new Cortes(VENCIMENTO, CONHECIMENTO));
        var antesDaEfetividade = motor.reconstruir(OBRIGACAO, eventos, new Cortes(VENCIMENTO.minusDays(1), CONHECIMENTO));

        assertPosicao(antesDoRegistro, "0.00", "100.00", EM_ABERTO);
        assertPosicao(noRegistro, "100.00", "0.00", LIQUIDADA);
        assertPosicao(antesDaEfetividade, "0.00", "100.00", EM_ABERTO);
    }

    @Test
    void usaSequenciaEfetivaDaOrigemParaMovimentosNoMesmoDia() {
        var liquidacao = new Liquidacao(movimento("L1", "100", VENCIMENTO, CONHECIMENTO, 10L));
        var estorno = new Estorno(movimento("E1", "40", VENCIMENTO, CONHECIMENTO, 20L), chave("L1"));
        var reposicao = new Liquidacao(movimento("L2", "40", VENCIMENTO, CONHECIMENTO, 30L));

        assertPosicao(reconstruir(reposicao, estorno, liquidacao), "100.00", "0.00", LIQUIDADA);
    }

    @Test
    void rejeitaEstornoComSequenciaAnteriorALiquidacaoNoMesmoDiaEmQualquerOrdemDeEntrada() {
        var liquidacao = new Liquidacao(movimento("L1", "100", VENCIMENTO, CONHECIMENTO, 2L));
        var estorno = new Estorno(movimento("E1", "40", VENCIMENTO, CONHECIMENTO, 1L), chave("L1"));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao, estorno))
                .withMessageContaining("Liquidação original ausente nos cortes ou posterior ao estorno");
        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(estorno, liquidacao))
                .withMessageContaining("Liquidação original ausente nos cortes ou posterior ao estorno");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 1)
    void rejeitaSequenciaAusenteOuRepetidaQuandoHaDoisMovimentosNaData(Long sequencia) {
        var primeira = new Liquidacao(movimento("L1", "40", VENCIMENTO, CONHECIMENTO, 1L));
        var segunda = new Liquidacao(movimento("L2", "60", VENCIMENTO, CONHECIMENTO, sequencia));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(segunda, primeira))
                .withMessageContaining("Sequência ambígua");
    }

    @Test
    void rejeitaSequenciasDeOrigensDiferentesNaMesmaData() {
        var primeira = new Liquidacao(movimento("L1", "40", VENCIMENTO, CONHECIMENTO, 1L));
        var segunda = new Liquidacao(new Movimento(new Chave("OUTRA_FONTE", "L2"), REFERENCIA,
                new BigDecimal("60"), VENCIMENTO, CONHECIMENTO, 2L));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(primeira, segunda))
                .withMessageContaining("Sequência ambígua");
    }

    @Test
    void rejeitaDataEfetivaAnteriorAoInicioDaObrigacao() {
        var liquidacao = liquidacao("L1", "100", INICIO.minusDays(1));

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(liquidacao))
                .withMessageContaining("Evento efetivo anterior ao início");
    }

    @Test
    void rejeitaCorteEfetivoAnteriorAoInicioDaObrigacao() {
        var cortes = new Cortes(INICIO.minusDays(1), CONHECIMENTO);

        assertThatIllegalArgumentException().isThrownBy(() -> motor.reconstruir(OBRIGACAO, List.of(), cortes))
                .withMessageContaining("Corte efetivo anterior ao início");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-0.01", "0", "1.001"})
    void rejeitaPrincipalEValorDeEventoInvalidos(String texto) {
        var valor = texto == null ? null : new BigDecimal(texto);

        assertThatIllegalArgumentException().isThrownBy(() -> obrigacao(CNPJ_SACADO, valor))
                .withMessageContaining("principal");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Movimento(chave("L1"), REFERENCIA, valor, VENCIMENTO, CONHECIMENTO, null))
                .withMessageContaining("principal");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", " 12ABC34501DE35", "12.345.678/0001-90", "12abc34501de35", "12ABC34501DE3A"})
    void rejeitaCnpjNaoCanonico(String cnpj) {
        assertThatIllegalArgumentException().isThrownBy(() -> obrigacao(cnpj, new BigDecimal("100")))
                .withMessageContaining("CNPJ do sacado");
        assertThatIllegalArgumentException().isThrownBy(() -> new Referencia(ORIGEM, ID_DUPLICATA, cnpj))
                .withMessageContaining("CNPJ do sacador");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", " origem ", "id "})
    void rejeitaOrigemOuIdDeEventoInvalidos(String valor) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Referencia(valor, ID_DUPLICATA, CNPJ_SACADOR))
                .withMessageContaining("Origem da escrituração");
        assertThatIllegalArgumentException().isThrownBy(() -> new Chave(valor, "L1"))
                .withMessageContaining("Origem do evento");
        assertThatIllegalArgumentException().isThrownBy(() -> new Chave(ORIGEM, valor))
                .withMessageContaining("ID do evento");
    }

    @Test
    void rejeitaUuidAusenteOuNulo() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Referencia(ORIGEM, null, CNPJ_SACADOR))
                .withMessageContaining("UUID da duplicata");
        assertThatIllegalArgumentException().isThrownBy(() -> new Referencia(ORIGEM, new UUID(0, 0), CNPJ_SACADOR))
                .withMessageContaining("UUID da duplicata");
    }

    @Test
    void rejeitaTipoNaoSuportado() {
        EventoLiquidacao eventoDesconhecido = () -> movimento("C1", "100", VENCIMENTO, CONHECIMENTO, null);

        assertThatIllegalArgumentException().isThrownBy(() -> reconstruir(eventoDesconhecido))
                .withMessageContaining("Tipo de evento de liquidação não suportado");
    }

    private ProjecaoFinanceira reconstruir(EventoLiquidacao... eventos) {
        return motor.reconstruir(OBRIGACAO, List.of(eventos), CORTES);
    }

    private static ObrigacaoLiquidacao obrigacao(String cnpjSacado, BigDecimal principal) {
        return new ObrigacaoLiquidacao(REFERENCIA, cnpjSacado, INICIO, VENCIMENTO, principal);
    }

    private static Liquidacao liquidacao(String id, String valor, LocalDate data) {
        return new Liquidacao(movimento(id, valor, data, CONHECIMENTO, null));
    }

    private static Estorno estorno(String id, String valor, LocalDate data, String original) {
        return new Estorno(movimento(id, valor, data, CONHECIMENTO, null), chave(original));
    }

    private static Movimento movimento(String id, String valor, LocalDate data, Instant registro, Long sequencia) {
        return new Movimento(chave(id), REFERENCIA, new BigDecimal(valor), data, registro, sequencia);
    }

    private static Chave chave(String id) {
        return new Chave(ORIGEM, id);
    }

    private static void assertPosicao(ProjecaoFinanceira resultado, String amortizado, String saldo,
            SituacaoPagamento situacao) {
        assertThat(resultado.principalAmortizadoLiquido()).isEqualTo(new BigDecimal(amortizado));
        assertThat(resultado.saldoPrincipal()).isEqualTo(new BigDecimal(saldo));
        assertThat(resultado.situacao()).isEqualTo(situacao);
    }
}
