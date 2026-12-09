package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda.FatosDuplicata;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Efeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.TipoEfeito;

public record ItemAgenda(FatosDuplicata duplicata, EvidenciaDisponibilidade evidencia,
        FotografiaFinanceira financeira) {
    public ItemAgenda {
        Objects.requireNonNull(financeira);
    }

    static List<ItemAgenda> validarAlocacoes(List<ItemAgenda> itens) {
        conflitosDeAlocacao(itens.stream().map(ItemAgenda::financeira).toList()).forEach((indice, comprometimento) -> {
            var item = itens.get(indice);
            itens.set(indice, new ItemAgenda(item.duplicata(), item.evidencia(),
                    item.financeira().contradizerEfeitos(comprometimento)));
        });
        return itens;
    }

    public static Map<Integer, Boolean> conflitosDeAlocacao(List<FotografiaFinanceira> documentos) {
        var ocorrencias = new HashMap<IdentidadeEfeito, List<Ocorrencia>>();
        for (int i = 0; i < documentos.size(); i++) {
            var documento = documentos.get(i);
            for (var efeito : documento.efeitos()) {
                var chave = new IdentidadeEfeito(documento.proveniencia().fonte(), efeito.id());
                ocorrencias.computeIfAbsent(chave, ignorada -> new ArrayList<>()).add(new Ocorrencia(i, efeito));
            }
        }
        var conflitos = new HashMap<Integer, Boolean>();
        for (var grupo : ocorrencias.values()) {
            var escopo = grupo.getFirst().efeito().semAlocacao();
            var soma = grupo.stream().map(Ocorrencia::efeito).filter(e -> e.alocacao() != null)
                    .map(e -> e.alocacao().valor().quantia()).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (grupo.stream().anyMatch(o -> !escopo.equals(o.efeito().semAlocacao()))
                    || escopo.valorNoEscopo() != null && soma.compareTo(escopo.valorNoEscopo().quantia()) > 0) {
                for (var ocorrencia : grupo) {
                    conflitos.merge(ocorrencia.item(), ocorrencia.efeito().tipo() == TipoEfeito.COMPROMETIMENTO,
                            Boolean::logicalOr);
                }
            }
        }
        return conflitos;
    }

    private record IdentidadeEfeito(Fonte fonte, String id) { }

    private record Ocorrencia(int item, Efeito efeito) { }
}
