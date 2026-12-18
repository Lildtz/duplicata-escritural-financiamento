package br.com.duplicataescritural.financiamento.mcp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ENDPOINT;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ESCOPO;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.METADADOS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TransporteMcpHttpTests {
    private static final String EMISSOR = "https://emissor.example.test";
    private static final String SENHA_FIXTURE = "somente-teste";
    private static final String INICIALIZAR = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
            "capabilities":{},"clientInfo":{"name":"fixture","version":"1"}}}
            """;
    private static final String INICIALIZADO = """
            {"jsonrpc":"2.0","method":"notifications/initialized"}
            """;
    private static final String PING = """
            {"jsonrpc":"2.0","id":2,"method":"ping"}
            """;

    private final JsonMapper json = new JsonMapper();
    private ConfigurableApplicationContext contexto;
    private RSAPrivateKey chave;
    private SSLContext tls;
    private HttpClient http;
    private int porta;
    private String origem;
    private String recurso;
    private String token;

    @BeforeAll
    void iniciar(@TempDir Path diretorio) throws Exception {
        var chaves = diretorio.resolve("fixture.p12");
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        var processo = new ProcessBuilder(keytool, "-genkeypair", "-alias", "fixture",
                "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1",
                "-storetype", "PKCS12", "-keystore", chaves.toString(), "-storepass", SENHA_FIXTURE, "-validity", "2")
                .redirectErrorStream(true).start();
        assertThat(processo.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(processo.exitValue()).withFailMessage(() -> lerSaida(processo)).isZero();
        var senha = SENHA_FIXTURE.toCharArray();
        var deposito = KeyStore.getInstance(chaves.toFile(), senha);
        var certificado = deposito.getCertificate("fixture");
        chave = (RSAPrivateKey) deposito.getKey("fixture", senha);
        var publica = Files.writeString(diretorio.resolve("emissor.pem"), "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(certificado.getPublicKey().getEncoded())
                + "\n-----END PUBLIC KEY-----\n");

        var confianca = KeyStore.getInstance("PKCS12");
        confianca.load(null);
        confianca.setCertificateEntry("fixture", certificado);
        var gerenciador = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        gerenciador.init(confianca);
        tls = SSLContext.getInstance("TLS");
        tls.init(null, gerenciador.getTrustManagers(), null);
        http = HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
        try (var socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            porta = socket.getLocalPort();
        }
        origem = "https://127.0.0.1:" + porta;
        recurso = origem + ENDPOINT;
        contexto = new SpringApplicationBuilder(FinanciamentoApplication.class).profiles("local", "monitoramento")
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("mcp-fixture",
                        Map.ofEntries(Map.entry("server.port", porta), Map.entry("server.address", "127.0.0.1"),
                                Map.entry("server.ssl.enabled", true), Map.entry("server.ssl.key-store", chaves.toUri().toString()),
                                Map.entry("server.ssl.key-store-password", SENHA_FIXTURE),
                                Map.entry("financiamento.mcp.habilitado", true), Map.entry("financiamento.mcp.recurso", recurso),
                                Map.entry("financiamento.mcp.emissor", EMISSOR),
                                Map.entry("financiamento.mcp.chave-publica", publica.toUri().toString()),
                                Map.entry("SIGNATARIA_TOKEN", "a".repeat(43)),
                                Map.entry("FINANCIAMENTO_METRICAS_USUARIO", "metricas-fixture"),
                                Map.entry("FINANCIAMENTO_METRICAS_SENHA_HASH",
                                        new BCryptPasswordEncoder(10).encode(SENHA_FIXTURE))))))
                .run("--logging.level.io.modelcontextprotocol.spec=DEBUG");
        token = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO);
    }

    @AfterAll
    void parar() {
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void descobreRecursoEInicializaSemSessao() throws Exception {
        var desafio = enviar(post(ENDPOINT, INICIALIZAR));
        assertThat(desafio.statusCode()).isEqualTo(401);
        var cabecalho = desafio.headers().firstValue("WWW-Authenticate").orElseThrow();
        assertThat(cabecalho).contains("resource_metadata=\"" + origem + METADADOS + "\"", "scope=\"" + ESCOPO + "\"");
        var metadados = enviar(pedido(METADADOS).GET());
        assertThat(metadados.statusCode()).isEqualTo(200);
        assertThat(metadados.headers().firstValue("Content-Type")).contains("application/json");
        var documento = json.readTree(metadados.body());
        assertThat(documento.path("resource").asString()).isEqualTo(recurso);
        assertThat(documento.path("authorization_servers").path(0).asString()).isEqualTo(EMISSOR);
        assertThat(documento.path("scopes_supported").path(0).asString()).isEqualTo(ESCOPO);
        assertThat(documento.path("bearer_methods_supported").path(0).asString()).isEqualTo("header");

        var resposta = enviar(bearer(post(ENDPOINT, INICIALIZAR)).header("Origin", origem));
        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.headers().firstValue("Mcp-Session-Id")).isEmpty();
        assertThat(resposta.headers().firstValue("Set-Cookie")).isEmpty();
        var resultado = json.readTree(resposta.body()).path("result");
        assertThat(resultado.path("protocolVersion").asString()).isEqualTo("2025-11-25");
        assertThat(resultado.path("capabilities").has("tools")).isFalse();
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZADO))).statusCode()).isEqualTo(202);
        assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(200);
        assertThat(enviar(bearer(pedido(ENDPOINT).GET())).statusCode()).isEqualTo(405);
        assertThat(enviar(post(ENDPOINT, PING)).statusCode()).isEqualTo(401);
    }

    @Test
    void naoRegistraPayloadJsonComDebugNoPacoteDoSdk(CapturedOutput logs) throws Exception {
        assertThat(LoggerFactory.getLogger("io.modelcontextprotocol.spec").isDebugEnabled()).isTrue();
        var marcador = "marcador-payload-mcp-fixture";
        var corpo = INICIALIZAR.replace("\"name\":\"fixture\"", "\"name\":\"" + marcador + "\"");
        var resposta = enviar(bearer(post(ENDPOINT, corpo)));
        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(resposta.body()).path("result").path("protocolVersion").asString())
                .isEqualTo("2025-11-25");
        assertThat(logs.getAll()).doesNotContain(marcador);
    }

    @Test
    void exigeTokenDoEmissorRecursoEComValidadeEScopo() throws Exception {
        var futuro = Instant.now().plusSeconds(600);
        int separadorAssinatura = token.lastIndexOf('.');
        var assinatura = Base64.getUrlDecoder().decode(token.substring(separadorAssinatura + 1));
        assinatura[0] ^= 1;
        var assinaturaInvalida = token.substring(0, separadorAssinatura + 1)
                + Base64.getUrlEncoder().withoutPadding().encodeToString(assinatura);
        for (var invalido : new String[] {"invalido", assinaturaInvalida,
                assinar("https://outro.example.test", recurso, futuro, ESCOPO),
                assinar(EMISSOR, origem + "/outro", futuro, ESCOPO),
                assinar(EMISSOR, recurso, Instant.now().minusSeconds(300), ESCOPO),
                assinar(EMISSOR, recurso, null, ESCOPO)}) {
            var resposta = enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Bearer " + invalido));
            assertThat(resposta.statusCode()).isEqualTo(401);
            assertThat(resposta.headers().firstValue("WWW-Authenticate").orElseThrow())
                    .contains("error=\"invalid_token\"", origem + METADADOS);
        }
        var semEscopo = assinar(EMISSOR, recurso, futuro, "outro");
        var proibido = enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Bearer " + semEscopo));
        assertThat(proibido.statusCode()).isEqualTo(403);
        assertThat(proibido.headers().firstValue("WWW-Authenticate").orElseThrow()).contains("insufficient_scope");
    }

    @Test
    void validaOrigemRotasEIsolaMonitoramento() throws Exception {
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZAR)).header("Origin", "https://outro.example.test"))
                .statusCode()).isEqualTo(403);
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZAR)).headers("Origin", origem, "Origin", origem))
                .statusCode()).isEqualTo(403);
        assertThat(enviar(pedido(METADADOS).GET().header("Origin", "null")).statusCode()).isEqualTo(403);
        assertThat(enviar(bearer(post(ENDPOINT, PING)).setHeader("MCP-Protocol-Version", "2099-01-01"))
                .statusCode()).isEqualTo(400);
        assertThat(enviar(pedido("/actuator/health").GET()).statusCode()).isEqualTo(200);
        assertThat(enviar(bearer(pedido("/actuator/prometheus").GET())).statusCode()).isEqualTo(401);
        var basico = Base64.getEncoder().encodeToString(("metricas-fixture:" + SENHA_FIXTURE)
                .getBytes(StandardCharsets.UTF_8));
        assertThat(enviar(pedido("/actuator/prometheus").GET().header("Authorization", "Basic " + basico))
                .statusCode()).isEqualTo(200);
        assertThat(enviar(post(ENDPOINT, INICIALIZAR).header("Authorization", "Basic " + basico))
                .statusCode()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/mcp/", "/mcp/outro", "/mcp;parametro=1", "/%6dcp"})
    void variantesDaRotaNaoContornamAutenticacao(String rota) throws Exception {
        assertThat(enviar(post(rota, INICIALIZAR)).statusCode()).isBetween(400, 499);
    }

    @Test
    void mvcRecusaRotasAlcancadasSemACadeiaDedicada() throws Exception {
        var semFiltros = MockMvcBuilders.webAppContextSetup((WebApplicationContext) contexto).build();
        semFiltros.perform(get(METADADOS).secure(true)).andExpect(status().isNotFound());
        semFiltros.perform(get(ENDPOINT).secure(true)).andExpect(status().isNotFound());
    }

    @Test
    void rejeitaCorpoAcimaDoTetoComOuSemContentLength() throws Exception {
        var tamanhoLimite = PING + " ".repeat(16 * 1024 - PING.length());
        assertThat(enviar(bearer(post(ENDPOINT, tamanhoLimite))).statusCode()).isEqualTo(200);
        var grande = tamanhoLimite + " ";
        assertThat(enviar(bearer(post(ENDPOINT, grande))).statusCode()).isEqualTo(413);
        var fragmentado = post(ENDPOINT, grande).POST(HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream(grande.getBytes(StandardCharsets.UTF_8))));
        assertThat(enviar(bearer(fragmentado)).statusCode()).isEqualTo(413);
    }

    @Test
    void rejeitaTerceiroPostEnquantoDoisCorposEstaoEmLeitura() throws Exception {
        try (var primeira = iniciarCorpoFragmentado(); var segunda = iniciarCorpoFragmentado()) {
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(503));
        }
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(200));
    }

    private SSLSocket iniciarCorpoFragmentado() throws IOException {
        var socket = (SSLSocket) tls.getSocketFactory().createSocket("127.0.0.1", porta);
        try {
            socket.setSoTimeout(5000);
            socket.startHandshake();
            var requisicao = "POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:" + porta
                    + "\r\nAccept: application/json, text/event-stream\r\nContent-Type: application/json"
                    + "\r\nMCP-Protocol-Version: 2025-11-25\r\nAuthorization: Bearer " + token
                    + "\r\nTransfer-Encoding: chunked\r\n\r\n1\r\n{\r\n";
            socket.getOutputStream().write(requisicao.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private HttpRequest.Builder pedido(String caminho) {
        return HttpRequest.newBuilder(URI.create(origem + caminho)).timeout(Duration.ofSeconds(5));
    }

    private HttpRequest.Builder post(String caminho, String corpo) {
        return pedido(caminho).header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json").header("MCP-Protocol-Version", "2025-11-25")
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
    }

    private HttpRequest.Builder bearer(HttpRequest.Builder pedido) {
        return pedido.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> enviar(HttpRequest.Builder pedido) throws IOException, InterruptedException {
        return http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String assinar(String emissor, String audiencia, Instant expira, String escopo) throws JOSEException {
        var claims = new JWTClaimsSet.Builder().issuer(emissor).subject("financiador-fixture").audience(audiencia)
                .expirationTime(expira == null ? null : Date.from(expira)).claim("scope", escopo).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(chave));
        return jwt.serialize();
    }

    private static String lerSaida(Process processo) {
        try {
            return new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return e.getMessage();
        }
    }
}
