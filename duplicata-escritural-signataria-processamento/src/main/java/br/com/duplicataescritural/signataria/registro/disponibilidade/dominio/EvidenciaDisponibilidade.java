package br.com.duplicataescritural.signataria.registro.disponibilidade.dominio;

import java.time.Instant;
import java.util.Objects;

public record EvidenciaDisponibilidade(ReferenciaDuplicata duplicata, Fonte fonte, Instant referenciaEm,
        Instant validaAte, SituacaoDuplicata situacao, SituacaoPagamento pagamento, Comprometimento comprometimento,
        Bloqueio bloqueioSacador, Bloqueio bloqueioJudicial) {

    public enum SituacaoDuplicata { ATIVA, CANCELADA, DESCONHECIDA }
    public enum SituacaoPagamento { EM_ABERTO, PARCIALMENTE_LIQUIDADA, LIQUIDADA, DESCONHECIDA }
    public enum Comprometimento { SEM_COMPROMETIMENTO, COMPROMETIDA, DESCONHECIDO }
    public enum Bloqueio { SEM_BLOQUEIO, CONFIRMADO, DESCONHECIDO }

    public EvidenciaDisponibilidade {
        Objects.requireNonNull(duplicata, "Referência da duplicata obrigatória");
        Objects.requireNonNull(fonte, "Fonte da evidência obrigatória");
        Objects.requireNonNull(referenciaEm, "Instante de referência obrigatório");
        Objects.requireNonNull(validaAte, "Fim da validade obrigatório");
        Objects.requireNonNull(situacao, "Situação da duplicata obrigatória");
        Objects.requireNonNull(pagamento, "Situação de pagamento obrigatória");
        Objects.requireNonNull(comprometimento, "Comprometimento obrigatório");
        Objects.requireNonNull(bloqueioSacador, "Situação do bloqueio pelo Sacador obrigatória");
        Objects.requireNonNull(bloqueioJudicial, "Situação do bloqueio por constrição judicial obrigatória");
        if (!referenciaEm.isBefore(validaAte)) {
            throw new IllegalArgumentException("Fim da validade deve ser posterior ao instante de referência");
        }
    }

    public record Fonte(String origem, String versao, String origemEscrituracao) {
        public Fonte {
            if (origem == null || origem.isBlank() || versao == null || versao.isBlank()
                    || origemEscrituracao == null || origemEscrituracao.isBlank()) {
                throw new IllegalArgumentException("Fonte exige origem, versão e origem de Escrituração");
            }
        }

        public String autoridade() {
            return "SIGNATARIA_SIMULADA";
        }
    }
}
