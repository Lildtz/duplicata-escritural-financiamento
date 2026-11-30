package br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura;

import java.time.LocalDate;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.DuplicataNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoTemporal;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Estado;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Motivo;
import org.junit.jupiter.api.Test;

import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_VAZIA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class HistoricoAgendasSimuladoTests {
    private final HistoricoAgendasSimulado historico = new HistoricoAgendasSimulado();
    private final ValidadorPosicaoHistorica validador = new ValidadorPosicaoHistorica();

    @Test
    void encontraPosicaoCompletaComMesmoSacadoEmAgendasDeSacadoresDistintos() {
        var posicao = historico.buscar(POSICAO_COMPLETA).orElseThrow();

        assertThat(posicao.idPosicao()).isEqualTo(POSICAO_COMPLETA);
        assertThat(posicao.origem()).isEqualTo("SIGNATARIA_SIMULADA");
        assertThat(new HistoricoAgendasSimulado().buscar(POSICAO_COMPLETA)).contains(posicao);
        assertThat(validador.validar(posicao).posicaoValidada()).containsSame(posicao);
        assertThat(posicao.agendasRecebidas()).hasSize(2);
        assertThat(posicao.universo().clientesCobertos()).containsExactlyInAnyOrder("cliente-a", "cliente-b");
        assertThat(posicao.agendasRecebidas().stream().flatMap(agenda -> agenda.duplicatas().stream())
                .filter(duplicata -> duplicata.dados().cnpjSacado().equals("12ABC34501DE35"))
                .map(DuplicataNaPosicao::cnpjSacador).distinct().toList())
                .containsExactlyInAnyOrder("11222333000181", "11222333000262");
    }

    @Test
    void preservaSituacoesDeclaradasEDerivaVencimentoPelaDataComercialDaPosicao() {
        var posicao = historico.buscar(POSICAO_COMPLETA).orElseThrow();
        var duplicatas = posicao.agendasRecebidas().stream().flatMap(agenda -> agenda.duplicatas().stream()).toList();

        assertThat(posicao.dataComercial()).isEqualTo(LocalDate.of(2030, 1, 10));
        assertThat(duplicatas).extracting(DuplicataNaPosicao::registro, DuplicataNaPosicao::pagamento,
                DuplicataNaPosicao::comprometimento, item -> item.situacaoTemporal(posicao.dataComercial()))
                .contains(
                        tuple(SituacaoRegistro.ATIVA, SituacaoPagamento.EM_ABERTO,
                                Comprometimento.SEM_COMPROMETIMENTO, SituacaoTemporal.A_VENCER),
                        tuple(SituacaoRegistro.ATIVA, SituacaoPagamento.LIQUIDADA,
                                Comprometimento.SEM_COMPROMETIMENTO, SituacaoTemporal.A_VENCER),
                        tuple(SituacaoRegistro.ATIVA, SituacaoPagamento.PARCIALMENTE_LIQUIDADA,
                                Comprometimento.SEM_COMPROMETIMENTO, SituacaoTemporal.A_VENCER),
                        tuple(SituacaoRegistro.CANCELADA, SituacaoPagamento.EM_ABERTO,
                                Comprometimento.SEM_COMPROMETIMENTO, SituacaoTemporal.A_VENCER),
                        tuple(SituacaoRegistro.ATIVA, SituacaoPagamento.EM_ABERTO,
                                Comprometimento.COMPROMETIDA, SituacaoTemporal.A_VENCER),
                        tuple(SituacaoRegistro.ATIVA, SituacaoPagamento.EM_ABERTO,
                                Comprometimento.SEM_COMPROMETIMENTO, SituacaoTemporal.VENCIDA),
                        tuple(SituacaoRegistro.DESCONHECIDA, SituacaoPagamento.DESCONHECIDA,
                                Comprometimento.DESCONHECIDO, SituacaoTemporal.A_VENCER));
        var primeira = duplicatas.getFirst();
        assertThat(primeira.situacaoTemporal(primeira.dados().dataVencimento())).isEqualTo(SituacaoTemporal.VENCE_NA_DATA);
        assertThat(primeira.pagamento()).isEqualTo(SituacaoPagamento.EM_ABERTO);
    }

    @Test
    void disponibilizaPosicoesVaziaIncompletaEInconsistenteSeparadamente() {
        var vazia = historico.buscar(POSICAO_VAZIA).orElseThrow();
        assertThat(validador.validar(vazia).posicaoValidada()).containsSame(vazia);
        assertThat(vazia.agendasRecebidas()).singleElement().satisfies(agenda -> assertThat(agenda.duplicatas()).isEmpty());

        var incompleta = validador.validar(historico.buscar(POSICAO_INCOMPLETA).orElseThrow());
        assertThat(incompleta.estado()).isEqualTo(Estado.INCOMPLETA);
        assertThat(incompleta.motivos()).containsExactly(Motivo.AGENDA_ESPERADA_AUSENTE);
        assertThat(incompleta.posicaoValidada()).isEmpty();

        var inconsistente = validador.validar(historico.buscar(POSICAO_INCONSISTENTE).orElseThrow());
        assertThat(inconsistente.estado()).isEqualTo(Estado.INCONSISTENTE);
        assertThat(inconsistente.motivos()).containsExactly(Motivo.QUANTIDADE_EXCEDENTE, Motivo.DUPLICATA_REPETIDA);
        assertThat(inconsistente.posicaoValidada()).isEmpty();
    }

    @Test
    void retornaAusenciaQuandoIdNaoCorrespondeAPosicaoConhecida() {
        assertThat(historico.buscar(new UUID(0, 99))).isEmpty();
    }
}
