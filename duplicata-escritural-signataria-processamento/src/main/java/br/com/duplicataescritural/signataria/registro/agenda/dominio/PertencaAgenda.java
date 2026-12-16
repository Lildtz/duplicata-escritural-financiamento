package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.time.Instant;
import java.util.Optional;

import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;

import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento.COMPROMETIDA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.ATIVA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.CANCELADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;

public enum PertencaAgenda {
    PERTENCE, NAO_PERTENCE, EVIDENCIA_AUSENTE, EVIDENCIA_INVALIDA, INDETERMINADA;

    public static PertencaAgenda avaliar(ReferenciaDuplicata esperada, Fonte fonte, Instant escrituradaEm,
            Instant referenciaEm, Optional<EvidenciaDisponibilidade> consultada) {
        if (consultada.isEmpty()) {
            return EVIDENCIA_AUSENTE;
        }
        var evidencia = consultada.orElseThrow();
        if (!esperada.equals(evidencia.duplicata()) || !fonte.equals(evidencia.fonte())
                || !esperada.origemEscrituracao().equals(evidencia.fonte().origemEscrituracao())
                || evidencia.referenciaEm().getNano() % 1_000 != 0 || evidencia.validaAte().getNano() % 1_000 != 0
                || evidencia.referenciaEm().isBefore(escrituradaEm) || evidencia.referenciaEm().isAfter(referenciaEm)
                || !referenciaEm.isBefore(evidencia.validaAte())) {
            return EVIDENCIA_INVALIDA;
        }
        if (evidencia.situacao() == CANCELADA || evidencia.pagamento() == LIQUIDADA) {
            return evidencia.comprometimento() == COMPROMETIDA ? INDETERMINADA : NAO_PERTENCE;
        }
        if (evidencia.situacao() == ATIVA
                && (evidencia.pagamento() == EM_ABERTO || evidencia.pagamento() == PARCIALMENTE_LIQUIDADA)) {
            return PERTENCE;
        }
        return INDETERMINADA;
    }
}
