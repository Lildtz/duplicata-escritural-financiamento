package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsultaRegulatoriaTests {
    @Test
    void entregaRastreabilidadeEAbstencaoPeloServidorInstalado() throws Exception {
        var encontrada = consultar("""
                {"pergunta":"lei art. 3","dataReferencia":"2019-04-20"}
                """);
        assertEquals("ENCONTRADA", encontrada.get("estado"));
        assertTrue(encontrada.get("catalogoSha256").toString().matches("[a-f0-9]{64}"));
        assertTrue(encontrada.get("fichas").toString().contains("lei-13775-art-3"));

        var abstencao = consultar("""
                {"pergunta":"lei art. 3","dataReferencia":"2020-01-01","sintetizar":true}
                """);
        assertEquals("SEM_COBERTURA_TEMPORAL", abstencao.get("estado"));
        assertEquals(Map.of("estado", "SEM_FICHAS", "afirmacoes", List.of()), abstencao.get("sintese"));
    }

    @Test
    void rejeitaArgumentosForaDoSchema() {
        assertThrows(ExecutionException.class, () -> consultar("""
                {"pergunta":42}
                """));
    }

    @Test
    void encerraSubprocessoBloqueadoAposPrazo(@TempDir Path local) throws Exception {
        var pid = local.resolve("pid");
        var classes = Path.of(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        var comando = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", classes.toString(), ServidorBloqueado.class.getName(), pid.toString());
        assertThrows(TimeoutException.class,
                () -> ClienteMcpRegulacao.consultar(comando, Map.of("pergunta", "agenda"), 3));
        assertFalse(ProcessHandle.of(Long.parseLong(Files.readString(pid))).map(ProcessHandle::isAlive).orElse(false));
        assertTrue(Files.readAllLines(local.resolve("ambiente")).stream().map(nome -> nome.toUpperCase(Locale.ROOT))
                .allMatch(List.of("SYSTEMROOT", "WINDIR", "TEMP", "TMP")::contains));
    }

    public static class ServidorBloqueado {
        public static void main(String[] args) throws Exception {
            Files.write(Path.of(args[0]).resolveSibling("ambiente"), System.getenv().keySet());
            Files.writeString(Path.of(args[0]), Long.toString(ProcessHandle.current().pid()));
            Thread.sleep(60_000);
        }
    }

    private Map<String, Object> consultar(String json) throws Exception {
        var entrada = new BufferedInputStream(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        var resultado = AgenteFinanciamento.consultarRegulacao(
                new String[]{"--regulacao", System.getProperty("regulacao.distribuicao")}, entrada);
        return McpJsonDefaults.getMapper().readValue(resultado, new TypeRef<>() { });
    }
}
