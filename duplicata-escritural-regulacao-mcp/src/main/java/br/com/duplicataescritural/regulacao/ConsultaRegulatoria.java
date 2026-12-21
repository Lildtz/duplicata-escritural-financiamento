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
        int codigo = executar(argumentos, System.out, System.err);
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
        long inicio = nanoTempo.getAsLong();
        if (argumentos.length == 1 && argumentos[0].equals("--ajuda")) {
            uso(saida);
            return 0;
        }
        boolean indexar = argumentos.length > 0 && argumentos[0].equals("--indexar");
        if (argumentos.length == 0 || (indexar && argumentos.length < 2)
                || (!indexar && argumentos[0].startsWith("--"))) {
            uso(erros);
            return 2;
        }

        LocalDate data = null;
        Path diretorio = null;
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
                if (argumentos[i].equals("--sintetizar") && !indexar && !sintetizar) {
                    sintetizar = true;
                    i++;
                    continue;
                }
                if (i + 1 == argumentos.length) {
                    throw new IllegalArgumentException();
                }
                if (argumentos[i].equals("--em") && !indexar && data == null) {
                    data = LocalDate.parse(argumentos[i + 1]);
                } else if (argumentos[i].equals("--catalogo") && diretorio == null && !argumentos[i + 1].isBlank()) {
                    diretorio = Path.of(argumentos[i + 1]);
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
        } catch (IllegalArgumentException | DateTimeParseException falha) {
            uso(erros);
            return 2;
        }

        CatalogoRegulatorio catalogo;
        try (var dados = abrir(diretorio, "catalogo.tsv"); var manifesto = abrir(diretorio, "catalogo.sha256")) {
            catalogo = CatalogoRegulatorio.carregar(dados, manifesto);
        } catch (IOException | IllegalArgumentException falha) {
            erros.println("Catálogo indisponível ou inválido. Selecione uma edição local verificada.");
            return 3;
        }

        if (indexar) {
            try (var local = new OllamaLocal(ollama, nanoTempo, inicio)) {
                IndiceSemantico.indexar(indice, catalogo, new OllamaEmbeddings(local));
                saida.println("Índice semântico reconstruído para o catálogo " + catalogo.revisao());
                return 0;
            } catch (IOException | JacksonException falha) {
                erros.println("Não foi possível construir o índice semântico. Verifique o diretório e o Ollama local.");
                return 4;
            }
        }

        try (var local = indice != null || sintetizar ? new OllamaLocal(ollama, nanoTempo, inicio) : null) {
            var correspondencias = catalogo.buscar(argumentos[0]);
            LocalDate referencia = data;
            var evidencias = correspondencias.stream().filter(e -> referencia == null || e.cobre(referencia)).toList();
            saida.println("Catálogo SHA-256 " + catalogo.revisao());
            if (indice != null && correspondencias.isEmpty()) {
                var elegiveis = catalogo.evidencias().stream()
                        .filter(e -> referencia == null || e.cobre(referencia)).toList();
                if (!elegiveis.isEmpty()) {
                    try {
                        evidencias = IndiceSemantico.carregar(indice, catalogo)
                                .buscar(argumentos[0], elegiveis, limiar, new OllamaEmbeddings(local));
                        if (!evidencias.isEmpty()) {
                            saida.println("Evidências por similaridade semântica.");
                        }
                    } catch (IOException | JacksonException falha) {
                        erros.println("Recuperação semântica indisponível. Verifique o índice e o Ollama local.");
                    }
                }
            }
            if (evidencias.isEmpty()) {
                saida.println(correspondencias.isEmpty() ? "Nenhuma evidência para os termos no catálogo."
                        : "Evidência sem cobertura temporal verificada para a data solicitada.");
            } else if (sintetizar) {
                try {
                    var afirmacoes = new SinteseRegulatoria(local).gerar(argumentos[0], referencia, evidencias);
                    if (afirmacoes.isEmpty()) {
                        saida.println("Evidências insuficientes para a síntese.");
                    } else {
                        saida.println("Síntese informativa");
                        for (var afirmacao : afirmacoes) {
                            String ids = afirmacao.referencias().stream().map(e -> "[" + e.id() + "]")
                                    .collect(Collectors.joining(" "));
                            saida.printf("- %s %s%n", afirmacao.texto(), ids);
                        }
                    }
                } catch (IOException | JacksonException falha) {
                    erros.println("Síntese indisponível ou inválida. Consulte as fichas recuperadas.");
                }
            }
            for (var e : evidencias.stream().limit(5).toList()) {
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

    private static InputStream abrir(Path diretorio, String nome) throws IOException {
        if (diretorio != null) {
            return Files.newInputStream(diretorio.resolve(nome));
        }
        InputStream recurso = ConsultaRegulatoria.class.getResourceAsStream(nome);
        if (recurso == null) {
            throw new IOException("Recurso do catálogo indisponível.");
        }
        return recurso;
    }

    private static void uso(PrintStream destino) {
        destino.println("Uso: consulta-regulatoria \"termos\" [--em AAAA-MM-DD] [--catalogo DIRETÓRIO]");
        destino.println("Busca complementar: acrescente --indice DIRETÓRIO --limiar N.");
        destino.println("Síntese local optativa: acrescente --sintetizar.");
        destino.println("Indexação: consulta-regulatoria --indexar DIRETÓRIO [--catalogo DIRETÓRIO]");
    }
}
