package br.com.duplicataescritural.signataria.registro.disponibilidade.dominio;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio.CONFIRMADO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio.SEM_BLOQUEIO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento.COMPROMETIDA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento.SEM_COMPROMETIMENTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.ATIVA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.CANCELADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Motivo.*;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Resultado.*;

public class MotorDisponibilidade {

    public Avaliacao avaliar(ReferenciaDuplicata duplicata, Instant escrituradaEm, Instant avaliadaEm,
            Optional<EvidenciaDisponibilidade> evidenciaConsultada) {
        Objects.requireNonNull(duplicata, "Referência da duplicata obrigatória");
        Objects.requireNonNull(escrituradaEm, "Instante de Escrituração obrigatório");
        Objects.requireNonNull(avaliadaEm, "Instante da avaliação obrigatório");
        if (evidenciaConsultada.isEmpty()) {
            return new Avaliacao(INDETERMINADA, List.of(EVIDENCIA_AUSENTE));
        }

        var evidencia = evidenciaConsultada.orElseThrow();
        if (!duplicata.origemEscrituracao().equals(evidencia.fonte().origemEscrituracao())
                || !duplicata.origemEscrituracao().equals(evidencia.duplicata().origemEscrituracao())) {
            return new Avaliacao(INDETERMINADA, List.of(ORIGEM_INCOMPATIVEL));
        }
        if (!duplicata.equals(evidencia.duplicata())) {
            return new Avaliacao(INDETERMINADA, List.of(IDENTIDADE_DIVERGENTE));
        }
        if (evidencia.referenciaEm().isBefore(escrituradaEm)) {
            return new Avaliacao(INDETERMINADA, List.of(REFERENCIA_ANTERIOR_A_ESCRITURACAO));
        }
        if (evidencia.referenciaEm().isAfter(avaliadaEm)) {
            return new Avaliacao(INDETERMINADA, List.of(REFERENCIA_POSTERIOR_A_AVALIACAO));
        }
        if (!avaliadaEm.isBefore(evidencia.validaAte())) {
            return new Avaliacao(INDETERMINADA, List.of(EVIDENCIA_EXPIRADA));
        }

        boolean cancelada = evidencia.situacao() == CANCELADA;
        boolean liquidada = evidencia.pagamento() == LIQUIDADA;
        boolean comprometida = evidencia.comprometimento() == COMPROMETIDA;
        if (comprometida && (cancelada || liquidada)) {
            return new Avaliacao(INDETERMINADA, List.of(DADOS_CONTRADITORIOS));
        }

        var motivos = new ArrayList<Motivo>();
        if (cancelada) {
            motivos.add(DUPLICATA_CANCELADA);
        }
        if (liquidada) {
            motivos.add(PAGAMENTO_LIQUIDADO);
        } else if (evidencia.pagamento() == PARCIALMENTE_LIQUIDADA) {
            motivos.add(PAGAMENTO_PARCIALMENTE_LIQUIDADO);
        }
        if (comprometida) {
            motivos.add(DUPLICATA_COMPROMETIDA);
        }
        if (evidencia.bloqueioSacador() == CONFIRMADO) {
            motivos.add(BLOQUEIO_PELO_SACADOR);
        }
        if (evidencia.bloqueioJudicial() == CONFIRMADO) {
            motivos.add(BLOQUEIO_POR_CONSTRICAO_JUDICIAL);
        }
        if (!motivos.isEmpty()) {
            return new Avaliacao(INDISPONIVEL, motivos);
        }

        if (evidencia.situacao() != ATIVA) {
            motivos.add(SITUACAO_DESCONHECIDA);
        }
        if (evidencia.pagamento() != EM_ABERTO) {
            motivos.add(PAGAMENTO_DESCONHECIDO);
        }
        if (evidencia.comprometimento() != SEM_COMPROMETIMENTO) {
            motivos.add(COMPROMETIMENTO_DESCONHECIDO);
        }
        if (evidencia.bloqueioSacador() != SEM_BLOQUEIO) {
            motivos.add(BLOQUEIO_SACADOR_DESCONHECIDO);
        }
        if (evidencia.bloqueioJudicial() != SEM_BLOQUEIO) {
            motivos.add(BLOQUEIO_JUDICIAL_DESCONHECIDO);
        }
        return motivos.isEmpty() ? new Avaliacao(LIVRE, motivos) : new Avaliacao(INDETERMINADA, motivos);
    }

    public enum Resultado { LIVRE, INDISPONIVEL, INDETERMINADA }

    public enum Motivo {
        EVIDENCIA_AUSENTE, ORIGEM_INCOMPATIVEL, IDENTIDADE_DIVERGENTE, REFERENCIA_ANTERIOR_A_ESCRITURACAO,
        REFERENCIA_POSTERIOR_A_AVALIACAO, EVIDENCIA_EXPIRADA, DADOS_CONTRADITORIOS, DUPLICATA_CANCELADA,
        PAGAMENTO_LIQUIDADO, PAGAMENTO_PARCIALMENTE_LIQUIDADO, DUPLICATA_COMPROMETIDA,
        BLOQUEIO_PELO_SACADOR, BLOQUEIO_POR_CONSTRICAO_JUDICIAL,
        SITUACAO_DESCONHECIDA, PAGAMENTO_DESCONHECIDO, COMPROMETIMENTO_DESCONHECIDO,
        BLOQUEIO_SACADOR_DESCONHECIDO, BLOQUEIO_JUDICIAL_DESCONHECIDO
    }

    public record Avaliacao(Resultado resultado, List<Motivo> motivos) {
        public Avaliacao {
            Objects.requireNonNull(resultado);
            motivos = List.copyOf(motivos);
        }
    }
}
