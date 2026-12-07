package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;

/** Base com integridade interna verificada para o recorte informado. */
public record ConjuntoAlocacoesValidado(Escopo escopo, List<OperacaoCreditoNaPosicao> operacoes) {
    public ConjuntoAlocacoesValidado {
        Objects.requireNonNull(escopo, "Escopo da exposição obrigatório");
        operacoes = List.copyOf(operacoes);
        var identificadores = new HashSet<UUID>();
        var sacadosPorDuplicata = new HashMap<ReferenciaDuplicata, String>();
        for (var operacao : operacoes) {
            if (!identificadores.add(operacao.idOperacao())) {
                throw new IllegalArgumentException("Identificador de operação repetido na posição");
            }
            for (var alocacao : operacao.alocacoes()) {
                var sacadoAnterior = sacadosPorDuplicata.putIfAbsent(alocacao.duplicata(), alocacao.cnpjSacado());
                if (sacadoAnterior != null && !sacadoAnterior.equals(alocacao.cnpjSacado())) {
                    throw new IllegalArgumentException(
                            "CNPJ do sacado divergente para a mesma referência de duplicata");
                }
            }
        }
    }

    public record Escopo(UUID idPosicao, String identificadorUniverso, Instant referenciaEm) {
        public Escopo {
            Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório");
            Objects.requireNonNull(referenciaEm, "Instante de referência obrigatório");
            if (identificadorUniverso == null || identificadorUniverso.isBlank()) {
                throw new IllegalArgumentException("Identificador do universo obrigatório");
            }
        }
    }
}
