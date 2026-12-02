package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Motivo;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.ResultadoValidacao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidadorPosicaoHistoricaLiquidacoesTests {
    private static final UUID ID_POSICAO = new UUID(0, 301);
    private static final UUID ID_DUPLICATA = new UUID(0, 302);
    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final String SACADOR = "11222333000181";
    private static final String FILIAL = "11222333000262";
    private static final String SACADO_ALFANUMERICO = "12ABC34501DE35";
    private static final LocalDate INICIO = LocalDate.of(2030, 1, 1);
    private static final LocalDate DATA_CORTE = LocalDate.of(2030, 1, 10);
    private static final Instant CONHECIMENTO = Instant.parse("2030-01-12T12:00:00Z");
    private static final Cortes CORTES = new Cortes(DATA_CORTE, CONHECIMENTO);
    private static final CoberturaTemporal COBERTURA = new CoberturaTemporal(INICIO, DATA_CORTE, CONHECIMENTO);
    private static final Referencia REFERENCIA = new Referencia(ORIGEM, ID_DUPLICATA, SACADOR);
    private static final ObrigacaoLiquidacao OBRIGACAO = obrigacao(REFERENCIA);
    private static final Chave CHAVE = new Chave(ORIGEM, "LIQ-1");
    private static final EventoEsperado EVENTO_NO_CORTE = new EventoEsperado(DATA_CORTE, CONHECIMENTO);
    private static final ManifestoCobertura MANIFESTO = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, EVENTO_NO_CORTE)));
    private static final Liquidacao LIQUIDACAO = new Liquidacao(movimento(CHAVE, REFERENCIA, "40", DATA_CORTE, CONHECIMENTO));

    private final ValidadorPosicaoHistoricaLiquidacoes validador = new ValidadorPosicaoHistoricaLiquidacoes();

    @Test
    void validaManifestoComLimitesInclusivosEReenvioEmCentavosEquivalentes() {
        var reenvio = new Liquidacao(movimento(CHAVE, REFERENCIA, "40.00", DATA_CORTE, CONHECIMENTO));
        var posicao = posicao(MANIFESTO, List.of(OBRIGACAO), LIQUIDACAO, reenvio);

        var resultado = validador.validar(posicao);

        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isTrue();
        assertThat(resultado.motivos()).isEmpty();
        assertThat(resultado.validaSemMovimentos()).isFalse();
        assertThat(resultado.posicao()).isSameAs(posicao);
        var projecao = resultado.projecoes().get(REFERENCIA);
        assertThat(projecao.cortes()).isEqualTo(CORTES);
        assertThat(projecao.situacao()).isEqualTo(PARCIALMENTE_LIQUIDADA);
        assertThat(projecao.principalAmortizadoLiquido()).isEqualTo(new BigDecimal("40.00"));
    }

    @Test
    void exigeObrigacaoMesmoComMapaDeEventosExplicitamenteVazio() {
        var resultado = validador.validar(posicao(manifesto(Map.of(REFERENCIA, Map.of())), List.of()));

        assertBloqueada(resultado, Estado.INCOMPLETA, Motivo.OBRIGACAO_ESPERADA_AUSENTE);
        assertThat(resultado.manifestoReconciliado()).isFalse();
        assertThat(resultado.coberturaTemporalDemonstrada()).isFalse();
    }

    @Test
    void bloqueiaEventoEsperadoAusenteMesmoComObrigacaoRecebida() {
        var resultado = validador.validar(posicao(MANIFESTO, List.of(OBRIGACAO)));

        assertBloqueada(resultado, Estado.INCOMPLETA, Motivo.EVENTO_ESPERADO_AUSENTE);
        assertThat(resultado.manifestoReconciliado()).isFalse();
        assertThat(resultado.coberturaTemporalDemonstrada()).isTrue();
    }

    @Test
    void bloqueiaEventoNaoDeclaradoMesmoQueEstejaForaDoCorte() {
        var futuro = new Liquidacao(movimento(new Chave(ORIGEM, "FUTURO"), REFERENCIA,
                "10", DATA_CORTE.plusDays(1), CONHECIMENTO));
        var resultado = validador.validar(posicao(MANIFESTO, List.of(OBRIGACAO), LIQUIDACAO, futuro));

        assertBloqueada(resultado, Estado.INCONSISTENTE, Motivo.EVENTO_RECEBIDO_NAO_DECLARADO);
    }

    @Test
    void rejeitaDatasRecebidasQueMovemEventoEsperadoParaForaDoCorte() {
        var tardio = new Liquidacao(movimento(CHAVE, REFERENCIA, "40", DATA_CORTE, CONHECIMENTO.plusNanos(1)));
        var resultado = validador.validar(posicao(MANIFESTO, List.of(OBRIGACAO), tardio));

        assertBloqueada(resultado, Estado.INCONSISTENTE, Motivo.DATAS_DO_EVENTO_DIVERGEM_DO_MANIFESTO);
        assertThat(resultado.manifestoReconciliado()).isFalse();
    }

    @Test
    void bloqueiaDeclaracaoParcialMesmoComManifestoReconciliadoECoberturaTemporal() {
        var posicao = new PosicaoHistoricaLiquidacoes(ID_POSICAO, ORIGEM, "1", CORTES, CompletudeDeclarada.PARCIAL,
                MANIFESTO, List.of(OBRIGACAO), List.of(LIQUIDACAO));

        var resultado = validador.validar(posicao);

        assertBloqueada(resultado, Estado.INCOMPLETA, Motivo.COMPLETUDE_DECLARADA_PARCIAL);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isTrue();
    }

    @Test
    void naoDeduzCoberturaTemporalPelosEventosOuPelaDeclaracaoCompleta() {
        var semEvidencia = new ManifestoCobertura(MANIFESTO.obrigacoes(), Optional.empty());

        var resultado = validador.validar(posicao(semEvidencia, List.of(OBRIGACAO), LIQUIDACAO));

        assertBloqueada(resultado, Estado.COBERTURA_DESCONHECIDA, Motivo.COBERTURA_TEMPORAL_NAO_INFORMADA);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1,0,0,INTERVALO_EFETIVO_INSUFICIENTE", "0,-1,0,INTERVALO_EFETIVO_INSUFICIENTE",
            "0,0,-1,CONHECIMENTO_CONSOLIDADO_INSUFICIENTE"})
    void exigeIntervaloDesdeAOrigemAteOsDoisCortes(int inicio, int fim, int nanos, Motivo motivo) {
        var cobertura = new CoberturaTemporal(INICIO.plusDays(inicio), DATA_CORTE.plusDays(fim),
                CONHECIMENTO.plusNanos(nanos));
        var manifesto = new ManifestoCobertura(MANIFESTO.obrigacoes(), Optional.of(cobertura));

        var resultado = validador.validar(posicao(manifesto, List.of(OBRIGACAO), LIQUIDACAO));

        assertBloqueada(resultado, Estado.INCOMPLETA, motivo);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1,0", "0,1", "1,1"})
    void eventoManifestadoForaDosCortesPodeEstarPresenteOuAusente(int dias, int nanos) {
        var data = DATA_CORTE.plusDays(dias);
        var registro = CONHECIMENTO.plusNanos(nanos);
        var manifesto = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, new EventoEsperado(data, registro))));
        var foraDosCortes = new Liquidacao(movimento(CHAVE, REFERENCIA, "40", data, registro));

        var ausente = validador.validar(posicao(manifesto, List.of(OBRIGACAO)));
        var presente = validador.validar(posicao(manifesto, List.of(OBRIGACAO), foraDosCortes));

        assertThat(ausente.validaSemMovimentos()).isTrue();
        assertThat(presente.validaSemMovimentos()).isTrue();
        assertThat(ausente.manifestoReconciliado()).isTrue();
        assertThat(presente.motivos()).isEmpty();
        assertThat(presente.projecoes()).isEqualTo(ausente.projecoes());
        assertThat(ausente.projecoes().get(REFERENCIA).situacao()).isEqualTo(EM_ABERTO);
    }

    @Test
    void bloqueiaConflitoDeIdempotenciaIndependentementeDaOrdem() {
        var conflitante = new Liquidacao(movimento(CHAVE, REFERENCIA, "41", DATA_CORTE, CONHECIMENTO));
        var primeiro = validador.validar(posicao(MANIFESTO, List.of(OBRIGACAO), LIQUIDACAO, conflitante));
        var segundo = validador.validar(posicao(MANIFESTO, List.of(OBRIGACAO), conflitante, LIQUIDACAO));

        assertBloqueada(primeiro, Estado.INCONSISTENTE, Motivo.CONFLITO_DE_IDEMPOTENCIA);
        assertBloqueada(segundo, Estado.INCONSISTENTE, Motivo.CONFLITO_DE_IDEMPOTENCIA);
    }

    @Test
    void detectaEventoVinculadoAFilialErradaMesmoComMesmoUuid() {
        var outraReferencia = new Referencia(ORIGEM, ID_DUPLICATA, FILIAL);
        var manifesto = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, EVENTO_NO_CORTE), outraReferencia, Map.of()));
        var evento = new Liquidacao(movimento(CHAVE, outraReferencia, "40", DATA_CORTE, CONHECIMENTO));

        var resultado = validador.validar(posicao(manifesto, List.of(OBRIGACAO, obrigacao(outraReferencia)), evento));

        assertBloqueada(resultado, Estado.INCONSISTENTE, Motivo.EVENTO_ESPERADO_AUSENTE,
                Motivo.EVENTO_VINCULADO_A_OUTRA_OBRIGACAO);
        assertThat(resultado.manifestoReconciliado()).isFalse();
    }

    @Test
    void detectaChaveEsperadaEmMaisDeUmaObrigacao() {
        var outraReferencia = new Referencia(ORIGEM, ID_DUPLICATA, FILIAL);
        var esperados = Map.of(CHAVE, EVENTO_NO_CORTE);
        var manifesto = manifesto(Map.of(REFERENCIA, esperados, outraReferencia, esperados));

        var resultado = validador.validar(posicao(manifesto, List.of(OBRIGACAO, obrigacao(outraReferencia)), LIQUIDACAO));

        assertBloqueada(resultado, Estado.INCONSISTENTE, Motivo.EVENTO_ESPERADO_AUSENTE,
                Motivo.CHAVE_ESPERADA_EM_MULTIPLAS_OBRIGACOES);
    }

    @ParameterizedTest
    @CsvSource({"OUTRA_ESCRITURACAO,11222333000181", "SIGNATARIA_SIMULADA,11222333000262"})
    void preservaIdentidadeCompletaDasObrigacoesEDosEventos(String origem, String sacador) {
        var outraReferencia = new Referencia(origem, ID_DUPLICATA, sacador);
        var outraObrigacao = obrigacao(outraReferencia);
        var outraChave = new Chave("OUTRA_FONTE", CHAVE.idEvento());
        var outroEvento = new Liquidacao(movimento(outraChave, outraReferencia, "20", DATA_CORTE, CONHECIMENTO));
        var manifesto = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, EVENTO_NO_CORTE),
                outraReferencia, Map.of(outraChave, EVENTO_NO_CORTE)));
        var posicao = posicao(manifesto, List.of(OBRIGACAO, outraObrigacao), LIQUIDACAO, outroEvento);

        var resultado = validador.validar(posicao);
        var invertido = validador.validar(posicao(manifesto, List.of(outraObrigacao, OBRIGACAO), outroEvento, LIQUIDACAO));

        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(posicao.obrigacoesRecebidas()).extracting(ObrigacaoLiquidacao::cnpjSacado)
                .containsOnly(SACADO_ALFANUMERICO);
        assertThat(resultado.projecoes()).containsOnlyKeys(REFERENCIA, outraReferencia);
        assertThat(resultado.projecoes().get(REFERENCIA).principalAmortizadoLiquido()).isEqualTo(new BigDecimal("40.00"));
        assertThat(resultado.projecoes().get(outraReferencia).principalAmortizadoLiquido()).isEqualTo(new BigDecimal("20.00"));
        assertThat(invertido.projecoes()).isEqualTo(resultado.projecoes());
        assertThat(validador.validar(posicao)).isEqualTo(resultado);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void falhaFinanceiraBloqueiaTodaAPosicaoMesmoComManifestoReconciliado(boolean estornoOrfao) {
        var outraReferencia = new Referencia(ORIGEM, ID_DUPLICATA, FILIAL);
        var outraChave = new Chave(ORIGEM, "MOV-2");
        var outroMovimento = movimento(outraChave, outraReferencia, "101", DATA_CORTE, CONHECIMENTO);
        EventoLiquidacao invalido = estornoOrfao ? new Estorno(outroMovimento, new Chave(ORIGEM, "AUSENTE"))
                : new Liquidacao(outroMovimento);
        var manifesto = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, EVENTO_NO_CORTE),
                outraReferencia, Map.of(outraChave, EVENTO_NO_CORTE)));

        var resultado = validador.validar(posicao(manifesto, List.of(OBRIGACAO, obrigacao(outraReferencia)),
                LIQUIDACAO, invalido));

        assertBloqueada(resultado, Estado.INCONSISTENTE, Motivo.RECONSTRUCAO_FINANCEIRA_INVALIDA);
        assertThat(resultado.manifestoReconciliado()).isTrue();
        assertThat(resultado.coberturaTemporalDemonstrada()).isTrue();
    }

    @Test
    void amortizacaoLiquidaZeroAposEstornoPreservaPresencaDeMovimentos() {
        var chaveEstorno = new Chave(ORIGEM, "EST-1");
        var dataLiquidacao = DATA_CORTE.minusDays(1);
        var liquidacao = new Liquidacao(movimento(CHAVE, REFERENCIA, "40", dataLiquidacao, CONHECIMENTO));
        var estorno = new Estorno(movimento(chaveEstorno, REFERENCIA, "40", DATA_CORTE, CONHECIMENTO), CHAVE);
        var manifesto = manifesto(Map.of(REFERENCIA, Map.of(CHAVE, new EventoEsperado(dataLiquidacao, CONHECIMENTO),
                chaveEstorno, EVENTO_NO_CORTE)));

        var resultado = validador.validar(posicao(manifesto, List.of(OBRIGACAO), estorno, liquidacao));

        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(resultado.validaSemMovimentos()).isFalse();
        assertThat(resultado.projecoes().get(REFERENCIA).situacao()).isEqualTo(EM_ABERTO);
    }

    @Test
    void preservaImutabilidadeDasColecoesInclusiveDosEventosEsperadosPorObrigacao() {
        var eventosEsperados = new HashMap<>(Map.of(CHAVE, EVENTO_NO_CORTE));
        var universo = new HashMap<Referencia, Map<Chave, EventoEsperado>>();
        universo.put(REFERENCIA, eventosEsperados);
        var obrigacoes = new ArrayList<>(List.of(OBRIGACAO));
        var eventos = new ArrayList<EventoLiquidacao>(List.of(LIQUIDACAO));
        var manifesto = manifesto(universo);
        var posicao = new PosicaoHistoricaLiquidacoes(ID_POSICAO, ORIGEM, "1", CORTES, CompletudeDeclarada.COMPLETA,
                manifesto, obrigacoes, eventos);

        eventosEsperados.clear();
        universo.clear();
        obrigacoes.clear();
        eventos.clear();

        var resultado = validador.validar(posicao);
        assertThat(resultado.estado()).isEqualTo(Estado.VALIDA);
        assertThat(posicao.eventosRecebidos()).containsExactly(LIQUIDACAO);
        assertThat(posicao.obrigacoesRecebidas()).containsExactly(OBRIGACAO);
        assertThat(manifesto.obrigacoes()).isEqualTo(MANIFESTO.obrigacoes());
        assertThatThrownBy(() -> posicao.eventosRecebidos().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.obrigacoesRecebidas().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> manifesto.obrigacoes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> manifesto.obrigacoes().get(REFERENCIA).clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> resultado.projecoes().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    private static PosicaoHistoricaLiquidacoes posicao(ManifestoCobertura manifesto, List<ObrigacaoLiquidacao> obrigacoes,
            EventoLiquidacao... eventos) {
        return new PosicaoHistoricaLiquidacoes(ID_POSICAO, ORIGEM, "1", CORTES, CompletudeDeclarada.COMPLETA, manifesto,
                obrigacoes, List.of(eventos));
    }

    private static ManifestoCobertura manifesto(Map<Referencia, Map<Chave, EventoEsperado>> universo) {
        return new ManifestoCobertura(universo, Optional.of(COBERTURA));
    }

    private static ObrigacaoLiquidacao obrigacao(Referencia referencia) {
        return new ObrigacaoLiquidacao(referencia, SACADO_ALFANUMERICO, INICIO, DATA_CORTE, new BigDecimal("100"));
    }

    private static Movimento movimento(Chave chave, Referencia referencia, String valor, LocalDate data, Instant registro) {
        return new Movimento(chave, referencia, new BigDecimal(valor), data, registro, null);
    }

    private static void assertBloqueada(ResultadoValidacao resultado, Estado estado, Motivo... motivos) {
        assertThat(resultado.estado()).isEqualTo(estado);
        assertThat(resultado.motivos()).containsExactly(motivos);
        assertThat(resultado.projecoes()).isEmpty();
        assertThat(resultado.validaSemMovimentos()).isFalse();
    }
}
