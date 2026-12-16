package br.com.duplicataescritural.financiamento.consultarecebiveis.integracao;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Fixture externa: conhece contratos HTTP/configuração e provisiona somente o cadastro local.
final class SignatariaReal implements AutoCloseable {
    static final UUID SACADOR = UUID.randomUUID();
    static final UUID OUTRO_SACADOR = UUID.randomUUID();
    static final UUID SACADOR_SEM_TITULOS = UUID.randomUUID();
    static final UUID FINANCIADOR = SACADOR; // Igualdade de UUID não deve confundir os papéis.
    static final UUID OUTRO_FINANCIADOR = UUID.randomUUID();
    static final String CNPJ = "12ABC34501DE35";
    static final String OUTRO_CNPJ = "11222333000181";
    static final String CNPJ_SEM_TITULOS = "11444777000161";
    static final String TOKEN_SACADOR = token();
    static final String TOKEN_OUTRO_SACADOR = token();
    static final String TOKEN_SACADOR_SEM_TITULOS = token();
    static final String TOKEN_FINANCIADOR = token();
    static final String TOKEN_OUTRO_FINANCIADOR = token();
    static final String TOKEN_INVALIDO = token();
    private static final List<String> TOKENS = List.of(TOKEN_SACADOR, TOKEN_OUTRO_SACADOR,
            TOKEN_SACADOR_SEM_TITULOS, TOKEN_FINANCIADOR, TOKEN_OUTRO_FINANCIADOR, TOKEN_INVALIDO);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private static final Pattern PORTA = Pattern.compile("Tomcat started on port (\\d+)");
    final JsonMapper json = JsonMapper.builder().build();
    private final Path logApi;
    private final Path logWorker;
    private final Path logMigracao;
    private Execucao api;
    private Execucao worker;
    String url;

    SignatariaReal(Path log) {
        logApi = log;
        logWorker = log.resolveSibling(log.getFileName() + ".worker");
        logMigracao = log.resolveSibling(log.getFileName() + ".migracao");
    }

    void iniciar(PostgreSQLContainer postgres, String otlp) throws Exception {
        migrar(postgres);
        sql(postgres, "SELECT count(*) FROM escrituradora.flyway_schema_history WHERE success AND version IN ('1','2','3')", "3");
        cadastrar(postgres, SACADOR, CNPJ);
        cadastrar(postgres, OUTRO_SACADOR, OUTRO_CNPJ);
        cadastrar(postgres, SACADOR_SEM_TITULOS, CNPJ_SEM_TITULOS);
        iniciarProcessos(postgres, otlp, List.of(
                Map.of("sha256", digest(TOKEN_SACADOR), "sacador-id", SACADOR),
                Map.of("sha256", digest(TOKEN_OUTRO_SACADOR), "sacador-id", OUTRO_SACADOR),
                Map.of("sha256", digest(TOKEN_SACADOR_SEM_TITULOS), "sacador-id", SACADOR_SEM_TITULOS),
                Map.of("sha256", digest(TOKEN_FINANCIADOR), "financiador-id", FINANCIADOR),
                Map.of("sha256", digest(TOKEN_OUTRO_FINANCIADOR), "financiador-id", OUTRO_FINANCIADOR)), Map.of());
    }

    void reiniciar(PostgreSQLContainer postgres, String otlp, List<Map<String, Object>> identidades,
            Map<String, Object> propriedadesWorker) throws Exception {
        close();
        iniciarProcessos(postgres, otlp, identidades, propriedadesWorker);
    }

    private void migrar(PostgreSQLContainer postgres) throws Exception {
        var migracao = iniciarJar("api", logMigracao, conexao(postgres), "migrar");
        try {
            assertThat(migracao.processo().waitFor(60, TimeUnit.SECONDS)).as("Prazo da migration da Signatária").isTrue();
            assertThat(migracao.processo().exitValue()).as("Migration da Signatária em %s", logMigracao).isZero();
        } finally {
            encerrar(migracao);
        }
    }

    private Map<String, Object> conexao(PostgreSQLContainer postgres) {
        return Map.of("spring.datasource.url", postgres.getJdbcUrl(),
                "spring.datasource.username", postgres.getUsername(),
                "spring.datasource.password", postgres.getPassword());
    }

    private void iniciarProcessos(PostgreSQLContainer postgres, String otlp, List<Map<String, Object>> identidades,
            Map<String, Object> propriedadesWorker) throws Exception {
        var comum = new HashMap<>(conexao(postgres));
        comum.putAll(Map.of(
                "spring.profiles.active", "local",
                "server.port", "0",
                "server.address", "127.0.0.1",
                "management.opentelemetry.tracing.export.otlp.endpoint", otlp,
                "management.opentelemetry.tracing.export.schedule-delay", "100ms",
                "management.tracing.sampling.probability", "1.0",
                "management.otlp.metrics.export.enabled", "false"));
        var configuracaoApi = new HashMap<>(comum);
        configuracaoApi.put("signataria.autenticacao-local.tokens", identidades);
        var configuracaoWorker = new HashMap<>(comum);
        configuracaoWorker.put("signataria.escrituracao.processamento.habilitado", true);
        configuracaoWorker.put("signataria.escrituracao.processamento.polling", "100ms");
        configuracaoWorker.putAll(propriedadesWorker);
        api = iniciarJar("api", logApi, configuracaoApi);
        url = aguardarReadiness(api.processo(), logApi);
        worker = iniciarJar("worker", logWorker, configuracaoWorker);
        aguardarReadiness(worker.processo(), logWorker);
    }

    private Execucao iniciarJar(String executavel, Path log, Map<String, Object> configuracao, String... argumentos)
            throws IOException {
        var comando = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", System.getProperty("signataria." + executavel + ".jar")));
        comando.addAll(List.of(argumentos));
        comando.add("--spring.main.banner-mode=off");
        var builder = new ProcessBuilder(comando).redirectErrorStream(true);
        // Credenciais efêmeras não aparecem em argumentos, arquivos de configuração ou relatórios.
        builder.environment().put("SPRING_APPLICATION_JSON", json.writeValueAsString(configuracao));
        // A fixture é dona do arquivo para poder fechá-lo antes da limpeza do @TempDir no Windows.
        var destino = Files.newOutputStream(log);
        try {
            var processo = builder.start();
            var copia = new FutureTask<Void>(() -> {
                try (destino; var origem = processo.getInputStream()) {
                    origem.transferTo(destino);
                }
                return null;
            });
            Thread.startVirtualThread(copia);
            return new Execucao(processo, copia);
        } catch (IOException | RuntimeException falha) {
            destino.close();
            throw falha;
        }
    }

    private String aguardarReadiness(Process processo, Path log) {
        return await().alias("Readiness da Signatária: " + log).atMost(Duration.ofSeconds(60))
                .pollInterval(Duration.ofMillis(200)).until(() -> {
                    if (!processo.isAlive()) {
                        throw new IllegalStateException("Signatária encerrou durante o bootstrap: " + log);
                    }
                    var porta = PORTA.matcher(Files.readString(log));
                    if (!porta.find()) return null;
                    var origem = "http://127.0.0.1:" + porta.group(1);
                    var requisicao = HttpRequest.newBuilder(URI.create(origem + "/actuator/health/readiness"))
                            .timeout(Duration.ofSeconds(5)).GET().build();
                    return HTTP.send(requisicao, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
                            ? origem : null;
                }, Objects::nonNull);
    }

    HttpResponse<String> enviar(String token, String metodo, String caminho, Object corpo, String chave) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url + caminho)).timeout(Duration.ofSeconds(5));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (chave != null) request.header("Idempotency-Key", chave);
        if (corpo != null) request.header("Content-Type", "application/json");
        return HTTP.send(request.method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corpo))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    String logs() throws Exception {
        return Files.readString(logApi);
    }

    String logsWorker() throws IOException {
        return Files.readString(logWorker);
    }

    private void cadastrar(PostgreSQLContainer postgres, UUID id, String cnpj) throws Exception {
        // Não há endpoint de cadastro. A fixture não insere autorizações, processamentos ou duplicatas.
        sql(postgres, "INSERT INTO escrituradora.sacador VALUES ('" + id + "','" + cnpj
                + "','Sacador fictício','{\"logradouro\":\"Rua Teste\",\"numero\":\"1\",\"bairro\":\"Centro\","
                + "\"cep\":\"01001000\",\"municipioIbge\":\"3550308\",\"uf\":\"SP\"}', '2020-01-01',true)", "INSERT 0 1");
    }

    private void sql(PostgreSQLContainer postgres, String comando, String esperado) throws Exception {
        assertThat(executarSql(postgres, comando)).isEqualTo(esperado);
    }

    String iudDaFixture(PostgreSQLContainer postgres, UUID id) throws Exception {
        // Apenas a fixture da Signatária obtém o IUD local para fornecer a entrada do cenário.
        String iud = executarSql(postgres, "SELECT iud FROM escrituradora.duplicata WHERE id = '" + id + "'");
        assertThat(iud).matches("[0-9]{20}");
        return iud;
    }

    private String executarSql(PostgreSQLContainer postgres, String comando) throws Exception {
        var resultado = postgres.execInContainer("psql", "-U", postgres.getUsername(), "-d", postgres.getDatabaseName(),
                "-v", "ON_ERROR_STOP=1", "-tAc", comando);
        assertThat(resultado.getExitCode()).as("Provisionamento técnico/Flyway").isZero();
        return resultado.getStdout().strip();
    }

    @Override
    public void close() throws Exception {
        try {
            encerrar(api);
        } finally {
            encerrar(worker);
        }
        for (var log : List.of(logApi, logWorker, logMigracao)) {
            if (Files.exists(log)) verificarAusenciaDeCredenciais(Files.readString(log));
        }
    }

    private void encerrar(Execucao execucao) throws Exception {
        if (execucao == null) return;
        var processo = execucao.processo();
        if (processo.isAlive()) {
            // Process.destroy() pode fechar o pipe de logs no Linux durante transferTo().
            // Sinalize pelo handle e deixe a cópia consumir a saída até EOF.
            var handle = processo.toHandle();
            handle.destroy();
            if (!processo.waitFor(10, TimeUnit.SECONDS)) {
                handle.destroyForcibly();
                assertThat(processo.waitFor(10, TimeUnit.SECONDS)).as("Encerramento da Signatária").isTrue();
            }
        }
        execucao.copia().get(10, TimeUnit.SECONDS);
    }

    private record Execucao(Process processo, FutureTask<Void> copia) { }

    static void verificarAusenciaDeCredenciais(String conteudo) {
        assertThat(TOKENS.stream().noneMatch(t -> conteudo.contains(t) || conteudo.contains(digestSemErro(t))))
                .as("Sinais sem Bearers ou hashes de teste").isTrue();
    }

    private static String digestSemErro(String token) {
        try { return digest(token); } catch (Exception falha) { throw new IllegalStateException(falha); }
    }

    private static String token() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String digest(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    }
}
