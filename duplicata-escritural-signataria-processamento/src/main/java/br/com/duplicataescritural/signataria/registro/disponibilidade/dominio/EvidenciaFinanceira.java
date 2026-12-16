package br.com.duplicataescritural.signataria.registro.disponibilidade.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;

/** Declarações do catálogo local, ainda sujeitas à validação contra o recorte da fotografia. */
public record EvidenciaFinanceira(ReferenciaDuplicata duplicata, Fonte fonte, Declaracao declaracao) {
    public EvidenciaFinanceira {
        Objects.requireNonNull(duplicata);
        Objects.requireNonNull(fonte);
        Objects.requireNonNull(declaracao);
    }

    public record Declaracao(String id, Instant referenciaEm, Instant validaAte, SituacaoDuplicata situacao,
            SituacaoPagamento pagamento, Valor saldoRemanescente, Valor pagoAcumulado, List<Efeito> efeitos,
            Consolidado comprometimento, Consolidado conjuntoEfeitos) {
        public Declaracao {
            // Null representa falta de declaração sobre o universo de efeitos. Uma lista vazia é uma declaração.
            efeitos = efeitos == null ? null : List.copyOf(efeitos);
        }
    }

    public enum Base { PRINCIPAL_REMANESCENTE, PRINCIPAL_PAGO }

    public enum TipoEfeito { COMPROMETIMENTO, BLOQUEIO_SACADOR, CONSTRICAO_JUDICIAL }

    public enum Escopo { DUPLICATA, UNIDADE }

    public enum Cobertura { COMPLETA, INCOMPLETA }

    public record Valor(String moeda, Base base, BigDecimal quantia) {
        public Valor {
            if (quantia != null) {
                quantia = quantia.stripTrailingZeros();
            }
        }

        public boolean valido(Base esperada) {
            return "BRL".equals(moeda) && base == esperada && quantia != null && quantia.signum() >= 0
                    && quantia.scale() <= 2;
        }
    }

    public record Consolidado(Cobertura cobertura, Valor valor) { }

    public record Efeito(String id, TipoEfeito tipo, Alvo alvo, Instant referenciaEm, Instant validaAte,
            Valor valorNoEscopo, Alocacao alocacao) {
        public Efeito semAlocacao() {
            return new Efeito(id, tipo, alvo, referenciaEm, validaAte, valorNoEscopo, null);
        }
    }

    public record Alvo(Escopo escopo, UUID duplicataId, String cnpjSacador, String cnpjSacado, LocalDate vencimento) { }

    public record Alocacao(UUID duplicataId, Instant referenciaEm, Instant validaAte, Valor valor) { }
}
