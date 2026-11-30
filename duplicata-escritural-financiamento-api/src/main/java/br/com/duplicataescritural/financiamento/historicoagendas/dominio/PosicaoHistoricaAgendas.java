package br.com.duplicataescritural.financiamento.historicoagendas.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;

public record PosicaoHistoricaAgendas(UUID idPosicao, String origem, Instant referenciaEm, UniversoAgendas universo,
        CompletudeDeclarada completudeDeclarada, List<AgendaNaPosicao> agendasRecebidas) {
    private static final ZoneId ZONA_COMERCIAL = ZoneId.of("America/Sao_Paulo");

    public PosicaoHistoricaAgendas {
        Objects.requireNonNull(idPosicao);
        Objects.requireNonNull(referenciaEm);
        Objects.requireNonNull(universo);
        Objects.requireNonNull(completudeDeclarada);
        agendasRecebidas = List.copyOf(agendasRecebidas);
    }

    public LocalDate dataComercial() {
        return referenciaEm.atZone(ZONA_COMERCIAL).toLocalDate();
    }

    public enum CompletudeDeclarada { COMPLETA, PARCIAL, DESCONHECIDA }

    /** A origem declara explicitamente quais clientes cobertos não possuem agendas na posição. */
    public record UniversoAgendas(Set<String> clientesCobertos, Set<String> clientesSemAgendas,
            Map<ChaveAgenda, Integer> quantidadesEsperadas) {
        public UniversoAgendas {
            clientesCobertos = Set.copyOf(clientesCobertos);
            clientesSemAgendas = Set.copyOf(clientesSemAgendas);
            quantidadesEsperadas = Map.copyOf(quantidadesEsperadas);
        }
    }

    public record ChaveAgenda(String clienteId, String idAgenda, String cnpjSacador) { }

    public record AgendaNaPosicao(ChaveAgenda chave, List<DuplicataNaPosicao> duplicatas) {
        public AgendaNaPosicao {
            Objects.requireNonNull(chave);
            duplicatas = List.copyOf(duplicatas);
        }
    }

    public record DuplicataNaPosicao(String cnpjSacador, DuplicataConsultada dados, SituacaoRegistro registro,
            SituacaoPagamento pagamento, Comprometimento comprometimento) {
        public DuplicataNaPosicao {
            Objects.requireNonNull(dados);
            Objects.requireNonNull(registro);
            Objects.requireNonNull(pagamento);
            Objects.requireNonNull(comprometimento);
        }

        public SituacaoTemporal situacaoTemporal(LocalDate dataComercial) {
            int ordem = dados.dataVencimento().compareTo(dataComercial);
            if (ordem < 0) {
                return SituacaoTemporal.VENCIDA;
            }
            if (ordem == 0) {
                return SituacaoTemporal.VENCE_NA_DATA;
            }
            return SituacaoTemporal.A_VENCER;
        }
    }

    public enum SituacaoRegistro { ATIVA, CANCELADA, DESCONHECIDA }
    public enum SituacaoPagamento { EM_ABERTO, PARCIALMENTE_LIQUIDADA, LIQUIDADA, DESCONHECIDA }
    public enum SituacaoTemporal { A_VENCER, VENCE_NA_DATA, VENCIDA }

    // Trata-se da declaração da origem para aquela posição histórica.
    public enum Comprometimento { SEM_COMPROMETIMENTO, COMPROMETIDA, DESCONHECIDO }
}
