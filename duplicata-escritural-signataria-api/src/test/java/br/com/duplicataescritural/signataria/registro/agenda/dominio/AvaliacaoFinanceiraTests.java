package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda.FatosDuplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Motivo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Alocacao;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Alvo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Base;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Cobertura;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Consolidado;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Declaracao;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Efeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Escopo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.TipoEfeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Valor;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AvaliacaoFinanceiraTests {
    private static final Instant EMISSAO = Instant.parse("2026-12-09T09:00:00Z");
    private static final Instant REFERENCIA = EMISSAO.plusSeconds(60);
    private static final Instant FIM = REFERENCIA.plusSeconds(600);
    private static final LocalDate VENCIMENTO = LocalDate.of(2027, 1, 10);
    private static final Fonte FONTE = new Fonte("CATALOGO", "1", "ESCRITURACAO_LOCAL");
    private static final FatosDuplicata DUPLICATA = new FatosDuplicata(UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "00000000000000000001", UUID.fromString("00000000-0000-0000-0000-000000000002"),
            new Cnpj("11222333000181"), new Cnpj("12ABC34501DE35"), LocalDate.of(2026, 12, 1),
            VENCIMENTO, new BigDecimal("50.00"), EMISSAO);
    private static final ReferenciaDuplicata IDENTIDADE = new ReferenciaDuplicata(FONTE.origemEscrituracao(),
            DUPLICATA.duplicataId(), DUPLICATA.sacadorId(), DUPLICATA.sacadorCnpj());

    @Test
    void preservaSaldoAcimaDoNominalEConsolidadoAtestadoComSobreposicao() {
        var compromete = efeitoUnidade("gravame", TipoEfeito.COMPROMETIMENTO, "30.00");
        var outroComprometimento = efeitoUnidade("gravame-2", TipoEfeito.COMPROMETIMENTO, "25.00");
        var bloqueia = efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "50.00");
        var declaracao = declaracao(valor("70.00"), List.of(compromete, bloqueia, outroComprometimento, compromete),
                "40", "60");
        var resultado = avaliar(declaracao).fotografia();

        assertThat(resultado.saldoRemanescente().valor()).isEqualByComparingTo("70.00");
        assertThat(resultado.pagoAcumulado().valor()).isEqualByComparingTo("5.00");
        assertThat(resultado.comprometimento().valor()).isEqualByComparingTo("40.00");
        assertThat(resultado.conjuntoEfeitos().valor()).isEqualByComparingTo("60.00");
        assertThat(resultado.efeitos()).containsExactly(compromete, bloqueia, outroComprometimento);
        assertThat(resultado.efeitos().getFirst().referenciaEm()).isBefore(EMISSAO);
    }

    @ParameterizedTest
    @ValueSource(strings = { "49.99", "70.01" })
    void rejeitaConsolidadoForaDosLimitesDasAlocacoesComprovadas(String total) {
        var efeitos = List.of(efeitoUnidade("gravame", TipoEfeito.COMPROMETIMENTO, "30"),
                efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "50"));
        var fotografia = avaliar(declaracao(valor("70"), efeitos, "30", total)).fotografia();

        assertThat(fotografia.comprometimento().valor()).isEqualByComparingTo("30");
        assertThat(fotografia.conjuntoEfeitos()).isEqualTo(
                MedidaFinanceira.contraditorio(Motivo.CONSOLIDACAO_INCOMPATIVEL));
    }

    @ParameterizedTest
    @CsvSource({ "true,39.99,false", "true,40.00,true", "true,50.00,true", "true,50.01,false",
            "false,40.00,true", "false,40.01,false" })
    void validaLimitesEntreOsConsolidadosSemPresumirSobreposicao(boolean comBloqueio, String total,
            boolean compativeis) {
        var primeiro = efeitoUnidade("gravame", TipoEfeito.COMPROMETIMENTO, "30");
        var segundo = efeitoUnidade("gravame-2", TipoEfeito.COMPROMETIMENTO, "25");
        var efeitos = comBloqueio ? List.of(primeiro, segundo, efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "10"))
                : List.of(primeiro, segundo);
        var fotografia = avaliar(declaracao(valor("70"), efeitos, "40", total)).fotografia();

        if (compativeis) {
            assertThat(fotografia.comprometimento().valor()).isEqualByComparingTo("40");
            assertThat(fotografia.conjuntoEfeitos().valor()).isEqualByComparingTo(total);
        } else {
            var contradicao = MedidaFinanceira.contraditorio(Motivo.CONSOLIDACAO_INCOMPATIVEL);
            assertThat(fotografia.comprometimento()).isEqualTo(contradicao);
            assertThat(fotografia.conjuntoEfeitos()).isEqualTo(contradicao);
        }
    }

    @Test
    void exigeCoberturaEDeclaracaoExpressaParaZero() {
        var naoDeclarados = avaliar(declaracao(valor("70"), null, "0", "0")).fotografia();
        assertThat(naoDeclarados.conjuntoEfeitos().estado()).isEqualTo(Estado.DESCONHECIDO);
        var atestados = avaliar(declaracao(valor("70"), List.of(), "0", "0")).fotografia();
        assertThat(atestados.conjuntoEfeitos()).isEqualTo(MedidaFinanceira.comprovado(MedidaFinanceira.ZERO));
    }

    @Test
    void unidadeSemAlocacaoAplicavelNaoContaminaSaldoOuOutraMedida() {
        var efeito = efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "50").semAlocacao();
        var fotografia = avaliar(declaracao(valor("70"), List.of(efeito), "0", "50")).fotografia();
        assertThat(fotografia.efeitos()).containsExactly(efeito);
        assertThat(fotografia.saldoRemanescente().valor()).isEqualByComparingTo("70");
        assertThat(fotografia.comprometimento().valor()).isEqualByComparingTo("0");
        assertThat(fotografia.conjuntoEfeitos()).isEqualTo(
                MedidaFinanceira.desconhecido(Motivo.ALOCACAO_INSUFICIENTE));
    }

    @Test
    void efeitoDeUnidadeSemAlocacaoNaoContradizAusenciaDeBloqueioNaDuplicata() {
        var categoria = new EvidenciaDisponibilidade(IDENTIDADE, FONTE, EMISSAO, FIM, SituacaoDuplicata.ATIVA,
                SituacaoPagamento.PARCIALMENTE_LIQUIDADA, Comprometimento.DESCONHECIDO,
                Bloqueio.DESCONHECIDO, Bloqueio.SEM_BLOQUEIO);
        var efeito = efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "50");
        var semAlocacao = declaracao(valor("70"), List.of(efeito.semAlocacao()), "0", "50");
        var comAlocacao = declaracao(valor("70"), List.of(efeito), "0", "50");

        assertThat(AvaliacaoFinanceira.avaliar(DUPLICATA, categoria, REFERENCIA, PertencaAgenda.PERTENCE,
                Optional.of(new EvidenciaFinanceira(IDENTIDADE, FONTE, semAlocacao))).fotografia().conjuntoEfeitos())
                .isEqualTo(MedidaFinanceira.desconhecido(Motivo.ALOCACAO_INSUFICIENTE));
        assertThat(AvaliacaoFinanceira.avaliar(DUPLICATA, categoria, REFERENCIA, PertencaAgenda.PERTENCE,
                Optional.of(new EvidenciaFinanceira(IDENTIDADE, FONTE, comAlocacao))).fotografia().conjuntoEfeitos())
                .isEqualTo(MedidaFinanceira.contraditorio(Motivo.FATOS_INCOMPATIVEIS));
    }

    @Test
    void alocacaoAnteriorAEmissaoFicaDesconhecidaEmboraOEfeitoDaUnidadeSejaValido() {
        var efeito = efeitoUnidade("bloqueio", TipoEfeito.CONSTRICAO_JUDICIAL, "50");
        var antecipada = new Efeito(efeito.id(), efeito.tipo(), efeito.alvo(), efeito.referenciaEm(), efeito.validaAte(),
                efeito.valorNoEscopo(), new Alocacao(DUPLICATA.duplicataId(), EMISSAO.minusSeconds(1), FIM, valor("50")));
        var fotografia = avaliar(declaracao(valor("70"), List.of(antecipada), "0", "50")).fotografia();
        assertThat(fotografia.efeitos()).containsExactly(antecipada.semAlocacao());
        assertThat(fotografia.conjuntoEfeitos().estado()).isEqualTo(Estado.DESCONHECIDO);
    }

    @Test
    void rejeitaBaseMoedaCentavosEIdentidadeIncompativeisPorMedida() {
        var efeito = efeitoUnidade("gravame", TipoEfeito.COMPROMETIMENTO, "30");
        var invalido = new Efeito(efeito.id(), efeito.tipo(), efeito.alvo(), efeito.referenciaEm(), efeito.validaAte(),
                efeito.valorNoEscopo(), new Alocacao(UUID.randomUUID(), EMISSAO, FIM, valor("30")));
        var fotografia = avaliar(declaracao(new Valor("USD", Base.PRINCIPAL_PAGO, new BigDecimal("0.001")),
                List.of(invalido), "30", "30")).fotografia();
        assertThat(fotografia.saldoRemanescente().motivo()).isEqualTo(Motivo.VALOR_INCOMPATIVEL);
        assertThat(fotografia.pagoAcumulado().estado()).isEqualTo(Estado.COMPROVADO);
        assertThat(fotografia.comprometimento().estado()).isEqualTo(Estado.CONTRADITÓRIO);
        assertThat(fotografia.efeitos()).isEmpty();
        assertThat(valor("0.001").valido(Base.PRINCIPAL_REMANESCENTE)).isFalse();
    }

    @Test
    void descartaEvidenciaDeOutraIdentidadeEJanelaComFimExclusivo() {
        var declaracao = declaracao(valor("70"), List.of(), "0", "0");
        var outra = new ReferenciaDuplicata(FONTE.origemEscrituracao(), UUID.randomUUID(), DUPLICATA.sacadorId(),
                DUPLICATA.sacadorCnpj());
        var alheia = AvaliacaoFinanceira.avaliar(DUPLICATA, categorica(), REFERENCIA, PertencaAgenda.PERTENCE,
                Optional.of(new EvidenciaFinanceira(outra, FONTE, declaracao)));
        var vencida = AvaliacaoFinanceira.avaliar(DUPLICATA, categorica(), FIM, PertencaAgenda.PERTENCE,
                Optional.of(new EvidenciaFinanceira(IDENTIDADE, FONTE, declaracao)));
        assertThat(alheia.fotografia()).isEqualTo(FotografiaFinanceira.semEvidencia(Motivo.EVIDENCIA_INAPLICAVEL));
        assertThat(vencida.fotografia()).isEqualTo(alheia.fotografia());
        assertThat(alheia.pertencaIndeterminada()).isFalse();
    }

    @Test
    void distingueIncoerenciaDeSaldoComParcialDeQuitacaoQueMudaPertenca() {
        var parcial = avaliar(declaracao(valor("0"), List.of(), "0", "0"));
        assertThat(parcial.fotografia().saldoRemanescente().estado()).isEqualTo(Estado.CONTRADITÓRIO);
        assertThat(parcial.pertencaIndeterminada()).isFalse();
        var quitacao = new Declaracao("quitacao", EMISSAO, FIM, SituacaoDuplicata.ATIVA,
                SituacaoPagamento.LIQUIDADA, valor("0"), null, List.of(), null, null);
        assertThat(avaliar(quitacao).pertencaIndeterminada()).isTrue();
    }

    @Test
    void saldoPositivoComprometeExclusaoPorQuitacaoMesmoSemEstadoFinanceiroDeclarado() {
        var quitada = new EvidenciaDisponibilidade(IDENTIDADE, FONTE, EMISSAO, FIM, SituacaoDuplicata.ATIVA,
                SituacaoPagamento.LIQUIDADA, Comprometimento.DESCONHECIDO, Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO);
        var saldo = new Declaracao("saldo", EMISSAO, FIM, null, null, valor("0.01"), null, null, null, null);
        var avaliacao = AvaliacaoFinanceira.avaliar(DUPLICATA, quitada, REFERENCIA, PertencaAgenda.NAO_PERTENCE,
                Optional.of(new EvidenciaFinanceira(IDENTIDADE, FONTE, saldo)));
        assertThat(avaliacao.pertencaIndeterminada()).isTrue();
    }

    private static AvaliacaoFinanceira avaliar(Declaracao declaracao) {
        return AvaliacaoFinanceira.avaliar(DUPLICATA, categorica(), REFERENCIA, PertencaAgenda.PERTENCE,
                Optional.of(new EvidenciaFinanceira(IDENTIDADE, FONTE, declaracao)));
    }

    private static EvidenciaDisponibilidade categorica() {
        return new EvidenciaDisponibilidade(IDENTIDADE, FONTE, EMISSAO, FIM, SituacaoDuplicata.ATIVA,
                SituacaoPagamento.PARCIALMENTE_LIQUIDADA, Comprometimento.DESCONHECIDO,
                Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO);
    }

    private static Declaracao declaracao(Valor saldo, List<Efeito> efeitos, String comprometido, String total) {
        return new Declaracao("fonte-01", EMISSAO, FIM, SituacaoDuplicata.ATIVA, SituacaoPagamento.PARCIALMENTE_LIQUIDADA,
                saldo, new Valor("BRL", Base.PRINCIPAL_PAGO, new BigDecimal("5")), efeitos,
                new Consolidado(Cobertura.COMPLETA, valor(comprometido)), new Consolidado(Cobertura.COMPLETA, valor(total)));
    }

    private static Efeito efeitoUnidade(String id, TipoEfeito tipo, String valor) {
        var alvo = new Alvo(Escopo.UNIDADE, null, DUPLICATA.sacadorCnpj().valor(), DUPLICATA.sacadoCnpj().valor(),
                VENCIMENTO);
        return new Efeito(id, tipo, alvo, EMISSAO.minusSeconds(60), FIM, valor(valor),
                new Alocacao(DUPLICATA.duplicataId(), EMISSAO, FIM, valor(valor)));
    }

    private static Valor valor(String quantia) {
        return new Valor("BRL", Base.PRINCIPAL_REMANESCENTE, new BigDecimal(quantia));
    }
}
