package br.com.duplicataescritural.regulacao;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public final class ConsultaRegulatoria {
    private ConsultaRegulatoria() { }

    public static void main(String[] argumentos) {
        int codigo = executar(argumentos, System.out, System.err);
        if (codigo != 0) {
            System.exit(codigo);
        }
    }

    static int executar(String[] argumentos, PrintStream saida, PrintStream erros) {
        if (argumentos.length == 1 && argumentos[0].equals("--ajuda")) {
            uso(saida);
            return 0;
        }
        if (argumentos.length == 0 || argumentos[0].startsWith("--")) {
            uso(erros);
            return 2;
        }

        LocalDate data = null;
        Path diretorio = null;
        try {
            for (int i = 1; i < argumentos.length; i += 2) {
                if (i + 1 == argumentos.length) {
                    throw new IllegalArgumentException();
                }
                if (argumentos[i].equals("--em") && data == null) {
                    data = LocalDate.parse(argumentos[i + 1]);
                } else if (argumentos[i].equals("--catalogo") && diretorio == null && !argumentos[i + 1].isBlank()) {
                    diretorio = Path.of(argumentos[i + 1]);
                } else {
                    throw new IllegalArgumentException();
                }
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

        try {
            var correspondencias = catalogo.buscar(argumentos[0]);
            LocalDate referencia = data;
            var evidencias = correspondencias.stream().filter(e -> referencia == null || e.cobre(referencia)).toList();
            saida.println("Catálogo SHA-256 " + catalogo.revisao());
            if (evidencias.isEmpty()) {
                saida.println(correspondencias.isEmpty() ? "Nenhuma evidência para os termos no catálogo."
                        : "Evidência sem cobertura temporal verificada para a data solicitada.");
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
    }
}
