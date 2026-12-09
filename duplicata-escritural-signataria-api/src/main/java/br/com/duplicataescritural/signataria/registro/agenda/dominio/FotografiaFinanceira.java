package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Motivo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Cobertura;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Efeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;

public record FotografiaFinanceira(int versao, Proveniencia proveniencia, SituacaoDuplicata situacao,
        SituacaoPagamento pagamento, MedidaFinanceira saldoRemanescente, MedidaFinanceira pagoAcumulado,
        MedidaFinanceira comprometimento, MedidaFinanceira conjuntoEfeitos, CoberturaEfeitos cobertura, List<Efeito> efeitos) {
    public static final int VERSAO = 1;

    public FotografiaFinanceira {
        if (versao != VERSAO) {
            throw new IllegalArgumentException("Versão do documento financeiro incompatível");
        }
        var medidas = List.of(saldoRemanescente, pagoAcumulado, comprometimento, conjuntoEfeitos);
        Objects.requireNonNull(cobertura);
        efeitos = List.copyOf(efeitos);
        if (proveniencia == null && (!efeitos.isEmpty() || situacao != null || pagamento != null
                || !cobertura.equals(CoberturaEfeitos.AUSENTE)
                || medidas.stream().anyMatch(medida -> medida.motivo() != Motivo.EVIDENCIA_AUSENTE
                        && medida.motivo() != Motivo.EVIDENCIA_INAPLICAVEL))) {
            throw new IllegalArgumentException("Fatos financeiros exigem proveniência");
        }
        if (medidas.stream().anyMatch(medida -> medida.motivo() == Motivo.FOTOGRAFIA_LEGADA)
                || comprometimento.estado() == MedidaFinanceira.Estado.COMPROVADO
                        && (!cobertura.efeitosDeclarados() || cobertura.comprometimento() != Cobertura.COMPLETA)
                || conjuntoEfeitos.estado() == MedidaFinanceira.Estado.COMPROVADO
                        && (!cobertura.efeitosDeclarados() || cobertura.conjuntoEfeitos() != Cobertura.COMPLETA)) {
            throw new IllegalArgumentException("Comprovação dos efeitos exige cobertura atestada");
        }
        var ids = new HashSet<String>();
        for (var efeito : efeitos) {
            if (efeito.id() == null || efeito.id().isBlank() || !ids.add(efeito.id()) || efeito.tipo() == null
                    || efeito.alvo() == null || efeito.alvo().escopo() == null || efeito.referenciaEm() == null
                    || efeito.validaAte() == null || !efeito.referenciaEm().isBefore(efeito.validaAte())) {
                throw new IllegalArgumentException("Efeito financeiro capturado inválido ou duplicado");
            }
        }
    }

    public static FotografiaFinanceira semEvidencia(Motivo motivo) {
        var desconhecido = MedidaFinanceira.desconhecido(motivo);
        return new FotografiaFinanceira(VERSAO, null, null, null, desconhecido, desconhecido,
                desconhecido, desconhecido, CoberturaEfeitos.AUSENTE, List.of());
    }

    public FotografiaFinanceira contradizerEfeitos(boolean envolveComprometimento) {
        var contraditorio = MedidaFinanceira.contraditorio(Motivo.EFEITOS_INCOMPATIVEIS);
        return new FotografiaFinanceira(versao, proveniencia, situacao, pagamento, saldoRemanescente, pagoAcumulado,
                envolveComprometimento ? contraditorio : comprometimento, contraditorio, cobertura, efeitos);
    }

    public record CoberturaEfeitos(boolean efeitosDeclarados, Cobertura comprometimento, Cobertura conjuntoEfeitos) {
        private static final CoberturaEfeitos AUSENTE = new CoberturaEfeitos(false, null, null);
    }

    public record Proveniencia(ReferenciaDuplicata duplicata, Fonte fonte, String id,
            Instant referenciaEm, Instant validaAte) {
        public Proveniencia {
            Objects.requireNonNull(duplicata);
            Objects.requireNonNull(fonte);
            if (id == null || id.isBlank() || referenciaEm == null || validaAte == null
                    || !referenciaEm.isBefore(validaAte)) {
                throw new IllegalArgumentException("Proveniência financeira inválida");
            }
        }
    }
}
