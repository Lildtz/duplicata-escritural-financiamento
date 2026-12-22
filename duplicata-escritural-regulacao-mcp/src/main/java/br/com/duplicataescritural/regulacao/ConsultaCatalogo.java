package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.LongSupplier;

import tools.jackson.core.JacksonException;

import br.com.duplicataescritural.regulacao.CatalogoRegulatorio.Evidencia;
import br.com.duplicataescritural.regulacao.SinteseRegulatoria.Afirmacao;

record ConsultaCatalogo(CatalogoRegulatorio catalogo, Path indice, Double limiar, URI ollama, MetricasOllama metricas) {
    ConsultaCatalogo(CatalogoRegulatorio catalogo, Path indice, Double limiar, URI ollama) {
        this(catalogo, indice, limiar, ollama, MetricasOllama.DESATIVADAS);
    }

    Resultado consultar(String pergunta, LocalDate data, boolean sintetizar, LongSupplier nanoTempo, long inicio) {
        var correspondencias = catalogo.buscar(pergunta);
        var fichas = correspondencias.stream().filter(e -> data == null || e.cobre(data)).limit(5).toList();
        var recuperacao = Recuperacao.LEXICAL;
        var estadoSintese = sintetizar ? Sintese.SEM_FICHAS : Sintese.NAO_SOLICITADA;
        List<Afirmacao> afirmacoes = List.of();

        try (var local = indice != null || sintetizar ? new OllamaLocal(ollama, nanoTempo, inicio, metricas) : null) {
            if (indice != null && correspondencias.isEmpty()) {
                var elegiveis = catalogo.evidencias().stream().filter(e -> data == null || e.cobre(data)).toList();
                if (!elegiveis.isEmpty()) {
                    try {
                        fichas = IndiceSemantico.carregar(indice, catalogo)
                                .buscar(pergunta, elegiveis, limiar, new OllamaEmbeddings(local));
                        recuperacao = Recuperacao.SEMANTICA;
                    } catch (IOException | JacksonException falha) {
                        recuperacao = Recuperacao.SEMANTICA_INDISPONIVEL;
                    }
                }
            }
            if (sintetizar && !fichas.isEmpty()) {
                try {
                    afirmacoes = new SinteseRegulatoria(local).gerar(pergunta, data, fichas);
                    estadoSintese = afirmacoes.isEmpty() ? Sintese.SEM_EVIDENCIAS : Sintese.GERADA;
                } catch (IOException | JacksonException falha) {
                    estadoSintese = Sintese.INDISPONIVEL;
                }
            }
        }
        Estado estado;
        if (!fichas.isEmpty()) {
            estado = Estado.ENCONTRADA;
        } else {
            estado = correspondencias.isEmpty() ? Estado.SEM_EVIDENCIAS : Estado.SEM_COBERTURA_TEMPORAL;
        }
        return new Resultado(estado, recuperacao, fichas, estadoSintese, afirmacoes);
    }

    enum Estado { ENCONTRADA, SEM_EVIDENCIAS, SEM_COBERTURA_TEMPORAL }

    enum Recuperacao { LEXICAL, SEMANTICA, SEMANTICA_INDISPONIVEL }

    enum Sintese { NAO_SOLICITADA, SEM_FICHAS, SEM_EVIDENCIAS, GERADA, INDISPONIVEL }

    record Resultado(Estado estado, Recuperacao recuperacao, List<Evidencia> fichas, Sintese sintese,
                     List<Afirmacao> afirmacoes) { }
}
