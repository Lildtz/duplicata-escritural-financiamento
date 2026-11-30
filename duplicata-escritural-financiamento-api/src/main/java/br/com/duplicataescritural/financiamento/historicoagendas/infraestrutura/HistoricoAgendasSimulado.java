package br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.AgendaNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.ChaveAgenda;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.DuplicataNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;

import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento.COMPROMETIDA;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento.SEM_COMPROMETIMENTO;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro.ATIVA;
import static br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro.CANCELADA;

public class HistoricoAgendasSimulado {
    public static final UUID POSICAO_COMPLETA = new UUID(0, 1);
    public static final UUID POSICAO_VAZIA = new UUID(0, 2);
    public static final UUID POSICAO_INCOMPLETA = new UUID(0, 3);
    public static final UUID POSICAO_INCONSISTENTE = new UUID(0, 4);
    public static final UUID POSICAO_CALCULAVEL = new UUID(0, 5);

    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final Instant ESCRITURADA_EM = Instant.parse("2030-01-01T12:00:00Z");
    private static final String SACADO_COMUM = "12ABC34501DE35";
    private static final String OUTRO_SACADO = "00990011000166";
    private static final LocalDate VENCIMENTO_FUTURO = LocalDate.of(2030, 1, 15);
    private static final ChaveAgenda AGENDA_A = new ChaveAgenda("cliente-a", "agenda-a", "11222333000181");
    private static final ChaveAgenda AGENDA_B = new ChaveAgenda("cliente-b", "agenda-b", "11222333000262");

    private final Map<UUID, PosicaoHistoricaAgendas> posicoes;

    public HistoricoAgendasSimulado() {
        var primeira = duplicata(1, AGENDA_A, SACADO_COMUM, VENCIMENTO_FUTURO, ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO);
        var agendaA = new AgendaNaPosicao(AGENDA_A, List.of(
                primeira,
                duplicata(2, AGENDA_A, OUTRO_SACADO, VENCIMENTO_FUTURO, ATIVA, LIQUIDADA, SEM_COMPROMETIMENTO),
                duplicata(3, AGENDA_A, SACADO_COMUM, VENCIMENTO_FUTURO, ATIVA, PARCIALMENTE_LIQUIDADA, SEM_COMPROMETIMENTO),
                duplicata(4, AGENDA_A, OUTRO_SACADO, VENCIMENTO_FUTURO, CANCELADA, EM_ABERTO, SEM_COMPROMETIMENTO)));
        var candidataDaAgendaB = duplicata(5, AGENDA_B, SACADO_COMUM, VENCIMENTO_FUTURO, ATIVA, EM_ABERTO,
                SEM_COMPROMETIMENTO);
        var comprometida = duplicata(6, AGENDA_B, SACADO_COMUM, VENCIMENTO_FUTURO, ATIVA, EM_ABERTO, COMPROMETIDA);
        var vencida = duplicata(7, AGENDA_B, OUTRO_SACADO, LocalDate.of(2030, 1, 9), ATIVA, EM_ABERTO,
                SEM_COMPROMETIMENTO);
        var agendaB = new AgendaNaPosicao(AGENDA_B, List.of(candidataDaAgendaB, comprometida, vencida,
                duplicata(8, AGENDA_B, OUTRO_SACADO, VENCIMENTO_FUTURO,
                        SituacaoRegistro.DESCONHECIDA, SituacaoPagamento.DESCONHECIDA, Comprometimento.DESCONHECIDO)));
        var agendaBCalculavel = new AgendaNaPosicao(AGENDA_B, List.of(candidataDaAgendaB, comprometida,
                new DuplicataNaPosicao(AGENDA_B.cnpjSacador(), vencida.dados(), ATIVA, SituacaoPagamento.DESCONHECIDA,
                        SEM_COMPROMETIMENTO),
                duplicata(9, AGENDA_B, OUTRO_SACADO, LocalDate.of(2030, 1, 14), ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO)));
        var universo = new UniversoAgendas(Set.of("cliente-a", "cliente-b"), Set.of(), Map.of(AGENDA_A, 4, AGENDA_B, 4));
        var universoVazio = new UniversoAgendas(Set.of("cliente-a"), Set.of(), Map.of(AGENDA_A, 0));
        var universoComUmaDuplicata = new UniversoAgendas(Set.of("cliente-a"), Set.of(), Map.of(AGENDA_A, 1));
        posicoes = Map.of(
                POSICAO_COMPLETA, posicao(POSICAO_COMPLETA, "2030-01-11T02:30:00Z", universo, agendaA, agendaB),
                POSICAO_VAZIA, posicao(POSICAO_VAZIA, "2030-01-02T12:00:00Z", universoVazio,
                        new AgendaNaPosicao(AGENDA_A, List.of())),
                POSICAO_INCOMPLETA, posicao(POSICAO_INCOMPLETA, "2030-01-12T02:30:00Z", universo, agendaA),
                POSICAO_INCONSISTENTE, posicao(POSICAO_INCONSISTENTE, "2030-01-13T02:30:00Z", universoComUmaDuplicata,
                        new AgendaNaPosicao(AGENDA_A, List.of(primeira, primeira))),
                POSICAO_CALCULAVEL, posicao(POSICAO_CALCULAVEL, "2030-01-14T02:30:00Z", universo, agendaA,
                        agendaBCalculavel));
    }

    public Optional<PosicaoHistoricaAgendas> buscar(UUID idPosicao) {
        return Optional.ofNullable(posicoes.get(Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório")));
    }

    private static PosicaoHistoricaAgendas posicao(UUID id, String referenciaEm, UniversoAgendas universo,
            AgendaNaPosicao... agendasRecebidas) {
        return new PosicaoHistoricaAgendas(id, ORIGEM, Instant.parse(referenciaEm), universo,
                CompletudeDeclarada.COMPLETA, List.of(agendasRecebidas));
    }

    private static DuplicataNaPosicao duplicata(int id, ChaveAgenda agenda, String cnpjSacado, LocalDate vencimento,
            SituacaoRegistro registro, SituacaoPagamento pagamento, Comprometimento comprometimento) {
        var dados = new DuplicataConsultada(new UUID(0, id), "DUP-" + id, cnpjSacado, vencimento,
                new BigDecimal("100.00"), ESCRITURADA_EM);
        return new DuplicataNaPosicao(agenda.cnpjSacador(), dados, registro, pagamento, comprometimento);
    }
}
