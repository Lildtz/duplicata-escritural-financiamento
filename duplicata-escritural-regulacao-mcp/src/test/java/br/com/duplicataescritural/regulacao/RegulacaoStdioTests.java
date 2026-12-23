package br.com.duplicataescritural.regulacao;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegulacaoStdioTests {
    private static final String FERRAMENTA = "consultar_regulacao";
    @TempDir
    Path local;

    @Test
    void negociaProtocoloPublicaSchemasEConsultaCoberturaPeloProcessoReal() throws Exception {
        try (var stdio = iniciar(ConsultaRegulatoria.class, "--mcp")) {
            stdio.inicializar();
            var ferramentas = stdio.chamar("tools/list", Map.of()).path("tools");
            assertEquals(1, ferramentas.size());
            var ferramenta = ferramentas.get(0);
            assertEquals(FERRAMENTA, ferramenta.path("name").asString());
            assertEquals("string", ferramenta.at("/inputSchema/properties/pergunta/type").asString());
            assertEquals("array", ferramenta.at("/outputSchema/properties/fichas/type").asString());
            assertTrue(ferramenta.at("/annotations/readOnlyHint").asBoolean());
            assertFalse(ferramenta.at("/annotations/openWorldHint").asBoolean(true));

            var resposta = stdio.consultar(Map.of("pergunta", "lei art. 3", "dataReferencia", "2019-04-20"));
            var dados = resposta.path("structuredContent");
            assertEquals("ENCONTRADA", dados.path("estado").asString());
            assertEquals("LEXICAL", dados.path("recuperacao").asString());
            assertEquals("NAO_SOLICITADA", dados.at("/sintese/estado").asString());
            assertTrue(dados.path("catalogoSha256").asString().matches("[a-f0-9]{64}"));
            var ficha = dados.path("fichas").get(0);
            assertEquals("lei-13775-art-3", ficha.path("id").asString());
            assertEquals("2019-04-20", ficha.path("coberturaAte").asString());
            assertTrue(ficha.path("vigenteAte").isNull());
            assertTrue(ficha.path("sha256Fonte").asString().matches("[a-f0-9]{64}"));
            assertTrue(ficha.path("url").asString().startsWith("https://www2.camara.leg.br/"));
            assertEquals(dados, OllamaLocal.JSON.readTree(resposta.at("/content/0/text").asString()));

            var semCobertura = stdio.consultar(Map.of("pergunta", "lei art. 3", "dataReferencia", "2020-01-01",
                    "sintetizar", true)).path("structuredContent");
            assertEquals("SEM_COBERTURA_TEMPORAL", semCobertura.path("estado").asString());
            assertTrue(semCobertura.path("fichas").isEmpty());
            assertEquals("SEM_FICHAS", semCobertura.at("/sintese/estado").asString());
            assertEquals("SEM_EVIDENCIAS", stdio.consultar(Map.of("pergunta", "imposto de importação"))
                    .at("/structuredContent/estado").asString());

            for (var args : List.of(Map.of("pergunta", 42), Map.of("pergunta", "agenda", "dataReferencia", "2026-02-30"),
                    Map.of("pergunta", "agenda", "indice", "externo"))) {
                assertTrue(stdio.consultar(args).path("isError").asBoolean());
            }
            assertEquals("ENCONTRADA", stdio.consultar(Map.of("pergunta", "agenda online"))
                    .at("/structuredContent/estado").asString());
        }
    }

    @Test
    void usaRecuperacaoESinteseSimuladasEPreservaFichasEmFalhaPeloStdio() throws Exception {
        var rotas = new CopyOnWriteArrayList<String>();
        var falharChat = new AtomicBoolean();
        HttpServer ollama = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ollama.createContext("/", troca -> {
            try (troca) {
                String rota = troca.getRequestURI().getPath();
                rotas.add(rota);
                Object resposta = switch (rota) {
                    case "/api/tags" -> Map.of("models", List.of(Map.of(
                            "name", OllamaEmbeddings.MODELO, "digest", "a".repeat(64))));
                    case "/api/embed" -> {
                        var entradas = OllamaLocal.JSON.readTree(troca.getRequestBody().readAllBytes()).path("input");
                        var vetores = new int[entradas.size()][768];
                        for (int i = 0; i < entradas.size(); i++) {
                            String texto = entradas.get(i).asString();
                            vetores[i][texto.contains("Agenda Online é descrita") || texto.startsWith("task:") ? 0 : 1] = 1;
                        }
                        yield Map.of("model", OllamaEmbeddings.MODELO, "embeddings", vetores);
                    }
                    case "/api/ps" -> Map.of("models", List.of());
                    case "/api/chat" -> Map.of("model", SinteseRegulatoria.MODELO, "done", true, "done_reason", "stop",
                            "message", Map.of("role", "assistant", "content", """
                                    {"afirmacoes":[{"texto":"Há uma consulta posterior do resultado.","ids":["b3-mo-agenda-online"]}]}
                                    """));
                    default -> Map.of();
                };
                byte[] bytes = OllamaLocal.JSON.writeValueAsBytes(resposta);
                int status = resposta.equals(Map.of()) ? 404 : rota.equals("/api/chat") && falharChat.get() ? 503 : 200;
                troca.sendResponseHeaders(status, bytes.length);
                troca.getResponseBody().write(bytes);
            }
        });
        ollama.start();
        try {
            URI endereco = URI.create("http://127.0.0.1:" + ollama.getAddress().getPort());
            try (var nulo = new PrintStream(java.io.OutputStream.nullOutputStream())) {
                assertEquals(0, ConsultaRegulatoria.executar(new String[]{"--indexar", local.toString()},
                        nulo, nulo, endereco));
            }
            rotas.clear();
            var trace = "a".repeat(32);
            var pai = "b".repeat(16);
            int totalFichas;
            try (var stdio = iniciar(ProcessoComOllamaSimulado.class, endereco.toString(), local.toString(), "--mcp",
                    "--indice", local.toString(), "--limiar", "0.8")) {
                stdio.inicializar();
                var pergunta = Map.of("pergunta", "Pedi os dados da carteira. Onde vejo o retorno?", "sintetizar", true);
                var dados = stdio.chamar("tools/call", Map.of("name", FERRAMENTA, "arguments", pergunta,
                        "_meta", Map.of("traceparent", "00-" + trace + "-" + pai + "-01",
                                "baggage", "texto-privado"))).path("structuredContent");
                assertEquals("SEMANTICA", dados.path("recuperacao").asString());
                assertEquals("GERADA", dados.at("/sintese/estado").asString());
                assertEquals("b3-mo-agenda-online", dados.at("/sintese/afirmacoes/0/ids/0").asString());
                assertEquals("b3-mo-agenda-online", dados.at("/fichas/0/id").asString());
                assertEquals(List.of("/api/tags", "/api/embed", "/api/tags", "/api/ps", "/api/chat"), rotas);

                falharChat.set(true);
                var falha = stdio.chamar("tools/call", Map.of("name", FERRAMENTA, "arguments", pergunta,
                        "_meta", Map.of("traceparent", "contexto-forjado"))).path("structuredContent");
                assertEquals("INDISPONIVEL", falha.at("/sintese/estado").asString());
                assertEquals(dados.path("fichas"), falha.path("fichas"));
                assertEquals(2, rotas.stream().filter("/api/chat"::equals).count());
                totalFichas = dados.path("fichas").size() + falha.path("fichas").size();
                for (int i = 1; i <= 20; i++) {
                    boolean comCobertura = i % 2 == 1;
                    var consulta = Map.of("pergunta", i % 4 < 2 ? "lei art. 3" : "Lei ART. 3",
                            "dataReferencia", comCobertura ? "2019-04-20" : "2020-01-01");
                    var contexto = String.format(Locale.ROOT, "00-%032x-%016x-01", i, i + 100);
                    var lexical = stdio.chamar("tools/call", Map.of("name", FERRAMENTA, "arguments", consulta,
                            "_meta", Map.of("traceparent", contexto))).path("structuredContent");
                    assertEquals(comCobertura ? 1 : 0, lexical.path("fichas").size());
                    totalFichas += lexical.path("fichas").size();
                }
            }
            Path captura;
            try (var arquivos = Files.list(local)) {
                captura = arquivos.filter(Files::isDirectory)
                        .filter(pasta -> pasta.getFileName().toString().startsWith("regulacao-")).findFirst().orElseThrow();
            }
            var metricas = Files.readString(captura.resolve("snapshot.openmetrics"));
            var spans = Files.readString(captura.resolve("spans.jsonl"));
            var seriesJornada = metricas.lines().filter(linha -> linha.startsWith("ia_jornada_")).toList();
            assertEquals(30, seriesJornada.size());
            for (var sufixo : List.of("count", "sum", "max")) {
                assertEquals(10, seriesJornada.stream()
                        .filter(linha -> linha.startsWith("ia_jornada_seconds_" + sufixo + "{")).count());
            }
            var seriesFichas = metricas.lines().filter(linha -> linha.startsWith("ia_recuperacao_fichas_"))
                    .map(linha -> linha.split(" ")).toList();
            assertEquals(Map.of("ia_recuperacao_fichas_count", 22.0,
                    "ia_recuperacao_fichas_sum", (double) totalFichas, "ia_recuperacao_fichas_max", 1.0),
                    seriesFichas.stream().collect(java.util.stream.Collectors.toMap(
                            campos -> campos[0], campos -> Double.parseDouble(campos[1]))));
            for (int i = 1; i <= 20; i++) {
                var id = String.format(Locale.ROOT, "%032x", i);
                assertTrue(spans.contains(id));
                assertFalse(metricas.contains(id));
            }
            var correlacionados = spans.lines().map(OllamaLocal.JSON::readTree)
                    .filter(e -> e.path("traceId").asString().equals(trace)).toList();
            assertEquals(5, correlacionados.size());
            var servidor = correlacionados.stream().filter(e -> "mcp_servidor".equals(e.path("etapa").asString()))
                    .findFirst().orElseThrow();
            var jornada = correlacionados.stream().filter(e -> "consulta".equals(e.path("etapa").asString()))
                    .findFirst().orElseThrow();
            assertEquals(pai, servidor.path("parentSpanId").asString());
            assertEquals(servidor.path("spanId"), jornada.path("parentSpanId"));
            assertTrue(correlacionados.stream().filter(e -> e != servidor && e != jornada)
                    .allMatch(e -> jornada.path("spanId").equals(e.path("parentSpanId"))));
            assertTrue(metricas.contains("etapa=\"recuperacao_semantica\""));
            assertTrue(metricas.contains("resultado=\"gerada\""));
            assertTrue(metricas.contains("resultado=\"indisponivel\""));
            assertTrue(metricas.contains("resultado=\"falha_sintese\""));
            assertFalse(metricas.contains(trace));
            for (var valor : List.of("Pedi os dados", "b3-mo-agenda-online", "H? uma consulta",
                    "texto-privado", "contexto-forjado")) {
                assertFalse((metricas + spans).contains(valor));
            }
        } finally {
            ollama.stop(0);
        }
    }

    private Stdio iniciar(Class<?> principal, String... args) throws Exception {
        var comando = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("regulacao.test.classpath"), principal.getName()));
        comando.addAll(List.of(args));
        Process processo = new ProcessBuilder(comando).redirectError(local.resolve("stdio.stderr").toFile()).start();
        return new Stdio(processo);
    }

    public static class ProcessoComOllamaSimulado {
        public static void main(String[] args) {
            var metricas = MetricasOllama.iniciar(args[1], Runtime.getRuntime()::addShutdownHook);
            int codigo = ConsultaRegulatoria.executar(Arrays.copyOfRange(args, 2, args.length),
                    System.out, System.err, URI.create(args[0]), System::nanoTime, metricas);
            if (codigo != 0) {
                System.exit(codigo);
            }
        }
    }

    private static final class Stdio implements AutoCloseable {
        private final Process processo;
        private final BufferedWriter entrada;
        private final BufferedReader saida;
        private int id;

        private Stdio(Process processo) {
            this.processo = processo;
            entrada = new BufferedWriter(new OutputStreamWriter(processo.getOutputStream(), StandardCharsets.UTF_8));
            saida = new BufferedReader(new InputStreamReader(processo.getInputStream(), StandardCharsets.UTF_8));
        }

        private void inicializar() throws Exception {
            var inicial = chamar("initialize", Map.of("protocolVersion", "2025-11-25", "capabilities", Map.of(),
                    "clientInfo", Map.of("name", "teste-stdio", "version", "1")));
            assertEquals("2025-11-25", inicial.path("protocolVersion").asString());
            enviar(Map.of("jsonrpc", "2.0", "method", "notifications/initialized"));
        }

        private JsonNode consultar(Map<String, ?> args) throws Exception {
            return chamar("tools/call", Map.of("name", FERRAMENTA, "arguments", args));
        }

        private JsonNode chamar(String metodo, Map<String, ?> params) throws Exception {
            enviar(Map.of("jsonrpc", "2.0", "id", ++id, "method", metodo, "params", params));
            String linha = CompletableFuture.supplyAsync(() -> {
                try {
                    return saida.readLine();
                } catch (java.io.IOException falha) {
                    throw new CompletionException(falha);
                }
            }).get(10, TimeUnit.SECONDS);
            assertNotNull(linha);
            var mensagem = OllamaLocal.JSON.readTree(linha);
            assertEquals("2.0", mensagem.path("jsonrpc").asString());
            assertEquals(id, mensagem.path("id").asInt());
            assertTrue(mensagem.has("result"), mensagem::toString);
            return mensagem.path("result");
        }

        private void enviar(Map<String, ?> mensagem) throws java.io.IOException {
            entrada.write(OllamaLocal.JSON.writeValueAsString(mensagem));
            entrada.newLine();
            entrada.flush();
        }

        @Override
        public void close() throws Exception {
            try {
                entrada.close();
                assertTrue(processo.waitFor(8, TimeUnit.SECONDS), "O servidor deve encerrar após EOF em stdin.");
                assertEquals(0, processo.exitValue());
                assertNull(saida.readLine(), "stdout deve conter apenas as mensagens MCP esperadas.");
            } finally {
                processo.destroyForcibly();
                saida.close();
            }
        }
    }
}
