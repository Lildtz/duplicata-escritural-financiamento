package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ManifestoCobertura;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.OperacaoRecebida;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.VinculoAlocacao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Motivo;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.ResultadoValidacao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada.COMPLETA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada.DESCONHECIDA;
import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada.PARCIAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidadorPosicaoHistoricaExposicaoTests {
    private static final UUID OPERACAO_A = new UUID(0, 1);
    private static final UUID OPERACAO_B = new UUID(0, 2);
    private static final UUID ID_ALOCACAO_X = new UUID(0, 3);
    private static final UUID ID_ALOCACAO_Y = new UUID(0, 4);
    private static final String SACADO_X = "12ABC34501DE35";
    private static final String SACADO_Y = "12ABC34502DE06";
    private static final ReferenciaDuplicata DUPLICATA_X =
            new ReferenciaDuplicata("ESCRITURADOR_FICTICIO", new UUID(0, 5), "11222333000181");
    private static final ReferenciaDuplicata DUPLICATA_Y =
            new ReferenciaDuplicata("ESCRITURADOR_FICTICIO", new UUID(0, 6), "11222333000262");
    private static final Escopo ESCOPO = new Escopo(new UUID(0, 7), "CARTEIRA_FICTICIA",
            Instant.parse("2030-01-15T12:00:00Z"));
    private static final ReferenciaPosicao REFERENCIA = new ReferenciaPosicao(ESCOPO, "BANCO_DUP_SIMULADO", "1");
    private static final VinculoAlocacao VINCULO_X = new VinculoAlocacao(DUPLICATA_X, SACADO_X);
    private static final VinculoAlocacao VINCULO_Y = new VinculoAlocacao(DUPLICATA_Y, SACADO_Y);
    private static final Map<UUID, Map<UUID, VinculoAlocacao>> EXPECTATIVAS = Map.of(
            OPERACAO_A, Map.of(ID_ALOCACAO_X, VINCULO_X, ID_ALOCACAO_Y, VINCULO_Y),
            OPERACAO_B, Map.of(ID_ALOCACAO_X, VINCULO_Y));

    private static final AlocacaoPrincipal X = alocacao(ID_ALOCACAO_X, DUPLICATA_X, SACADO_X);
    private static final AlocacaoPrincipal Y = alocacao(ID_ALOCACAO_Y, DUPLICATA_Y, SACADO_Y);
    private static final OperacaoRecebida A = operacao(OPERACAO_A, "100", "40", X, Y);
    private static final OperacaoRecebida B = operacao(OPERACAO_B, "50", "20",
            alocacao(ID_ALOCACAO_X, DUPLICATA_Y, SACADO_Y));

    private final ValidadorPosicaoHistoricaExposicao validador = new ValidadorPosicaoHistoricaExposicao();

    @Test
    void disponibilizaConjuntoReconciliadoPreservandoEscopoEIdentidadeLocalDaAlocacao() {
        var resultado = validar(A, B);

        assertThat(resultado.completudeDeclarada()).isEqualTo(COMPLETA);
        assertThat(resultado.estado()).isEqualTo(Estado.COMPLETA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.consistente()).isTrue();
        assertThat(resultado.motivos()).isEmpty();
        var conjunto = resultado.conjuntoValidado().orElseThrow();
        assertThat(conjunto.escopo()).isEqualTo(ESCOPO);
        assertThat(conjunto.operacoes()).extracting(OperacaoCreditoNaPosicao::idOperacao)
                .containsExactly(OPERACAO_A, OPERACAO_B);
        assertThat(conjunto.operacoes().getFirst().alocacoes()).containsExactly(X, Y);
        assertThat(conjunto.operacoes().getLast().alocacoes()).containsExactlyElementsOf(B.alocacoes());
    }

    @Test
    void aceitaManifestoVazioComoEvidenciaDaAusenciaDeOperacoes() {
        var resultado = validador.validar(posicao(COMPLETA, Map.of()));

        assertThat(resultado.estado()).isEqualTo(Estado.COMPLETA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.conjuntoValidado().orElseThrow().operacoes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void declaracaoCompletaSemManifestoNaoComprovaCobertura(boolean comOperacoes) {
        var recebidas = comOperacoes ? List.of(A, B) : List.<OperacaoRecebida>of();
        var resultado = validador.validar(new PosicaoHistoricaExposicao(REFERENCIA, COMPLETA, Optional.empty(), recebidas));

        verificarRejeicao(resultado, Estado.COBERTURA_DESCONHECIDA, Motivo.MANIFESTO_AUSENTE);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.consistente()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "PARCIAL, INCOMPLETA, COMPLETUDE_DECLARADA_PARCIAL",
            "DESCONHECIDA, COBERTURA_DESCONHECIDA, COMPLETUDE_DECLARADA_DESCONHECIDA",
            "COMPLETA, INCONSISTENTE, OPERACAO_NAO_RECONCILIADA"
    })
    void avaliaResidualAdmissivelSemManifestoConformeDeclaracao(CompletudeDeclarada declaracao, Estado estado,
            Motivo motivoDeclaracaoOuFinanceiro) {
        var recebida = operacao(OPERACAO_A, "100", "40", X);
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, declaracao, Optional.empty(), List.of(recebida));

        var resultado = validador.validar(posicao);

        verificarRejeicao(resultado, estado, Motivo.MANIFESTO_AUSENTE, motivoDeclaracaoOuFinanceiro);
        assertThat(resultado.coberturaReconciliada()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"100, 19", "100, 71", "100, 40.001"})
    void rejeitaTotaisOuResiduaisImpossiveisMesmoComEntregaParcialSemManifesto(String principal, String saldo) {
        var recebida = operacao(OPERACAO_A, principal, saldo, X);
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, PARCIAL, Optional.empty(), List.of(recebida));

        verificarRejeicao(validador.validar(posicao), Estado.INCONSISTENTE, Motivo.MANIFESTO_AUSENTE,
                Motivo.COMPLETUDE_DECLARADA_PARCIAL, Motivo.OPERACAO_NAO_RECONCILIADA);
    }

    @Test
    void rejeitaSaldoResidualImpossivelComCompletudeDesconhecidaESemManifesto() {
        var recebida = operacao(OPERACAO_A, "100", "19", X);
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, DESCONHECIDA, Optional.empty(), List.of(recebida));

        verificarRejeicao(validador.validar(posicao), Estado.INCONSISTENTE, Motivo.MANIFESTO_AUSENTE,
                Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA, Motivo.OPERACAO_NAO_RECONCILIADA);
    }

    @Test
    void rejeitaAlocacaoRepetidaSemManifestoMesmoComResidualAdmissivel() {
        var recebida = operacao(OPERACAO_A, "150", "60", X, X);
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, PARCIAL, Optional.empty(), List.of(recebida));

        verificarRejeicao(validador.validar(posicao), Estado.INCONSISTENTE, Motivo.MANIFESTO_AUSENTE,
                Motivo.COMPLETUDE_DECLARADA_PARCIAL, Motivo.ALOCACAO_REPETIDA);
    }

    @Test
    void operacaoAusenteBloqueiaCalculoMesmoComEntregaIndividualmenteReconciliadaEDeclaradaCompleta() {
        var operacaoReconciliada = new OperacaoCreditoNaPosicao(A.idOperacao(), A.principalContratado(),
                A.saldoDevedorPrincipal(), A.alocacoes());

        var resultado = validar(A);

        assertThat(operacaoReconciliada.saldoDevedorPrincipal()).isEqualByComparingTo("40");
        verificarRejeicao(resultado, Estado.INCOMPLETA, Motivo.OPERACAO_ESPERADA_AUSENTE);
        assertThat(resultado.completudeDeclarada()).isEqualTo(COMPLETA);
        assertThat(resultado.coberturaReconciliada()).isFalse();
        assertThat(resultado.consistente()).isTrue();
    }

    @Test
    void rejeitaOperacaoInesperadaMesmoComTodasAsEsperadasEntregues() {
        var extra = operacao(new UUID(0, 8), "50", "20", X);
        var resultado = validar(A, B, extra);

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.OPERACAO_INESPERADA,
                Motivo.ALOCACAO_VINCULADA_A_OUTRA_OPERACAO);
        assertThat(resultado.coberturaReconciliada()).isFalse();
    }

    @Test
    void rejeitaOperacaoRepetidaMesmoComReenvioIdentico() {
        verificarRejeicao(validar(A, B, B), Estado.INCONSISTENTE, Motivo.OPERACAO_REPETIDA);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void detectaAlocacoesAusentesComTotaisDeclaradosDaOperacaoInteira(boolean recebeuUma) {
        var operacao = new OperacaoRecebida(A.idOperacao(), A.principalContratado(), A.saldoDevedorPrincipal(),
                recebeuUma ? List.of(X) : List.of());

        var resultado = validar(operacao, B);

        verificarRejeicao(resultado, Estado.INCOMPLETA, Motivo.ALOCACAO_ESPERADA_AUSENTE);
        assertThat(resultado.consistente()).isTrue();
        assertThat(resultado.coberturaReconciliada()).isFalse();
    }

    @Test
    void rejeitaAlocacaoInesperadaMesmoComOperacaoReconciliada() {
        var extra = alocacao(new UUID(0, 8), DUPLICATA_Y, SACADO_Y);
        verificarRejeicao(validar(operacao(OPERACAO_A, "150", "60", X, Y, extra), B),
                Estado.INCONSISTENTE, Motivo.ALOCACAO_INESPERADA);
    }

    @Test
    void rejeitaAlocacaoRepetidaNaOperacao() {
        verificarRejeicao(validar(operacao(OPERACAO_A, "150", "60", X, Y, Y), B),
                Estado.INCONSISTENTE, Motivo.ALOCACAO_REPETIDA, Motivo.OPERACAO_NAO_RECONCILIADA);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void detectaAlocacaoDeOutraOperacaoInclusiveQuandoIdJaEraEsperadoNaOperacaoRecebida(boolean idJaEsperado) {
        var operacaoComVinculoIncorreto = operacao(OPERACAO_B, "50", "20", idJaEsperado ? X : Y);

        var resultado = validar(A, operacaoComVinculoIncorreto);

        assertThat(resultado.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.motivos()).contains(Motivo.ALOCACAO_VINCULADA_A_OUTRA_OPERACAO);
        assertThat(resultado.conjuntoValidado()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaSacadoOuReferenciaDaDuplicataDivergenteDoManifesto(boolean trocarSacado) {
        var outraReferencia = new ReferenciaDuplicata("OUTRO_ESCRITURADOR", DUPLICATA_X.idDuplicata(),
                DUPLICATA_X.cnpjSacador());
        var divergente = trocarSacado
                ? alocacao(ID_ALOCACAO_X, DUPLICATA_X, SACADO_Y)
                : alocacao(ID_ALOCACAO_X, outraReferencia, SACADO_X);

        verificarRejeicao(validar(operacao(OPERACAO_A, "100", "40", divergente, Y), B),
                Estado.INCONSISTENTE, Motivo.VINCULO_DA_ALOCACAO_DIVERGENTE);
    }

    @Test
    void verificaConsistenciaDoSacadoMesmoSemManifesto() {
        var conflitante = operacao(OPERACAO_B, "50", "20", alocacao(ID_ALOCACAO_X, DUPLICATA_X, SACADO_Y));
        var resultado = validador.validar(new PosicaoHistoricaExposicao(REFERENCIA, COMPLETA,
                Optional.empty(), List.of(A, conflitante)));

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.MANIFESTO_AUSENTE,
                Motivo.SACADO_DIVERGENTE_NA_POSICAO);
    }

    @Test
    void rejeitaManifestoComSacadosDivergentesParaMesmaDuplicataMesmoSemOperacoesRecebidas() {
        var contraditorio = Map.of(OPERACAO_A, Map.of(ID_ALOCACAO_X, VINCULO_X),
                OPERACAO_B, Map.of(ID_ALOCACAO_X, new VinculoAlocacao(DUPLICATA_X, SACADO_Y)));

        verificarRejeicao(validador.validar(posicao(COMPLETA, contraditorio)), Estado.INCONSISTENTE,
                Motivo.OPERACAO_ESPERADA_AUSENTE, Motivo.SACADO_DIVERGENTE_NO_MANIFESTO);
    }

    @ParameterizedTest
    @CsvSource({
            "12ABC345, false, OPERACAO_ESPERADA_AUSENTE",
            "12abc34501de35, false, OPERACAO_ESPERADA_AUSENTE",
            "12ABC34501DE36, false, OPERACAO_ESPERADA_AUSENTE",
            "12ABC345, true, ALOCACAO_ESPERADA_AUSENTE",
            "12abc34501de35, true, ALOCACAO_ESPERADA_AUSENTE",
            "12ABC34501DE36, true, ALOCACAO_ESPERADA_AUSENTE"
    })
    void rejeitaCnpjInvalidoNoManifestoMesmoQuandoVinculoNaoFoiRecebido(String cnpjInvalido,
            boolean recebeuOperacao, Motivo motivoDaOmissao) {
        var expectativas = Map.of(OPERACAO_A,
                Map.of(ID_ALOCACAO_X, VINCULO_X, ID_ALOCACAO_Y, new VinculoAlocacao(DUPLICATA_Y, cnpjInvalido)));
        var recebidas = recebeuOperacao
                ? new OperacaoRecebida[] {operacao(OPERACAO_A, "100", "40", X)}
                : new OperacaoRecebida[0];

        var resultado = validador.validar(posicao(COMPLETA, expectativas, recebidas));

        verificarRejeicao(resultado, Estado.INCONSISTENTE, motivoDaOmissao, Motivo.CNPJ_DO_SACADO_INVALIDO_NO_MANIFESTO);
        assertThat(resultado.coberturaReconciliada()).isFalse();
    }

    @Test
    void reconheceCnpjAlfanumericoValidoNoManifestoMesmoSemOperacaoRecebida() {
        var expectativas = Map.of(OPERACAO_A, Map.of(ID_ALOCACAO_X, VINCULO_X));

        verificarRejeicao(validador.validar(posicao(COMPLETA, expectativas)), Estado.INCOMPLETA,
                Motivo.OPERACAO_ESPERADA_AUSENTE);
    }

    @Test
    void manifestoDeOperacaoSemAlocacoesContradizContratoDeOperacao() {
        var resultado = validador.validar(posicao(COMPLETA, Map.of(OPERACAO_A, Map.of())));

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.OPERACAO_ESPERADA_AUSENTE,
                Motivo.OPERACAO_MANIFESTADA_SEM_ALOCACOES);
    }

    @ParameterizedTest
    @MethodSource("referenciasDivergentes")
    void rejeitaManifestoDeOutraPosicaoOrigemVersaoUniversoOuInstante(ReferenciaPosicao outraReferencia) {
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, COMPLETA,
                Optional.of(new ManifestoCobertura(outraReferencia, EXPECTATIVAS)), List.of(A, B));

        var resultado = validador.validar(posicao);

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.REFERENCIA_DO_MANIFESTO_DIVERGENTE);
        assertThat(resultado.coberturaReconciliada()).isFalse();
    }

    static Stream<ReferenciaPosicao> referenciasDivergentes() {
        return Stream.of(
                new ReferenciaPosicao(new Escopo(new UUID(0, 8), ESCOPO.identificadorUniverso(), ESCOPO.referenciaEm()),
                        REFERENCIA.origem(), REFERENCIA.versao()),
                new ReferenciaPosicao(ESCOPO, "OUTRA_ORIGEM", REFERENCIA.versao()),
                new ReferenciaPosicao(ESCOPO, REFERENCIA.origem(), "2"),
                new ReferenciaPosicao(new Escopo(ESCOPO.idPosicao(), "OUTRO_UNIVERSO", ESCOPO.referenciaEm()),
                        REFERENCIA.origem(), REFERENCIA.versao()),
                new ReferenciaPosicao(new Escopo(ESCOPO.idPosicao(), ESCOPO.identificadorUniverso(),
                        ESCOPO.referenciaEm().plusSeconds(1)), REFERENCIA.origem(), REFERENCIA.versao()));
    }

    @ParameterizedTest
    @CsvSource({
            "PARCIAL, INCOMPLETA, COMPLETUDE_DECLARADA_PARCIAL",
            "DESCONHECIDA, COBERTURA_DESCONHECIDA, COMPLETUDE_DECLARADA_DESCONHECIDA"
    })
    void exigeDeclaracaoCompletaMesmoComManifestoReconciliado(CompletudeDeclarada declaracao, Estado estado,
            Motivo motivo) {
        var resultado = validador.validar(posicao(declaracao, EXPECTATIVAS, A, B));

        verificarRejeicao(resultado, estado, motivo);
        assertThat(resultado.coberturaReconciliada()).isTrue();
        assertThat(resultado.consistente()).isTrue();
    }

    @Test
    void aplicaPrecedenciaDeEstadosEPreservaMotivos() {
        verificarRejeicao(validador.validar(posicao(DESCONHECIDA, EXPECTATIVAS, A)), Estado.INCOMPLETA,
                Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA, Motivo.OPERACAO_ESPERADA_AUSENTE);
        verificarRejeicao(validador.validar(posicao(DESCONHECIDA, EXPECTATIVAS, A, A)), Estado.INCONSISTENTE,
                Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA, Motivo.OPERACAO_ESPERADA_AUSENTE, Motivo.OPERACAO_REPETIDA);
        verificarRejeicao(validador.validar(new PosicaoHistoricaExposicao(REFERENCIA, PARCIAL, Optional.empty(),
                List.of())), Estado.INCOMPLETA, Motivo.MANIFESTO_AUSENTE, Motivo.COMPLETUDE_DECLARADA_PARCIAL);
    }

    @ParameterizedTest
    @CsvSource({"100, 39.99", "99.99, 40", "100, 40.001", "-1, 40"})
    void exigeReconciliacaoFinanceiraDa531MesmoComCoberturaReconciliada(String principal, String saldo) {
        var resultado = validar(operacao(OPERACAO_A, principal, saldo, X, Y), B);

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.OPERACAO_NAO_RECONCILIADA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
    }

    @Test
    void exigeReconciliacaoIntegralComManifestoReconciliadoEDeclaracaoParcial() {
        var recebida = operacao(OPERACAO_A, "150", "60", X, Y);
        var resultado = validador.validar(posicao(PARCIAL, EXPECTATIVAS, recebida, B));

        verificarRejeicao(resultado, Estado.INCONSISTENTE, Motivo.COMPLETUDE_DECLARADA_PARCIAL,
                Motivo.OPERACAO_NAO_RECONCILIADA);
        assertThat(resultado.coberturaReconciliada()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"49, 20", "100, 19", "100, 71", "100, 40.001"})
    void rejeitaTotaisIncompativeisAteComAlocacaoAusente(String principal, String saldo) {
        verificarRejeicao(validar(operacao(OPERACAO_A, principal, saldo, X), B), Estado.INCONSISTENTE,
                Motivo.ALOCACAO_ESPERADA_AUSENTE, Motivo.OPERACAO_NAO_RECONCILIADA);
    }

    @Test
    void resultadoCompletoEMotivosDeRejeicaoIndependemDaOrdemDaEntrega() {
        var invertida = operacao(OPERACAO_A, "100", "40", Y, X);
        assertThat(validar(B, invertida)).isEqualTo(validar(A, B));
        assertThat(validar(B, invertida, A)).isEqualTo(validar(A, B, A));
    }

    @Test
    void preservaCopiasImutaveisDasOperacoesDasAlocacoesEDosDoisNiveisDoManifesto() {
        var vinculadas = new HashMap<>(EXPECTATIVAS.get(OPERACAO_A));
        Map<UUID, Map<UUID, VinculoAlocacao>> mapa = new HashMap<>(Map.of(OPERACAO_A, vinculadas));
        var alocacoes = new ArrayList<>(A.alocacoes());
        var operacoes = new ArrayList<>(List.of(new OperacaoRecebida(OPERACAO_A,
                A.principalContratado(), A.saldoDevedorPrincipal(), alocacoes)));
        var manifesto = new ManifestoCobertura(REFERENCIA, mapa);
        var posicao = new PosicaoHistoricaExposicao(REFERENCIA, COMPLETA, Optional.of(manifesto), operacoes);

        vinculadas.clear();
        mapa.clear();
        alocacoes.clear();
        operacoes.clear();

        assertThat(validador.validar(posicao).estado()).isEqualTo(Estado.COMPLETA);
        assertThatThrownBy(() -> posicao.operacoesRecebidas().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> posicao.operacoesRecebidas().getFirst().alocacoes().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> manifesto.operacoes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> manifesto.operacoes().get(OPERACAO_A).clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private ResultadoValidacao validar(OperacaoRecebida... operacoes) {
        return validador.validar(posicao(COMPLETA, EXPECTATIVAS, operacoes));
    }

    private static void verificarRejeicao(ResultadoValidacao resultado, Estado estado, Motivo... motivos) {
        assertThat(resultado.estado()).isEqualTo(estado);
        assertThat(resultado.motivos()).containsExactly(motivos);
        assertThat(resultado.conjuntoValidado()).isEmpty();
    }

    private static PosicaoHistoricaExposicao posicao(CompletudeDeclarada declaracao,
            Map<UUID, Map<UUID, VinculoAlocacao>> esperadas, OperacaoRecebida... operacoes) {
        return new PosicaoHistoricaExposicao(REFERENCIA, declaracao,
                Optional.of(new ManifestoCobertura(REFERENCIA, esperadas)), List.of(operacoes));
    }

    private static OperacaoRecebida operacao(UUID id, String principal, String saldo, AlocacaoPrincipal... alocacoes) {
        return new OperacaoRecebida(id, new BigDecimal(principal), new BigDecimal(saldo), List.of(alocacoes));
    }

    private static AlocacaoPrincipal alocacao(UUID id, ReferenciaDuplicata duplicata, String sacado) {
        return new AlocacaoPrincipal(id, duplicata, sacado, new BigDecimal("50"), new BigDecimal("20"));
    }
}
