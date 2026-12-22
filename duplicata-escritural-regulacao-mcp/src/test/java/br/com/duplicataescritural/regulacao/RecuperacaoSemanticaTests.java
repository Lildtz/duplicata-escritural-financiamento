package br.com.duplicataescritural.regulacao;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecuperacaoSemanticaTests {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String DIGEST = "a".repeat(64);
    private static final String ARQUIVO = "indice-regulatorio.json";
    private final List<Chamada> chamadas = new CopyOnWriteArrayList<>();
    private final AtomicLong nanoTempo = new AtomicLong();
    private HttpServer servidor;
    private volatile String digest = DIGEST;
    private volatile String falhaEmbeddings;
    private volatile boolean consumirPrazo;
    @TempDir
    Path diretorio;

    @BeforeEach
    void iniciarServidorSimulado() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/tags", troca -> {
            chamadas.add(new Chamada(troca.getRequestMethod(), troca.getRequestURI().getPath(), null));
            byte[] corpo = JSON.writeValueAsBytes(Map.of("models", List.of(Map.of(
                    "name", OllamaEmbeddings.MODELO, "digest", digest))));
            try (troca) {
                troca.sendResponseHeaders(200, corpo.length);
                troca.getResponseBody().write(corpo);
            }
        });
        servidor.createContext("/api/embed", troca -> {
            try (troca) {
                var pedido = JSON.readTree(troca.getRequestBody().readAllBytes());
                chamadas.add(new Chamada(troca.getRequestMethod(), troca.getRequestURI().getPath(), pedido));
                if ("http".equals(falhaEmbeddings)) {
                    troca.sendResponseHeaders(503, -1);
                    return;
                }
                var entradas = pedido.path("input");
                if (consumirPrazo && entradas.get(0).asString().startsWith("task:")) {
                    nanoTempo.set(TimeUnit.SECONDS.toNanos(29));
                }
                var vetores = new float[entradas.size()][768];
                for (int i = 0; i < entradas.size(); i++) {
                    String entrada = entradas.get(i).asString();
                    int eixo = entrada.contains("Agenda Online é descrita") || entrada.contains("Pedi os dados")
                            ? 0 : entrada.startsWith("title:") ? 1 : 2;
                    vetores[i][eixo] = 1;
                }
                byte[] corpo = falhaEmbeddings == null
                        ? JSON.writeValueAsBytes(Map.of("model", OllamaEmbeddings.MODELO, "embeddings", vetores,
                                "prompt_eval_count", 42))
                        : falhaEmbeddings.getBytes(StandardCharsets.UTF_8);
                troca.sendResponseHeaders(200, corpo.length);
                troca.getResponseBody().write(corpo);
            }
        });
        servidor.createContext("/api/ps", troca -> {
            try (troca) {
                chamadas.add(new Chamada(troca.getRequestMethod(), troca.getRequestURI().getPath(), null));
                nanoTempo.set(TimeUnit.SECONDS.toNanos(30));
                byte[] corpo = "{\"models\":[]}".getBytes(StandardCharsets.UTF_8);
                troca.sendResponseHeaders(200, corpo.length);
                troca.getResponseBody().write(corpo);
            }
        });
        servidor.createContext("/api/chat", troca -> {
            try (troca) {
                chamadas.add(new Chamada(troca.getRequestMethod(), troca.getRequestURI().getPath(), null));
                troca.sendResponseHeaders(503, -1);
            }
        });
        servidor.start();
    }

    @AfterEach
    void pararServidorSimulado() {
        servidor.stop(0);
    }

    @Test
    void exportaApenasInferenciasDeEmbeddingComUsoDisponivel() throws IOException {
        var registro = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        var metricas = new MetricasOllama(registro);
        try (var local = new OllamaLocal(URI.create("http://127.0.0.1:" + servidor.getAddress().getPort()),
                System::nanoTime, System.nanoTime(), metricas)) {
            new OllamaEmbeddings(local).gerar(List.of("consulta confidencial fictícia"), DIGEST);
        }
        metricas.exportar(diretorio, Instant.ofEpochMilli(1797972077566L));
        assertEquals(3, chamadas.size());
        try (var arquivos = Files.walk(diretorio)) {
            var snapshot = arquivos.filter(arquivo -> arquivo.endsWith("snapshot.openmetrics")).findFirst().orElseThrow();
            var conteudo = Files.readString(snapshot);
            assertTrue(conteudo.contains("ia_inferencia_seconds_count{operacao=\"embedding\",provedor=\"ollama\",resultado=\"sucesso\"} 1"));
            assertTrue(conteudo.contains("ia_tokens_total{direcao=\"entrada\",operacao=\"embedding\",provedor=\"ollama\"} 42.0 1797972077.566"));
            assertFalse(conteudo.contains("direcao=\"saida\""));
            assertFalse(conteudo.contains("consulta confidencial"));
            assertFalse(conteudo.contains(DIGEST));
            assertFalse(conteudo.contains("ia_custo"));
        }
    }

    @Test
    void constroiEConsultaIndicePeloContratoHttpLocal() throws IOException {
        indexar();
        var arquivo = JSON.readTree(Files.readString(diretorio.resolve(ARQUIVO)));
        assertEquals(DIGEST, arquivo.path("digest").asString());
        assertEquals(8, arquivo.path("vetores").size());
        var pedido = chamadas.get(1).corpo();
        assertEquals(OllamaEmbeddings.MODELO, pedido.path("model").asString());
        assertEquals(8, pedido.path("input").size());
        assertTrue(pedido.path("input").get(0).asString().startsWith("title: Lei"));
        assertEquals(false, pedido.path("truncate").asBoolean(true));
        assertEquals(0, pedido.path("keep_alive").asInt(-1));
        assertEquals(0, pedido.path("options").path("num_gpu").asInt(-1));

        var resultado = consultar("Pedi os dados da carteira. Onde vejo o retorno?");
        assertEquals(0, resultado.codigo());
        assertTrue(resultado.saida().contains("Evidências por similaridade semântica."));
        assertTrue(resultado.saida().contains("[b3-mo-agenda-online]"));
        assertFalse(resultado.saida().contains("[b3-mo-opt-in]"));
        assertEquals("task: search result | query: Pedi os dados da carteira. Onde vejo o retorno?",
                chamadas.get(4).corpo().path("input").get(0).asString());
        assertEquals(List.of("GET /api/tags", "POST /api/embed", "GET /api/tags",
                "GET /api/tags", "POST /api/embed", "GET /api/tags"),
                chamadas.stream().map(c -> c.metodo() + " " + c.rota()).toList());
    }

    @Test
    void preservaLexicalEExigeIndiceELimiarExplicitos() {
        assertTrue(consultar("agenda online").saida().contains("[b3-mo-agenda-online]"));
        assertEquals(2, executar("Pedi os dados", "--indice", diretorio.toString()).codigo());
        assertEquals(2, executar("Pedi os dados", "--indice", diretorio.toString(), "--limiar", "NaN").codigo());
        assertTrue(executar("Pedi os dados").saida().contains("Nenhuma evidência"));
        assertTrue(chamadas.isEmpty());
    }

    @Test
    void filtraCoberturaEAbstemSeSemSimilaridadeSuficiente() {
        indexar();
        var foraDoTema = consultar("Qual a alíquota de importação?");
        assertTrue(foraDoTema.saida().contains("Nenhuma evidência"));
        assertFalse(foraDoTema.saida().contains("[b3"));
        var dataParcial = consultar("Pedi os dados da carteira", "--em", "2019-04-20");
        assertTrue(dataParcial.saida().contains("Nenhuma evidência"));
        assertFalse(dataParcial.saida().contains("[b3-mo-agenda-online]"));

        chamadas.clear();
        var semCobertura = consultar("resolucao art. 26", "--em", "2020-01-01");
        assertTrue(semCobertura.saida().contains("sem cobertura temporal verificada"));
        assertTrue(chamadas.isEmpty());
    }

    @Test
    void recusaIndiceDeOutroCatalogoAntesDeConsultarModelo() throws IOException {
        indexar();
        Path indice = diretorio.resolve(ARQUIVO);
        var dados = JSON.readTree(Files.readString(indice));
        Files.writeString(indice, Files.readString(indice).replace(dados.path("catalogo").asString(), "f".repeat(64)));
        chamadas.clear();
        assertTrue(consultar("Pedi os dados").erros().contains("Recuperação semântica indisponível"));
        assertTrue(chamadas.isEmpty());
    }

    @Test
    void recusaDigestDiferenteAntesDeGerarEmbeddingDaConsulta() {
        indexar();
        chamadas.clear();
        digest = "b".repeat(64);
        var resultado = consultar("Pedi os dados");
        assertTrue(resultado.saida().contains("Nenhuma evidência"));
        assertTrue(resultado.erros().contains("Recuperação semântica indisponível"));
        assertEquals(List.of("/api/tags"), chamadas.stream().map(Chamada::rota).toList());
    }

    @Test
    void prazoConsumidoEntreRecuperacaoESintesePreservaFichas() {
        indexar();
        consumirPrazo = true;
        chamadas.clear();
        var resultado = consultar("Pedi os dados da carteira", "--sintetizar");
        assertEquals(0, resultado.codigo());
        assertTrue(resultado.saida().contains("[b3-mo-agenda-online]"));
        assertTrue(resultado.erros().contains("Síntese indisponível ou inválida"));
        assertEquals(List.of("/api/tags", "/api/embed", "/api/tags", "/api/ps"),
                chamadas.stream().map(Chamada::rota).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http", "{", "{\"model\":\"embeddinggemma:300m-qat-q4_0\",\"embeddings\":[[1,0]]}"})
    void falhaDeEmbeddingsAbstemEPreservaIndiceAnterior(String falha) throws IOException {
        indexar();
        Path indice = diretorio.resolve(ARQUIVO);
        byte[] validado = Files.readAllBytes(indice);
        falhaEmbeddings = falha;
        var consulta = consultar("Pedi os dados");
        assertTrue(consulta.saida().contains("Nenhuma evidência"));
        assertTrue(consulta.erros().contains("Recuperação semântica indisponível"));
        assertEquals(4, executar("--indexar", diretorio.toString()).codigo());
        assertArrayEquals(validado, Files.readAllBytes(indice));
    }

    private void indexar() {
        var resultado = executar("--indexar", diretorio.toString());
        assertEquals(0, resultado.codigo(), resultado.erros());
    }

    private Resultado consultar(String consulta, String... opcoes) {
        String[] argumentos = {consulta, "--indice", diretorio.toString(), "--limiar", "0.8"};
        argumentos = Arrays.copyOf(argumentos, argumentos.length + opcoes.length);
        System.arraycopy(opcoes, 0, argumentos, 5, opcoes.length);
        return executar(argumentos);
    }

    private Resultado executar(String... argumentos) {
        var saida = new ByteArrayOutputStream();
        var erros = new ByteArrayOutputStream();
        URI endereco = URI.create("http://127.0.0.1:" + servidor.getAddress().getPort());
        int codigo = ConsultaRegulatoria.executar(argumentos, new PrintStream(saida, false, StandardCharsets.UTF_8),
                new PrintStream(erros, false, StandardCharsets.UTF_8), endereco, nanoTempo::get);
        return new Resultado(codigo, saida.toString(StandardCharsets.UTF_8), erros.toString(StandardCharsets.UTF_8));
    }

    private record Chamada(String metodo, String rota, JsonNode corpo) { }
    private record Resultado(int codigo, String saida, String erros) { }
}
