package br.com.duplicataescritural.regulacao;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsultaRegulatoriaTests {
    @TempDir
    Path diretorio;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "RESOLUCAO art. 26 | bcb-339-art-26 | Art. 26 | www.bcb.gov.br",
            "lei ART. 3º | lei-13775-art-3 | Art. 3º | www2.camara.leg.br",
            "agenda online | b3-mo-agenda-online | §§ 8.2.1–8.2.2 | #page=58",
            "opt-out | b3-mo-opt-out | §§ 8.1.5–8.1.6 | #page=53",
            "CONVENCAO opt-in | convencao-anexo-i-13 | §§ 13.1–13.5 | #page=271"
    })
    void localizaEvidenciaComReferencia(String consulta, String id, String localizador, String link) {
        Resultado resultado = executar(consulta);
        assertEquals(0, resultado.codigo());
        assertTrue(resultado.saida().contains("[" + id + "]"));
        assertTrue(resultado.saida().contains(localizador));
        assertTrue(resultado.saida().contains(link));
        assertTrue(resultado.saida().matches("(?s)^Catálogo SHA-256 [a-f0-9]{64}.*"));
        assertTrue(resultado.saida().contains("Edição "));
        assertTrue(resultado.saida().matches("(?s).*SHA-256 da fonte [a-f0-9]{64}.*"));
        assertTrue(resultado.saida().contains("Nota de referência"));
    }

    @Test
    void distingueAusenciaDeEvidenciaDeVigenciaDesconhecida() {
        assertTrue(executar("seguro rural").saida().contains("Nenhuma evidência"));
        Resultado resultado = executar("resolucao art. 26", "--em", "2026-12-21");
        assertEquals(0, resultado.codigo());
        assertTrue(resultado.saida().contains("sem cobertura temporal verificada"));
        assertFalse(resultado.saida().contains("bcb-339-art-26"));
    }

    @Test
    void inicioDocumentadoComFimDesconhecidoNaoEstendeCoberturaVerificada() {
        assertTrue(executar("lei art. 3", "--em", "2019-04-20").saida().contains("lei-13775-art-3"));
        assertTrue(executar("lei art. 3", "--em", "2019-04-19").saida().contains("sem cobertura temporal verificada"));
        assertTrue(executar("lei art. 3", "--em", "2020-01-01").saida().contains("sem cobertura temporal verificada"));
    }

    @Test
    void filtraPeloIntervaloVerificadoMesmoQuandoADataCabeNaVigenciaDocumentada() throws IOException {
        String texto = catalogoOriginal().replace("2019-04-20\t-\t2019-04-20\t2019-04-20",
                "2019-04-20\t2020-12-31\t2019-12-01\t2020-01-01");
        gravar(texto);
        assertTrue(executar("lei art. 3", "--em", "2020-01-01", "--catalogo", diretorio.toString())
                .saida().contains("lei-13775-art-3"));
        assertTrue(executar("lei art. 3", "--em", "2020-01-02", "--catalogo", diretorio.toString())
                .saida().contains("sem cobertura temporal verificada"));
    }

    @Test
    void rejeitaCatalogoAdulteradoEPreservaEdicaoEmpacotada() throws IOException {
        String texto = catalogoOriginal();
        gravar(texto);
        Files.writeString(diretorio.resolve("catalogo.tsv"), texto.replace("Agenda Online", "Agenda modificada"));
        Resultado resultado = executar("agenda online", "--catalogo", diretorio.toString());
        assertEquals(3, resultado.codigo());
        assertTrue(resultado.saida().isEmpty());
        assertTrue(resultado.erros().contains("Catálogo indisponível ou inválido"));
        assertTrue(executar("agenda online").saida().contains("b3-mo-agenda-online"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"origem", "controle", "duplicata", "vigencia", "cobertura"})
    void rejeitaEntradasInvalidasMesmoComHashCorrespondente(String alteracao) throws IOException {
        String original = catalogoOriginal();
        String alterado = switch (alteracao) {
            case "origem" -> original.replace("https://www.b3.com.br/", "https://exemplo.invalid/");
            case "controle" -> original.replace("Agenda Online", "Agenda\u001b Online");
            case "duplicata" -> original + original.lines().skip(1).findFirst().orElseThrow() + "\n";
            case "vigencia" -> original.replace("2019-04-20\t-", "2019-04-20\t2019-04-19");
            case "cobertura" -> original.replace("2019-04-20\t-\t2019-04-20\t2019-04-20",
                    "2019-04-20\t-\t2019-04-20\t-");
            default -> throw new AssertionError(alteracao);
        };
        gravar(alterado);
        Resultado resultado = executar("agenda", "--catalogo", diretorio.toString());
        assertEquals(3, resultado.codigo());
        assertTrue(resultado.saida().isEmpty());
    }

    @Test
    void recusaEntradaInvalidaDaCli() {
        assertEquals(2, executar("de e para").codigo());
        assertEquals(2, executar("agenda", "--em", "2026-02-30").codigo());
        assertEquals(2, executar("agenda", "--em").codigo());
        assertEquals(0, executar("--ajuda").codigo());
    }

    private void gravar(String texto) throws IOException {
        byte[] dados = texto.getBytes(StandardCharsets.UTF_8);
        Files.write(diretorio.resolve("catalogo.tsv"), dados);
        Files.writeString(diretorio.resolve("catalogo.sha256"), CatalogoRegulatorio.sha256(dados) + "\n");
    }

    private static String catalogoOriginal() throws IOException {
        try (var dados = ConsultaRegulatoria.class.getResourceAsStream("catalogo.tsv")) {
            return new String(dados.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Resultado executar(String... argumentos) {
        var saida = new ByteArrayOutputStream();
        var erros = new ByteArrayOutputStream();
        int codigo = ConsultaRegulatoria.executar(argumentos, new PrintStream(saida, false, StandardCharsets.UTF_8),
                new PrintStream(erros, false, StandardCharsets.UTF_8));
        return new Resultado(codigo, saida.toString(StandardCharsets.UTF_8), erros.toString(StandardCharsets.UTF_8));
    }

    private record Resultado(int codigo, String saida, String erros) { }
}
