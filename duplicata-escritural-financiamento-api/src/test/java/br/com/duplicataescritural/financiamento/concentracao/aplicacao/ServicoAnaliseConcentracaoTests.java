package br.com.duplicataescritural.financiamento.concentracao.aplicacao;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Calculada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ImpedimentoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Indeterminada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.MotivoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.EscopoConcentracao;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.AgendaNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.ChaveAgenda;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.DuplicataNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Estado;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Motivo;
import br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento.DESCONHECIDO;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento.SEM_COMPROMETIMENTO;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro.ATIVA;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro.CANCELADA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_VAZIA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServicoAnaliseConcentracaoTests {
    private static final UUID ID_POSICAO = new UUID(0, 42);
    private static final Instant REFERENCIA = Instant.parse("2030-01-11T02:30:00Z");
    private static final LocalDate DATA_COMERCIAL = LocalDate.of(2030, 1, 10);
    private static final String ORIGEM = "ORIGEM_FICTICIA";
    private static final String SACADO = "12ABC34501DE35";
    private static final String OUTRO_SACADO = "00990011000166";
    private static final ChaveAgenda AGENDA_A = new ChaveAgenda("cliente-a", "agenda-a", "11222333000181");
    private static final ChaveAgenda AGENDA_B = new ChaveAgenda("cliente-b", "agenda-b", "11222333000262");
    private final HistoricoAgendasSimulado historico = new HistoricoAgendasSimulado();
    private final ServicoAnaliseConcentracao servicoSimulado = servico(historico::buscar);

    @Test
    void calculaDuasParticipacoesComMesmoSacadoEmAgendasDistintasEPreservaEscopoHistorico() {
        var agendaA = new AgendaNaPosicao(AGENDA_A, List.of(
                candidata(1, AGENDA_A, SACADO, "100.00"),
                item(4, AGENDA_A, OUTRO_SACADO, "900.00", 1, CANCELADA, EM_ABERTO, SEM_COMPROMETIMENTO)));
        var agendaB = new AgendaNaPosicao(AGENDA_B, List.of(
                candidata(2, AGENDA_B, SACADO, "50.00"),
                candidata(3, AGENDA_B, OUTRO_SACADO, "50.00"),
                item(5, AGENDA_B, OUTRO_SACADO, "800.00", 0, ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO)));
        var universo = new UniversoAgendas(Set.of("cliente-a", "cliente-b"), Set.of(),
                Map.of(AGENDA_A, 2, AGENDA_B, 3));
        var posicao = posicao(universo, List.of(agendaA, agendaB));

        var resultado = calculada(analisar(posicao));

        assertThat(resultado.referencia()).isEqualTo(new ReferenciaPosicao(ID_POSICAO, ORIGEM, universo, REFERENCIA));
        assertThat(resultado.dataComercial()).isEqualTo(DATA_COMERCIAL);
        assertThat(resultado.concentracao().escopo())
                .isEqualTo(new EscopoConcentracao(ID_POSICAO, ORIGEM + "/" + ID_POSICAO, REFERENCIA));
        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("200.00"));
        assertThat(resultado.concentracao().grupos()).containsExactly(
                new ConcentracaoSacado(SACADO, new BigDecimal("150.00"), 2, new BigDecimal("75.00")),
                new ConcentracaoSacado(OUTRO_SACADO, new BigDecimal("50.00"), 1, new BigDecimal("25.00")));

        var agendaBInvertida = new AgendaNaPosicao(AGENDA_B, agendaB.duplicatas().reversed());
        assertThat(analisar(posicao(universo, List.of(agendaBInvertida, agendaA)))).isEqualTo(resultado);
    }

    @ParameterizedTest
    @CsvSource({
            "ATIVA, LIQUIDADA, SEM_COMPROMETIMENTO, 1",
            "ATIVA, PARCIALMENTE_LIQUIDADA, SEM_COMPROMETIMENTO, 1",
            "CANCELADA, EM_ABERTO, SEM_COMPROMETIMENTO, 1",
            "ATIVA, EM_ABERTO, COMPROMETIDA, 1",
            "ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, -1",
            "ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, 0"
    })
    void calculaZeroQuandoAPosicaoValidaSoTemDuplicataComExclusaoComprovada(SituacaoRegistro registro,
            SituacaoPagamento pagamento, Comprometimento comprometimento, int diasAteVencimento) {
        var item = item(1, AGENDA_A, SACADO, "100.00", diasAteVencimento, registro, pagamento, comprometimento);

        var resultado = calculada(analisar(posicaoA(1, item)));

        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("0.00"));
        assertThat(resultado.concentracao().grupos()).isEmpty();
    }

    @Test
    void distinguePosicaoVaziaValidaDePosicaoInexistente() {
        var resultado = calculada(servicoSimulado.analisar(POSICAO_VAZIA).orElseThrow());

        assertThat(resultado.referencia().idPosicao()).isEqualTo(POSICAO_VAZIA);
        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("0.00"));
        assertThat(resultado.concentracao().grupos()).isEmpty();
        assertThat(servicoSimulado.analisar(new UUID(0, 99))).isEmpty();
    }

    @Test
    void preservaMotivosDePosicaoIncompletaSemResultadoFinanceiro() {
        assertInvalida(POSICAO_INCOMPLETA, Estado.INCOMPLETA, Motivo.AGENDA_ESPERADA_AUSENTE);
    }

    @Test
    void preservaMotivosDePosicaoInconsistenteSemResultadoFinanceiro() {
        assertInvalida(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE, Motivo.QUANTIDADE_EXCEDENTE,
                Motivo.DUPLICATA_REPETIDA);
    }

    @Test
    void diagnosticaCnpjInvalidoComoVinculoDaPosicaoEmVezDeFalhaMonetaria() {
        var candidata = candidata(1, AGENDA_A, SACADO, "100.00");
        var item = new DuplicataNaPosicao("11222333", candidata.dados(), ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO);

        var resultado = indeterminada(analisar(posicaoA(1, item)));

        assertThat(resultado.estadoPosicao()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(resultado.motivosPosicao()).containsExactly(Motivo.VINCULO_DUPLICATA_INVALIDO);
        assertThat(resultado.impedimentos()).isEmpty();
    }

    @Test
    void preservaInstanteMesmoQuandoEleNaoPodeSerConvertidoEmDataComercial() {
        var vazia = posicaoA(0);
        var posicao = new PosicaoHistoricaAgendas(ID_POSICAO, ORIGEM, Instant.MAX, vazia.universo(),
                CompletudeDeclarada.COMPLETA, vazia.agendasRecebidas());

        var resultado = indeterminada(analisar(posicao));

        assertThat(resultado.referencia().referenciaEm()).isEqualTo(Instant.MAX);
        assertThat(resultado.motivosPosicao()).containsExactly(Motivo.REFERENCIA_TEMPORAL_INCOERENTE);
    }

    @Test
    void bloqueiaPosicaoCompletaDoHistoricoQuandoAIncertezaPodeAlterarODenominador() {
        var resultado = indeterminada(servicoSimulado.analisar(POSICAO_COMPLETA).orElseThrow());

        assertThat(resultado.estadoPosicao()).isEqualTo(Estado.VALIDA);
        assertThat(resultado.motivosPosicao()).isEmpty();
        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 8),
                List.of(MotivoDuplicata.REGISTRO_DESCONHECIDO, MotivoDuplicata.PAGAMENTO_DESCONHECIDO,
                        MotivoDuplicata.COMPROMETIMENTO_DESCONHECIDO), List.of()));
    }

    @ParameterizedTest
    @CsvSource({
            "DESCONHECIDA, EM_ABERTO, SEM_COMPROMETIMENTO, REGISTRO_DESCONHECIDO",
            "ATIVA, DESCONHECIDA, SEM_COMPROMETIMENTO, PAGAMENTO_DESCONHECIDO",
            "ATIVA, EM_ABERTO, DESCONHECIDO, COMPROMETIMENTO_DESCONHECIDO"
    })
    void bloqueiaCadaEixoDesconhecidoSeOsDemaisPermitemInclusao(SituacaoRegistro registro, SituacaoPagamento pagamento,
            Comprometimento comprometimento, MotivoDuplicata motivo) {
        var item = item(2, AGENDA_A, OUTRO_SACADO, "40.00", 1, registro, pagamento, comprometimento);
        var resultado = indeterminada(analisar(posicaoA(2, candidata(1, AGENDA_A, SACADO, "60.00"), item)));

        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(
                new UUID(0, 2), List.of(motivo), List.of()));
    }

    @ParameterizedTest
    @CsvSource({
            "CANCELADA, DESCONHECIDA, DESCONHECIDO, 1",
            "DESCONHECIDA, LIQUIDADA, DESCONHECIDO, 1",
            "DESCONHECIDA, PARCIALMENTE_LIQUIDADA, DESCONHECIDO, 1",
            "DESCONHECIDA, DESCONHECIDA, COMPROMETIDA, 1",
            "DESCONHECIDA, DESCONHECIDA, DESCONHECIDO, 0"
    })
    void mantemExclusaoIndependenteMesmoComOutrasSituacoesDesconhecidas(SituacaoRegistro registro,
            SituacaoPagamento pagamento, Comprometimento comprometimento, int diasAteVencimento) {
        var item = item(2, AGENDA_A, OUTRO_SACADO, "40.00", diasAteVencimento, registro, pagamento, comprometimento);
        var resultado = calculada(analisar(posicaoA(2, candidata(1, AGENDA_A, SACADO, "60.00"), item)));

        assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("60.00"));
        assertThat(resultado.concentracao().grupos()).containsExactly(
                new ConcentracaoSacado(SACADO, new BigDecimal("60.00"), 1, new BigDecimal("100.00")));
    }

    @ParameterizedTest
    @CsvSource({
            "0.00, VALOR_NOMINAL_NAO_POSITIVO",
            "-0.01, VALOR_NOMINAL_NAO_POSITIVO",
            "1.005, VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO"
    })
    void preservaMotivoDaElegibilidadeIndeterminada(String valor, AvaliacaoElegibilidade.Motivo motivo) {
        var resultado = indeterminada(analisar(posicaoA(1, candidata(1, AGENDA_A, SACADO, valor))));

        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 1),
                List.of(MotivoDuplicata.ELEGIBILIDADE_INDETERMINADA), List.of(motivo)));
    }

    @ParameterizedTest
    @EnumSource(value = SituacaoRegistro.class, names = { "CANCELADA", "DESCONHECIDA" })
    void nominalInconsistentePrevaleceSobreExclusaoOuSituacoesDesconhecidas(SituacaoRegistro registro) {
        var item = item(1, AGENDA_A, SACADO, "0.001", 0, registro, SituacaoPagamento.DESCONHECIDA, DESCONHECIDO);
        var resultado = indeterminada(analisar(posicaoA(1, item)));

        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 1),
                List.of(MotivoDuplicata.ELEGIBILIDADE_INDETERMINADA),
                List.of(AvaliacaoElegibilidade.Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO,
                        AvaliacaoElegibilidade.Motivo.VENCIMENTO_NA_DATA_REFERENCIA)));
    }

    @ParameterizedTest
    @ValueSource(longs = { 1, 10 })
    void impedeCalculoQuandoAEscalaNominalNaoPodeSerProcessada(long coeficiente) {
        var nominal = new BigDecimal(BigInteger.valueOf(coeficiente), Integer.MIN_VALUE);
        var dados = new DuplicataConsultada(new UUID(0, 1), "DUP-1", SACADO, DATA_COMERCIAL.plusDays(1),
                nominal, REFERENCIA);
        var item = new DuplicataNaPosicao(AGENDA_A.cnpjSacador(), dados, ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO);

        var resultado = indeterminada(analisar(posicaoA(1, item)));

        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 1),
                List.of(MotivoDuplicata.VALOR_NOMINAL_IRREPRESENTAVEL), List.of()));
    }

    @ParameterizedTest
    @CsvSource({ "CANCELADA, EM_ABERTO", "ATIVA, LIQUIDADA" })
    void bloqueiaComprometimentoAtivoContraditorioMesmoComExclusaoComprovada(SituacaoRegistro registro,
            SituacaoPagamento pagamento) {
        var item = item(1, AGENDA_A, SACADO, "100.00", 1, registro, pagamento, Comprometimento.COMPROMETIDA);

        var resultado = indeterminada(analisar(posicaoA(1, item)));

        assertThat(resultado.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 1),
                List.of(MotivoDuplicata.COMPROMETIMENTO_CONTRADITORIO), List.of()));
    }

    @Test
    void ordenaImpedimentosPorUuidIndependentementeDaOrdemRecebida() {
        var primeiro = item(1, AGENDA_A, SACADO, "60.00", 1, ATIVA, EM_ABERTO, DESCONHECIDO);
        var segundo = candidata(2, AGENDA_A, OUTRO_SACADO, "1.005");

        var resultado = indeterminada(analisar(posicaoA(2, segundo, primeiro)));

        assertThat(resultado.impedimentos()).extracting(ImpedimentoDuplicata::idDuplicata)
                .containsExactly(new UUID(0, 1), new UUID(0, 2));
        assertThat(analisar(posicaoA(2, primeiro, segundo))).isEqualTo(resultado);
    }

    @Test
    void rejeitaPosicaoRetornadaParaUuidDiferenteDoSolicitado() {
        var servico = servico(id -> Optional.of(posicaoA(0)));

        assertThatThrownBy(() -> servico.analisar(new UUID(0, 99)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Histórico retornou posição com identificador divergente");
    }

    private void assertInvalida(UUID idPosicao, Estado estado, Motivo... motivos) {
        var posicao = historico.buscar(idPosicao).orElseThrow();
        var resultado = indeterminada(servicoSimulado.analisar(idPosicao).orElseThrow());
        assertThat(resultado.referencia()).isEqualTo(new ReferenciaPosicao(
                idPosicao, posicao.origem(), posicao.universo(), posicao.referenciaEm()));
        assertThat(resultado.estadoPosicao()).isEqualTo(estado);
        assertThat(resultado.motivosPosicao()).containsExactly(motivos);
        assertThat(resultado.impedimentos()).isEmpty();
    }

    private static Calculada calculada(AnaliseConcentracaoPosicao resultado) {
        assertThat(resultado).isInstanceOf(Calculada.class);
        return (Calculada) resultado;
    }

    private static Indeterminada indeterminada(AnaliseConcentracaoPosicao resultado) {
        assertThat(resultado).isInstanceOf(Indeterminada.class);
        return (Indeterminada) resultado;
    }

    private static AnaliseConcentracaoPosicao analisar(PosicaoHistoricaAgendas posicao) {
        var posicoes = Map.of(posicao.idPosicao(), posicao);
        return servico(id -> Optional.ofNullable(posicoes.get(id))).analisar(posicao.idPosicao()).orElseThrow();
    }

    private static ServicoAnaliseConcentracao servico(Function<UUID, Optional<PosicaoHistoricaAgendas>> buscar) {
        return new ServicoAnaliseConcentracao(buscar, new ValidadorPosicaoHistorica(), new MotorElegibilidade(),
                new AnalisadorConcentracaoSacado());
    }

    private static PosicaoHistoricaAgendas posicaoA(int quantidadeEsperada, DuplicataNaPosicao... itens) {
        var universo = new UniversoAgendas(Set.of(AGENDA_A.clienteId()), Set.of(), Map.of(AGENDA_A, quantidadeEsperada));
        return posicao(universo, List.of(new AgendaNaPosicao(AGENDA_A, List.of(itens))));
    }

    private static PosicaoHistoricaAgendas posicao(UniversoAgendas universo, List<AgendaNaPosicao> recebidas) {
        return new PosicaoHistoricaAgendas(ID_POSICAO, ORIGEM, REFERENCIA, universo, CompletudeDeclarada.COMPLETA, recebidas);
    }

    private static DuplicataNaPosicao candidata(int id, ChaveAgenda agenda, String cnpjSacado, String valor) {
        return item(id, agenda, cnpjSacado, valor, 1, ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO);
    }

    private static DuplicataNaPosicao item(int id, ChaveAgenda agenda, String cnpjSacado, String valor, int diasAteVencimento,
            SituacaoRegistro registro, SituacaoPagamento pagamento, Comprometimento comprometimento) {
        var dados = new DuplicataConsultada(new UUID(0, id), "DUP-" + id, cnpjSacado,
                DATA_COMERCIAL.plusDays(diasAteVencimento), new BigDecimal(valor), REFERENCIA);
        return new DuplicataNaPosicao(agenda.cnpjSacador(), dados, registro, pagamento, comprometimento);
    }
}
