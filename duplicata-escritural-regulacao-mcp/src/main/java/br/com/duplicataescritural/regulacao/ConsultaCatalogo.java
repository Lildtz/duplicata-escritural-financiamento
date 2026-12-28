package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;

import tools.jackson.core.JacksonException;

import br.com.duplicataescritural.regulacao.CatalogoRegulatorio.Evidencia;
import br.com.duplicataescritural.regulacao.SinteseRegulatoria.Afirmacao;

record ConsultaCatalogo(CatalogoRegulatorio catalogo, Path indice, Double limiar, URI ollama, MetricasOllama metricas) {
    ConsultaCatalogo(CatalogoRegulatorio catalogo, Path indice, Double limiar, URI ollama) {
        this(catalogo, indice, limiar, ollama, MetricasOllama.DESATIVADAS);
    }

    Resultado consultar(String pergunta, LocalDate data, boolean sintetizar, LongSupplier nanoTempo, long inicio) {
        try (var etapa = metricas.etapa("regulatoria", "consulta")) {
            var resultado = recuperarESintetizar(pergunta, data, sintetizar, nanoTempo, inicio);
            etapa.resultado(resultado.sintese() == Sintese.INDISPONIVEL ? "falha_sintese"
                    : resultado.recuperacao() == Recuperacao.SEMANTICA_INDISPONIVEL ? "falha_recuperacao"
                    : resultado.estado().name().toLowerCase(Locale.ROOT));
            if (resultado.estado() == Estado.SEM_COBERTURA_TEMPORAL) {
                metricas.bloqueio(MetricasOllama.MotivoBloqueio.SEM_COBERTURA_TEMPORAL);
            }
            metricas.fichasRecuperadas(resultado.fichas().size());
            return resultado;
        }
    }

    private Resultado recuperarESintetizar(String pergunta, LocalDate data, boolean sintetizar,
            LongSupplier nanoTempo, long inicio) {
        List<Evidencia> correspondencias;
        List<Evidencia> fichas;
        try (var etapa = metricas.etapa("regulatoria", "recuperacao_lexical")) {
            correspondencias = catalogo.buscar(pergunta);
            fichas = correspondencias.stream().filter(e -> data == null || e.cobre(data)).limit(5).toList();
            etapa.resultado(estado(correspondencias, fichas).name().toLowerCase(Locale.ROOT));
        }
        var recuperacao = Recuperacao.LEXICAL;
        var estadoSintese = sintetizar ? Sintese.SEM_FICHAS : Sintese.NAO_SOLICITADA;
        List<Afirmacao> afirmacoes = List.of();

        try (var local = indice != null || sintetizar ? new OllamaLocal(ollama, nanoTempo, inicio, metricas) : null) {
            if (indice != null && correspondencias.isEmpty()) {
                var elegiveis = catalogo.evidencias().stream().filter(e -> data == null || e.cobre(data)).toList();
                if (!elegiveis.isEmpty()) {
                    try (var etapa = metricas.etapa("regulatoria", "recuperacao_semantica")) {
                        try {
                            fichas = IndiceSemantico.carregar(indice, catalogo)
                                    .buscar(pergunta, elegiveis, limiar, new OllamaEmbeddings(local));
                            recuperacao = Recuperacao.SEMANTICA;
                            etapa.resultado(estado(correspondencias, fichas).name().toLowerCase(Locale.ROOT));
                        } catch (IOException | JacksonException falha) {
                            recuperacao = Recuperacao.SEMANTICA_INDISPONIVEL;
                            etapa.resultado("indisponivel");
                        }
                    }
                }
            }
            if (sintetizar) {
                try (var etapa = metricas.etapa("regulatoria", "sintese")) {
                    if (!fichas.isEmpty()) {
                        try {
                            afirmacoes = new SinteseRegulatoria(local, metricas).gerar(pergunta, data, fichas);
                            estadoSintese = afirmacoes.isEmpty() ? Sintese.SEM_EVIDENCIAS : Sintese.GERADA;
                        } catch (IOException | JacksonException falha) {
                            estadoSintese = Sintese.INDISPONIVEL;
                        }
                    }
                    etapa.resultado(estadoSintese.name().toLowerCase(Locale.ROOT));
                }
            }
        }
        return new Resultado(estado(correspondencias, fichas), recuperacao, fichas, estadoSintese, afirmacoes);
    }

    private static Estado estado(List<Evidencia> correspondencias, List<Evidencia> fichas) {
        if (!fichas.isEmpty()) {
            return Estado.ENCONTRADA;
        }
        return correspondencias.isEmpty() ? Estado.SEM_EVIDENCIAS : Estado.SEM_COBERTURA_TEMPORAL;
    }

    enum Estado { ENCONTRADA, SEM_EVIDENCIAS, SEM_COBERTURA_TEMPORAL }

    enum Recuperacao { LEXICAL, SEMANTICA, SEMANTICA_INDISPONIVEL }

    enum Sintese { NAO_SOLICITADA, SEM_FICHAS, SEM_EVIDENCIAS, GERADA, INDISPONIVEL }

    record Resultado(Estado estado, Recuperacao recuperacao, List<Evidencia> fichas, Sintese sintese,
                     List<Afirmacao> afirmacoes) { }
}
