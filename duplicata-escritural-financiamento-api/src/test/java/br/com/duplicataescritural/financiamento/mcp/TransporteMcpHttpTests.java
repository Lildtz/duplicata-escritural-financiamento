package br.com.duplicataescritural.financiamento.mcp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.time.LocalDate;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ENDPOINT;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ESCOPO;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.METADADOS;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TransporteMcpHttpTests {
    private static final String EMISSOR = "https://emissor.example.test";
    private static final String SENHA_FIXTURE = "somente-teste";
    private static final String SUJEITO = "financiador-fixture";
    private static final String CNPJ_FINANCIADOR = "12345678000195";
    private static final String CNPJ_SACADOR = "AB12CD34000190";
    private static final String CNPJ_SACADO = "12345678001299";
    private static final String RECIBO = "r".repeat(20);
    private static final String IUD = "0".repeat(19) + "1";
    private static final String OUTRO_IUD = "0".repeat(19) + "2";
    private static final Instant REFERENCIA = Instant.parse("2026-01-10T15:00:00Z");
    private static final Paginacao PRIMEIRA_PAGINA = new Paginacao(1, 25);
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
    private GatewayRde rde;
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
        var vinculo = "financiamento.mcp.financiadores[0]";
        var outroVinculo = "financiamento.mcp.financiadores[1]";
        contexto = new SpringApplicationBuilder(FinanciamentoApplication.class, FixtureRde.class)
                .profiles("local", "monitoramento")
                .initializers(ctx -> ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("mcp-fixture",
                        Map.ofEntries(Map.entry("server.port", porta), Map.entry("server.address", "127.0.0.1"),
                                Map.entry("server.ssl.enabled", true), Map.entry("server.ssl.key-store", chaves.toUri().toString()),
                                Map.entry("server.ssl.key-store-password", SENHA_FIXTURE),
                                Map.entry("financiamento.mcp.habilitado", true), Map.entry("financiamento.mcp.recurso", recurso),
                                Map.entry("financiamento.mcp.emissor", EMISSOR),
                                Map.entry("financiamento.mcp.chave-publica", publica.toUri().toString()),
                                Map.entry("financiamento.signataria.cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(vinculo + ".sujeito", SUJEITO),
                                Map.entry(vinculo + ".cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(vinculo + ".agendas[0].referencia", "agenda-fixture"),
                                Map.entry(vinculo + ".agendas[0].cnpj-sacador", CNPJ_SACADOR),
                                Map.entry(vinculo + ".agendas[0].id-processamento", RECIBO),
                                Map.entry(outroVinculo + ".sujeito", "outro-financiador-fixture"),
                                Map.entry(outroVinculo + ".cnpj-financiador", CNPJ_FINANCIADOR),
                                Map.entry(outroVinculo + ".agendas[0].referencia", "agenda-alheia"),
                                Map.entry(outroVinculo + ".agendas[0].cnpj-sacador", "AB12CD34000290"),
                                Map.entry(outroVinculo + ".agendas[0].id-processamento", "t".repeat(20)),
                                Map.entry("SIGNATARIA_TOKEN", "a".repeat(43)),
                                Map.entry("FINANCIAMENTO_METRICAS_USUARIO", "metricas-fixture"),
                                Map.entry("FINANCIAMENTO_METRICAS_SENHA_HASH",
                                        new BCryptPasswordEncoder(10).encode(SENHA_FIXTURE))))))
                .run("--logging.level.io.modelcontextprotocol.spec=DEBUG");
        rde = contexto.getBean("gatewayRdeFixture", GatewayRde.class);
        token = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO);
    }

    @BeforeEach
    void prepararGatewaySimulado() {
        reset(rde);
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
        assertThat(resultado.path("capabilities").has("tools")).isTrue();
        assertThat(enviar(bearer(post(ENDPOINT, INICIALIZADO))).statusCode()).isEqualTo(202);
        assertThat(enviar(bearer(post(ENDPOINT, PING))).statusCode()).isEqualTo(200);
        assertThat(enviar(bearer(pedido(ENDPOINT).GET())).statusCode()).isEqualTo(405);
        assertThat(enviar(post(ENDPOINT, PING)).statusCode()).isEqualTo(401);
    }

    @Test
    void listaSomenteAFerramentaDeSimulacaoComSchemas() throws Exception {
        var resultado = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/list", json.createObjectNode()))));
        var tools = resultado.path("tools");
        assertThat(tools.size()).isEqualTo(1);
        var tool = tools.get(0);
        assertThat(tool.path("name").asString()).isEqualTo("simular_desconto_duplicatas");
        assertThat(tool.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
        var entrada = tool.path("inputSchema");
        assertThat(entrada.path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(entrada.path("properties").path("taxaDescontoMensal").path("type").asString()).isEqualTo("string");
        assertThat(entrada.path("properties").path("iuds").path("maxItems").asInt()).isEqualTo(10);
        assertThat(tool.path("outputSchema").path("properties").has("custos")).isTrue();
        verifyNoInteractions(rde);
    }

    @Test
    void chamadorSemVinculoEAgendaAlheiaNaoConsultamRdeMesmoComHeadersForjados() throws Exception {
        var argumentos = argumentos("agenda-fixture");
        var sacador = assinar(EMISSOR, recurso, Instant.now().plusSeconds(600), ESCOPO, "sacador-fixture");
        var pedido = chamada(argumentos).header("Authorization", "Bearer " + sacador)
                .header("X-Subject", SUJEITO).header("X-CNPJ-Financiador", CNPJ_FINANCIADOR)
                .header("X-CNPJ-Sacador", CNPJ_SACADOR);
        var semVinculo = resultadoMcp(pedido);
        assertThat(semVinculo.path("isError").asBoolean()).isTrue();
        assertThat(codigo(semVinculo)).isEqualTo("AGENDA_INACESSIVEL");

        for (var referencia : List.of("agenda-alheia", "agenda-inexistente")) {
            var negado = resultadoMcp(bearer(chamada(argumentos(referencia))));
            assertThat(negado).isEqualTo(semVinculo);
        }
        assertThat(enviar(chamada(argumentos).header("X-Subject", SUJEITO)).statusCode()).isEqualTo(401);
        verifyNoInteractions(rde);
    }

    @Test
    void rejeitaArgumentosForaDoContratoAntesDeConsultarRde(CapturedOutput logs) throws Exception {
        var identidadeForjada = argumentos("agenda-fixture").put("cnpjSacador", CNPJ_SACADOR);
        var campoForjado = "marcador-campo-forjado-fixture";
        identidadeForjada.put(campoForjado, SUJEITO);
        var taxaNumerica = argumentos("agenda-fixture").put("taxaDescontoMensal", 0.02);
        var semTarifa = argumentos("agenda-fixture");
        semTarifa.remove("tarifa");
        var duplicados = argumentos("agenda-fixture");
        duplicados.putArray("iuds").add(IUD).add(IUD);
        var excesso = argumentos("agenda-fixture");
        var iuds = excesso.putArray("iuds");
        for (int i = 1; i <= 11; i++) {
            iuds.add(String.format("%020d", i));
        }
        for (var invalido : List.of(identidadeForjada, taxaNumerica, semTarifa, duplicados, excesso,
                argumentos("agenda-fixture").put("tarifa", "1.001"))) {
            var resultado = resultadoMcp(bearer(chamada(invalido)));
            assertThat(resultado.path("isError").asBoolean()).isTrue();
            assertThat(codigo(resultado)).isEqualTo("PARAMETROS_INVALIDOS");
            assertThat(resultado.toString()).doesNotContain(campoForjado);
        }
        assertThat(logs.getAll()).doesNotContain(campoForjado);
        verifyNoInteractions(rde);
    }

    @ParameterizedTest(name = "arguments {0}")
    @ValueSource(strings = {"ausente", "nulo"})
    void rejeitaArgumentosAusentesOuNulosAntesDeConsultarRde(String caso) throws Exception {
        var parametros = json.createObjectNode().put("name", "simular_desconto_duplicatas");
        if ("nulo".equals(caso)) {
            parametros.putNull("arguments");
        }
        var resultado = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/call", parametros))));
        assertThat(resultado.path("isError").asBoolean()).isTrue();
        assertThat(codigo(resultado)).isEqualTo("PARAMETROS_INVALIDOS");
        assertThat(resultado.path("structuredContent").path("mensagem").asString())
                .isEqualTo("Envie os argumentos da ferramenta.");
        verifyNoInteractions(rde);
    }

    @Test
    void simulaComPrecisaoDecimalEFotografiaDoRecorteProvisionado() throws Exception {
        var fotografia = fotografiaAutorizada();
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of()), fotografia));
        var argumentos = argumentos("agenda-fixture");
        argumentos.putArray("iuds").add(IUD).add(OUTRO_IUD);
        var resultado = resultadoMcp(bearer(chamada(argumentos)).header("X-CNPJ-Sacador", "AB12CD34000290"));
        assertThat(resultado.path("isError").asBoolean()).isFalse();
        var dados = resultado.path("structuredContent");
        assertThat(dados.path("estado").asString()).isEqualTo("CALCULADA");
        assertThat(dados.path("referenciaAgenda").asString()).isEqualTo("agenda-fixture");
        assertThat(dados.path("fotografia").path("referenciaEm").asString()).isEqualTo(REFERENCIA.toString());
        assertThat(dados.path("exclusoes").path(0).path("motivo").asString()).isEqualTo("AUSENTE_NA_FOTOGRAFIA");
        assertThat(dados.path("desconto").path("taxaDescontoMensal").asString())
                .isEqualTo("0.020000000000000000000000000001");
        assertThat(dados.path("desconto").path("encargoFinanceiroTotal").asString()).isEqualTo("300.00");
        assertThat(dados.path("desconto").path("valorAntecipadoTotalAntesDeTributosETarifas").asString()).isEqualTo("9700.00");
        assertThat(dados.path("custos").path("iof").path("valorTotal").asString()).isEqualTo("72.65");
        assertThat(dados.path("custos").path("valorLiquidoEstimado").asString()).isEqualTo("9617.35");
        assertThat(dados.toString()).doesNotContain(CNPJ_SACADO, CNPJ_SACADOR, RECIBO);
        assertThat(json.readTree(resultado.path("content").path(0).path("text").asString())).isEqualTo(dados);
        var ferramentas = resultadoMcp(bearer(post(ENDPOINT, mensagemMcp("tools/list", json.createObjectNode()))));
        var schema = McpJsonDefaults.getMapper().readValue(ferramentas.path("tools").path(0).path("outputSchema").toString(),
                new TypeRef<Map<String, Object>>() { });
        var validacao = McpJsonDefaults.getSchemaValidator().validate(schema, dados);
        assertThat(validacao.valid()).as("Validação do schema de saída: %s", validacao.errorMessage()).isTrue();
        var leituras = inOrder(rde);
        leituras.verify(rde).listarAgendas(PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarAgenda("agenda", PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarCarteira("agenda", "carteira");
        leituras.verify(rde).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
        leituras.verify(rde).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA);
        verifyNoMoreInteractions(rde);
    }

    @Test
    void distingueTarifaZeroDeDesconhecida() throws Exception {
        fotografiaAutorizada();
        var desconhecida = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").putNull("tarifa"))))
                .path("structuredContent").path("custos");
        assertThat(desconhecida.path("valorAposIofAntesDeTarifa").asString()).isEqualTo("9627.35");
        assertThat(desconhecida.has("valorLiquidoEstimado")).isFalse();
        assertThat(desconhecida.path("motivosSemLiquido").path(0).asString()).isEqualTo("TARIFA_DESCONHECIDA");
        var zero = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").put("tarifa", "0.00"))))
                .path("structuredContent").path("custos");
        assertThat(zero.path("tarifa").asString()).isEqualTo("0.00");
        assertThat(zero.path("valorLiquidoEstimado").asString()).isEqualTo("9627.35");
    }

    @Test
    void preservaEstadosSemCalculoComSeusMotivos() throws Exception {
        var fotografia = fotografiaAutorizada();
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of()), fotografia));
        var ausente = argumentos("agenda-fixture");
        ausente.putArray("iuds").add(OUTRO_IUD);
        var semItens = resultadoMcp(bearer(chamada(ausente))).path("structuredContent");
        assertThat(semItens.path("estado").asString()).isEqualTo("SEM_ITENS");
        assertThat(semItens.path("exclusoes").path(0).path("motivo").asString()).isEqualTo("AUSENTE_NA_FOTOGRAFIA");

        var impedida = resultadoMcp(bearer(chamada(argumentos("agenda-fixture").put("taxaDescontoMensal", "10"))))
                .path("structuredContent");
        assertThat(impedida.path("estado").asString()).isEqualTo("IMPEDIDA");
        assertThat(impedida.path("impedimentos").path(0).path("motivos").path(0).asString())
                .isEqualTo("VALOR_ANTECIPADO_NAO_POSITIVO");

        var desconhecida = new Medida(EstadoMedida.DESCONHECIDO, null);
        var medidas = new MedidasFinanceiras(desconhecida, desconhecida, desconhecida, desconhecida);
        var nominal = new BigDecimal("10000.00");
        var unidade = new Unidade(LocalDate.of(2026, 2, 24), 1, nominal, medidas);
        var item = new Duplicata(IUD, CNPJ_SACADO, nominal, unidade, medidas);
        when(rde.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of(item)), fotografia));
        var indeterminada = resultadoMcp(bearer(chamada(argumentos("agenda-fixture")))).path("structuredContent");
        assertThat(indeterminada.path("estado").asString()).isEqualTo("INDETERMINADA");
        assertThat(indeterminada.path("impedimentos").path(0).path("motivos").path(0).asString())
                .isEqualTo("SALDO_REMANESCENTE_DESCONHECIDO");
        for (var semCalculo : List.of(semItens, impedida, indeterminada)) {
            assertThat(semCalculo.propertyNames()).doesNotContain("desconto", "custos");
        }
    }

    @Test
    void falhaRdeNoSegundoIudSaiSemResultadoParcial() throws Exception {
        fotografiaAutorizada();
        var argumentos = argumentos("agenda-fixture");
        argumentos.putArray("iuds").add(IUD).add(OUTRO_IUD);
        when(rde.consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.TIMEOUT));

        var revogada = resultadoMcp(bearer(chamada(argumentos)));
        var alheia = resultadoMcp(bearer(chamada(argumentos("agenda-alheia"))));
        assertThat(revogada).isEqualTo(alheia);
        var timeout = resultadoMcp(bearer(chamada(argumentos)));
        assertThat(timeout.path("isError").asBoolean()).isTrue();
        assertThat(codigo(timeout)).isEqualTo("TIMEOUT");
        assertThat(timeout.path("structuredContent").propertyNames())
                .containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        verify(rde, times(2)).consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA);
        verify(rde, times(2)).consultarDuplicata("agenda", "carteira", OUTRO_IUD, null, PRIMEIRA_PAGINA);
    }

    @Test
    void encerraJornadaNoOrcamentoDeQuinzeLeiturasSemResultadoParcial() throws Exception {
        when(rde.listarAgendas(any(Paginacao.class))).thenAnswer(chamada -> {
            Paginacao pagina = chamada.getArgument(0);
            return new Pagina<>(List.of(new Agenda("outra", "t".repeat(20), "Fixture", EstadoAgenda.DISPONIVEL, REFERENCIA)),
                    pagina, 400, 16, REFERENCIA);
        });
        var resultado = resultadoMcp(bearer(chamada(argumentos("agenda-fixture"))));
        assertThat(resultado.path("isError").asBoolean()).isTrue();
        assertThat(codigo(resultado)).isEqualTo("LIMITE_ATINGIDO");
        assertThat(resultado.path("structuredContent").propertyNames())
                .containsExactlyInAnyOrder("estado", "codigo", "mensagem");
        for (int pagina = 1; pagina <= 15; pagina++) {
            verify(rde).listarAgendas(new Paginacao(pagina, 25));
        }
        verifyNoMoreInteractions(rde);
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
        return assinar(emissor, audiencia, expira, escopo, SUJEITO);
    }

    private String assinar(String emissor, String audiencia, Instant expira, String escopo, String sujeito) throws JOSEException {
        var claims = new JWTClaimsSet.Builder().issuer(emissor).subject(sujeito).audience(audiencia)
                .expirationTime(expira == null ? null : Date.from(expira)).claim("scope", escopo).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner(chave));
        return jwt.serialize();
    }

    private ObjectNode argumentos(String referencia) {
        var argumentos = json.createObjectNode().put("referenciaAgenda", referencia)
                .put("taxaDescontoMensal", "0.020000000000000000000000000001")
                .put("enquadramentoIof", "REGIME_GERAL_PJ").put("tarifa", "10.00");
        argumentos.putArray("iuds").add(IUD);
        return argumentos;
    }

    private HttpRequest.Builder chamada(ObjectNode argumentos) {
        return post(ENDPOINT, mensagemMcp("tools/call", json.createObjectNode()
                .put("name", "simular_desconto_duplicatas").set("arguments", argumentos)));
    }

    private String mensagemMcp(String metodo, ObjectNode parametros) {
        return json.createObjectNode().put("jsonrpc", "2.0").put("id", 3).put("method", metodo)
                .set("params", parametros).toString();
    }

    private JsonNode resultadoMcp(HttpRequest.Builder pedido) throws Exception {
        var resposta = enviar(pedido);
        assertThat(resposta.statusCode()).isEqualTo(200);
        var envelope = json.readTree(resposta.body());
        assertThat(envelope.has("result")).withFailMessage("Resposta MCP sem resultado: %s", envelope).isTrue();
        return envelope.get("result");
    }

    private static String codigo(JsonNode resultado) {
        return resultado.path("structuredContent").path("codigo").asString();
    }

    private Fotografia fotografiaAutorizada() {
        var fotografia = new Fotografia(REFERENCIA, REFERENCIA, VersaoFotografia.VERSIONADA);
        var saldo = new BigDecimal("10000.00");
        var zero = new Medida(EstadoMedida.COMPROVADO, BigDecimal.ZERO);
        var medidas = new MedidasFinanceiras(new Medida(EstadoMedida.COMPROVADO, saldo), zero, zero, zero);
        when(rde.listarAgendas(PRIMEIRA_PAGINA))
                .thenReturn(pagina(List.of(new Agenda("agenda", RECIBO, "Fixture", EstadoAgenda.DISPONIVEL, REFERENCIA))));
        when(rde.consultarAgenda("agenda", PRIMEIRA_PAGINA)).thenReturn(new DetalheAgenda("agenda", RECIBO, "Fixture",
                pagina(List.of(new Carteira("carteira", CNPJ_SACADOR, 1, List.of(CNPJ_SACADO))))));
        when(rde.consultarCarteira("agenda", "carteira")).thenReturn(new ResumoCarteira(
                "agenda", "carteira", CNPJ_SACADOR, 1, 1, saldo, medidas, fotografia));
        var unidade = new Unidade(LocalDate.of(2026, 2, 24), 1, saldo, medidas);
        when(rde.consultarDuplicata("agenda", "carteira", IUD, null, PRIMEIRA_PAGINA))
                .thenReturn(new BuscaDuplicata(pagina(List.of(new Duplicata(IUD, CNPJ_SACADO, saldo, unidade, medidas))), fotografia));
        return fotografia;
    }

    private static <T> Pagina<T> pagina(List<T> itens) {
        return new Pagina<>(itens, PRIMEIRA_PAGINA, itens.size(), itens.isEmpty() ? 0 : 1, REFERENCIA);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureRde {
        @Bean
        @Primary
        GatewayRde gatewayRdeFixture() {
            return mock(GatewayRde.class);
        }
    }

    private static String lerSaida(Process processo) {
        try {
            return new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return e.getMessage();
        }
    }
}
