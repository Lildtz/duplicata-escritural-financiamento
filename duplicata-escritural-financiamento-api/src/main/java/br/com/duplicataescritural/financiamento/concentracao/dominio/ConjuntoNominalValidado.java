package br.com.duplicataescritural.financiamento.concentracao.dominio;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A construção verifica a integridade interna dos itens. Cabe ao produtor
 * comprovar que eles cobrem o universo declarado na referência informada.
 */
public record ConjuntoNominalValidado(EscopoConcentracao escopo, List<DuplicataNominal> duplicatas) {
    public ConjuntoNominalValidado {
        Objects.requireNonNull(escopo, "Escopo da concentração obrigatório");
        duplicatas = List.copyOf(duplicatas);
        var identificadores = new HashSet<UUID>();
        for (var duplicata : duplicatas) {
            if (!identificadores.add(duplicata.idDuplicata())) {
                throw new IllegalArgumentException("Identificador de duplicata repetido no conjunto");
            }
        }
    }
}
