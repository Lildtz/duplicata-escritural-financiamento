package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import tools.jackson.core.JacksonException;

public final class ConsultaRegulatoria {
    private ConsultaRegulatoria() { }

    public static void main(String[] argumentos) {
        int codigo = executar(argumentos, System.out, System.err, OllamaLocal.ENDERECO, System::nanoTime,
                MetricasOllama.iniciar());
        if (codigo != 0) {
            System.exit(codigo);
        }
    }

    static int executar(String[] argumentos, PrintStream saida, PrintStream erros) {
        return executar(argumentos, saida, erros, OllamaLocal.ENDERECO);
    }

    static int executar(String[] argumentos, PrintStream saida, PrintStream erros, URI ollama) {
        return executar(argumentos, saida, erros, ollama, System::nanoTime);
    }

    static int executar(String[] argumentos, PrintStream saida, PrintStream erros, URI ollama, LongSupplier nanoTempo) {
        return executar(argumentos, saida, erros, ollama, nanoTempo, MetricasOllama.DESATIVADAS);
    }

    static int executar(String[] argumentos, PrintStream saida, PrintStream erros, URI ollama, LongSupplier nanoTempo,
            MetricasOllama metricas) {
        long inicio = nanoTempo.getAsLong();
        if (argumentos.length == 1 && argumentos[0].equals("--ajuda")) {
            uso(saida);
            return 0;
        }
        boolean indexar = argumentos.length > 0 && argumentos[0].equals("--indexar");
        boolean mcp = argumentos.length > 0 && argumentos[0].equals("--mcp");
        if (argumentos.length == 0 || (indexar && argumentos.length < 2)
                || (!indexar && !mcp && argumentos[0].startsWith("--"))) {
            uso(erros);
            return 2;
        }

        LocalDate data = null;
        Path diretorio = null;
        String digestAprovado = null;
        Path indice = null;
        Double limiar = null;
        boolean sintetizar = false;
        try {
            if (indexar) {
                if (argumentos[1].isBlank() || argumentos[1].startsWith("--")) {
                    throw new IllegalArgumentException();
                }
                indice = Path.of(argumentos[1]);
            }
            for (int i = indexar ? 2 : 1; i < argumentos.length;) {
                if (argumentos[i].equals("--sintetizar") && !mcp && !indexar && !sintetizar) {
                    sintetizar = true;
                    i++;
                    continue;
                }
                if (i + 1 == argumentos.length) {
                    throw new IllegalArgumentException();
                }
                if (argumentos[i].equals("--em") && !mcp && !indexar && data == null) {
                    data = LocalDate.parse(argumentos[i + 1]);
                } else if (argumentos[i].equals("--catalogo") && diretorio == null && !argumentos[i + 1].isBlank()) {
                    diretorio = Path.of(argumentos[i + 1]);
                } else if (argumentos[i].equals("--catalogo-sha256") && digestAprovado == null) {
                    digestAprovado = argumentos[i + 1];
                } else if (argumentos[i].equals("--indice") && !indexar && indice == null
                        && !argumentos[i + 1].isBlank()) {
                    indice = Path.of(argumentos[i + 1]);
                } else if (argumentos[i].equals("--limiar") && !indexar && limiar == null) {
                    limiar = Double.parseDouble(argumentos[i + 1]);
                    if (!(limiar > 0 && limiar <= 1)) {
                        throw new IllegalArgumentException();
                    }
                } else {
                    throw new IllegalArgumentException();
                }
                i += 2;
            }
            if (!indexar && (indice == null) != (limiar == null)) {
                throw new IllegalArgumentException();
            }
            if ((diretorio == null) != (digestAprovado == null)) {
                erros.println("Informe --catalogo e --catalogo-sha256 juntos para uma edição externa.");
                return 2;
            }
        } catch (IllegalArgumentException | DateTimeParseException falha) {
            uso(erros);
            return 2;
        }

        CatalogoRegulatorio catalogo;
        try {
            catalogo = carregarCatalogo(diretorio, digestAprovado);
        } catch (IOException | IllegalArgumentException falha) {
            metricas.bloqueio(MetricasOllama.MotivoBloqueio.CATALOGO_RECUSADO);
            erros.println("Catálogo indisponível ou inválido. Selecione uma edição local verificada.");
            return 3;
        }

        if (indexar) {
            try (var local = new OllamaLocal(ollama, nanoTempo, inicio, metricas)) {
                IndiceSemantico.indexar(indice, catalogo, new OllamaEmbeddings(local));
                saida.println("Índice semântico reconstruído para o catálogo " + catalogo.revisao());
                return 0;
            } catch (IOException | JacksonException falha) {
                erros.println("Não foi possível construir o índice semântico. Verifique o diretório e o Ollama local.");
                return 4;
            }
        }

        var consulta = new ConsultaCatalogo(catalogo, indice, limiar, ollama, metricas);
        if (mcp) {
            ConsultarRegulacaoMcp.iniciar(consulta, System.in, saida, erros);
            return 0;
        }

        try {
            var resultado = consulta.consultar(argumentos[0], data, sintetizar, nanoTempo, inicio);
            saida.println("Catálogo SHA-256 " + catalogo.revisao());
            if (resultado.recuperacao() == ConsultaCatalogo.Recuperacao.SEMANTICA && !resultado.fichas().isEmpty()) {
                saida.println("Evidências por similaridade semântica.");
            } else if (resultado.recuperacao() == ConsultaCatalogo.Recuperacao.SEMANTICA_INDISPONIVEL) {
                erros.println("Recuperação semântica indisponível. Verifique o índice e o Ollama local.");
            }
            switch (resultado.estado()) {
                case SEM_EVIDENCIAS -> saida.println("Nenhuma evidência para os termos no catálogo.");
                case SEM_COBERTURA_TEMPORAL ->
                    saida.println("Evidência sem cobertura temporal verificada para a data solicitada.");
                case ENCONTRADA -> { }
            }
            switch (resultado.sintese()) {
                case SEM_EVIDENCIAS -> saida.println("Evidências insuficientes para a síntese.");
                case INDISPONIVEL -> erros.println("Síntese indisponível ou inválida. Consulte as fichas recuperadas.");
                case GERADA -> {
                    saida.println("Síntese informativa");
                    saida.println("Referências conferidas. Consulte as fontes para avaliar o suporte factual.");
                    for (var afirmacao : resultado.afirmacoes()) {
                        String ids = afirmacao.referencias().stream().map(e -> "[" + e.id() + "]")
                                .collect(Collectors.joining(" "));
                        saida.printf("- %s %s%n", afirmacao.texto(), ids);
                    }
                }
                case NAO_SOLICITADA, SEM_FICHAS -> { }
            }
            for (var e : resultado.fichas()) {
                saida.printf("%n[%s] %s · %s · %s%n", e.id(), e.tipo(), e.orgao(), e.documento());
                saida.printf("Edição %s · consulta em %s%n", e.edicao(), e.consultadoEm());
                saida.printf("Vigência documentada %s · SHA-256 da fonte %s%n",
                        e.vigenteDesde() == null ? "sem datas registradas"
                                : "desde " + e.vigenteDesde() + (e.vigenteAte() == null ? "" : " até " + e.vigenteAte()),
                        e.sha256Fonte().equals("-") ? "indisponível" : e.sha256Fonte());
                saida.println(e.coberturaDesde() == null ? "Cobertura temporal sem período verificado"
                        : "Cobertura temporal verificada de " + e.coberturaDesde() + " a " + e.coberturaAte());
                saida.printf("%s · %s%nNota de referência: %s%n", e.localizador(), e.url(), e.nota());
            }
            return 0;
        } catch (IllegalArgumentException falha) {
            erros.println(falha.getMessage());
            return 2;
        }
    }

    private static CatalogoRegulatorio carregarCatalogo(Path diretorio, String digestAprovado) throws IOException {
        if (diretorio != null) {
            try (var dados = Files.newInputStream(diretorio.resolve("catalogo.tsv"))) {
                return CatalogoRegulatorio.carregar(dados, digestAprovado);
            }
        }
        try (var dados = abrirRecurso("catalogo.tsv"); var manifesto = abrirRecurso("catalogo.sha256")) {
            return CatalogoRegulatorio.carregar(dados, manifesto);
        }
    }

    private static InputStream abrirRecurso(String nome) throws IOException {
        InputStream recurso = ConsultaRegulatoria.class.getResourceAsStream(nome);
        if (recurso == null) {
            throw new IOException("Recurso do catálogo indisponível.");
        }
        return recurso;
    }

    private static void uso(PrintStream destino) {
        destino.println("Uso: consulta-regulatoria \"termos\" [--em AAAA-MM-DD]");
        destino.println("Busca complementar: acrescente --indice DIRETÓRIO --limiar N.");
        destino.println("Síntese local optativa: acrescente --sintetizar.");
        destino.println("Indexação: consulta-regulatoria --indexar DIRETÓRIO");
        destino.println("Servidor: consulta-regulatoria --mcp [--indice DIRETÓRIO --limiar N]");
        destino.println("Catálogo externo em qualquer modo: --catalogo DIRETÓRIO --catalogo-sha256 DIGEST_APROVADO.");
    }
}
