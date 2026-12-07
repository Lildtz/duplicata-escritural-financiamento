package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.valorEmCentavos;

/** Posição da operação do Banco DUP, com totais em BRL informados independentemente das alocações. */
public record OperacaoCreditoNaPosicao(UUID idOperacao, BigDecimal principalContratado,
        BigDecimal saldoDevedorPrincipal, List<AlocacaoPrincipal> alocacoes) {
    public OperacaoCreditoNaPosicao {
        Objects.requireNonNull(idOperacao, "Identificador da operação de crédito obrigatório");
        principalContratado = valorEmCentavos(principalContratado, "Principal contratado da operação");
        saldoDevedorPrincipal = valorEmCentavos(saldoDevedorPrincipal, "Saldo de principal da operação");
        alocacoes = List.copyOf(alocacoes);
        if (alocacoes.isEmpty()) {
            throw new IllegalArgumentException("Operação de crédito deve ter ao menos uma alocação");
        }

        var identificadores = new HashSet<UUID>();
        var somaPrincipal = BigDecimal.ZERO;
        var somaSaldo = BigDecimal.ZERO;
        for (var alocacao : alocacoes) {
            if (!identificadores.add(alocacao.idAlocacao())) {
                throw new IllegalArgumentException("Identificador de alocação repetido na operação");
            }
            somaPrincipal = somaPrincipal.add(alocacao.principalContratado());
            somaSaldo = somaSaldo.add(alocacao.saldoDevedorPrincipal());
        }
        if (somaPrincipal.compareTo(principalContratado) != 0) {
            throw new IllegalArgumentException("Principal alocado diverge do principal contratado da operação");
        }
        if (somaSaldo.compareTo(saldoDevedorPrincipal) != 0) {
            throw new IllegalArgumentException("Saldo de principal alocado diverge do saldo da operação");
        }
    }
}
