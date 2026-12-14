package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.client.observation.ClientRequestObservationContext;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria.ContratoSignataria.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class SignatariaHttpTests {
    private HttpServer servidor;
    private final String token = token();

    @BeforeEach
    void iniciar() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.start();
    }

    @AfterEach void encerrar() { servidor.stop(0); }

    @Test
    void bootstrapLocalRealConsomeHttpComBearerEPaginacao() {
        var caminho = new AtomicReference<String>();
        var credencial = new AtomicReference<String>();
        servidor.createContext("/", exchange -> {
            caminho.set(exchange.getRequestURI().toString());
            credencial.set(exchange.getRequestHeaders().getFirst("Authorization"));
            var resposta = caminho.get().startsWith("/opt/") ? """
                    {"data":[],"meta":{"requestDateTime":"2026-12-09T12:00:00Z",
                    "pagina":1,"tamanhoPagina":20,"totalRegistros":0,"totalPaginas":0}}
                    """ : PAGINA;
            responder(exchange, 200, resposta);
        });
        try (var ctx = new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE).profiles("local")
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR")
                .initializers(contexto -> contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                        "conexao-http-de-teste", Map.of("SIGNATARIA_URL_BASE", url(), "SIGNATARIA_TOKEN", token,
                        "SIGNATARIA_TIMEOUT_CONEXAO", "2s", "SIGNATARIA_TIMEOUT_LEITURA", "2s")))).run()) {
            var resultado = ctx.getBean(ServicoConsultaRecebiveis.class).consultarDuplicatas(AUTORIZACAO, 0, 1);
            assertThat(resultado.resultado().itens().getFirst().valorNominal()).isEqualByComparingTo("999999999999.99");
            assertThat(resultado.consultadaEm()).isNotNull();
            assertThat(caminho.get()).isEqualTo(CAMINHO + "/duplicatas?pagina=0&tamanho=1");
            assertThat(credencial.get()).isEqualTo("Bearer " + token);

            var observacao = new AtomicReference<Observation.Context>();
            ctx.getBean(ObservationRegistry.class).observationConfig().observationHandler(new ObservationHandler<>() {
                @Override
                public boolean supportsContext(Observation.Context contexto) {
                    return contexto instanceof ClientRequestObservationContext;
                }

                @Override
                public void onStop(Observation.Context contexto) {
                    observacao.set(contexto);
                }
            });
            var financiador = "11222333000181";
            var sacador = "12ABC34501DE35";
            var optIns = ctx.getBean(GatewayRde.class).consultarOptIns(financiador, sacador, new GatewayRde.Paginacao(1, 20));
            assertThat(optIns.itens()).isEmpty();
            assertThat(caminho.get()).contains(financiador, sacador);
            assertThat(credencial.get()).isEqualTo("Bearer " + token);
            assertThat(observacao.get()).isNotNull();
            assertThat(observacao.get().getLowCardinalityKeyValue("uri").getValue()).contains("{financiador}");
            assertThat(observacao.get().getAllKeyValues().toString()).doesNotContain(financiador, sacador, token);
        }
    }

    @Test
    void timeoutDeLeituraConfiguradoEncerraEsperaSemRetry() {
        var liberar = new CountDownLatch(1);
        var chamadas = new AtomicInteger();
        servidor.createContext("/", exchange -> {
            chamadas.incrementAndGet();
            try {
                liberar.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        var gateway = new GatewayRegistradoraHttp(new ConfiguracaoSignataria()
                .clienteSignataria(conexao(Duration.ofMillis(200)), RestClient.builder()));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> gateway.consultarAutorizacao(AUTORIZACAO))
                            .isInstanceOfSatisfying(FalhaRegistradora.class,
                                    falha -> assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.TIMEOUT)));
            assertThat(chamadas.get()).isEqualTo(1);
        } finally {
            liberar.countDown();
        }
    }

    @Test
    void conexaoRecusadaProduzIndisponibilidadeExplicita() throws IOException {
        int porta;
        try (var reserva = new ServerSocket(0)) { porta = reserva.getLocalPort(); }
        var conexao = new ConexaoSignataria(URI.create("http://127.0.0.1:" + porta), token, Duration.ofSeconds(1), Duration.ofSeconds(1));
        var gateway = new GatewayRegistradoraHttp(new ConfiguracaoSignataria().clienteSignataria(conexao, RestClient.builder()));
        assertThatThrownBy(() -> gateway.consultarAutorizacao(AUTORIZACAO)).isInstanceOfSatisfying(FalhaRegistradora.class,
                falha -> assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.INDISPONIVEL));
    }

    @Test
    void naoSegueRedirecionamentoNemEnviaTokenAoDestino() throws IOException {
        var destino = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var chamadas = new AtomicInteger();
        destino.createContext("/", exchange -> {
            chamadas.incrementAndGet();
            responder(exchange, 200, AUTORIZACAO_ATIVA);
        });
        destino.start();
        servidor.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Location", "http://127.0.0.1:" + destino.getAddress().getPort() + "/destino");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });
        try {
            var cliente = new ConfiguracaoSignataria().clienteSignataria(conexao(Duration.ofSeconds(2)), RestClient.builder());
            var gateway = new GatewayRegistradoraHttp(cliente);
            assertThatThrownBy(() -> gateway.consultarAutorizacao(AUTORIZACAO)).isInstanceOfSatisfying(FalhaRegistradora.class,
                    falha -> assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.RESPOSTA_INCOMPATIVEL));
            assertThatThrownBy(() -> new GatewayRdeHttp(cliente).solicitarOptOut(AUTORIZACAO.toString()))
                    .isInstanceOfSatisfying(FalhaRegistradora.class, falha -> {
                        assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.RESPOSTA_INCOMPATIVEL);
                        assertThat(falha.resultadoIndeterminado()).isTrue();
                    });
            assertThat(chamadas.get()).isZero();
        } finally {
            destino.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH"})
    void rdeNaoReenviaComandoQuandoReciboNaoChega(String metodo) {
        var liberar = new CountDownLatch(1);
        var chamadas = new AtomicInteger();
        var pedido = new AtomicReference<String>();
        var credencial = new AtomicReference<String>();
        servidor.createContext("/", exchange -> {
            chamadas.incrementAndGet();
            pedido.set(exchange.getRequestMethod());
            credencial.set(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                liberar.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        var configuracao = new ConfiguracaoSignataria();
        var gateway = configuracao.gatewayRde(configuracao.clienteSignataria(conexao(Duration.ofMillis(500)), RestClient.builder()));
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertThatThrownBy(() -> {
                if (metodo.equals("POST")) {
                    var data = LocalDate.of(2026, 12, 9);
                    gateway.informarOptIn(new GatewayRde.InformeOptIn("11222333000181", "12ABC34501DE35", "TESTE", data, data, data));
                } else {
                    gateway.solicitarOptOut(AUTORIZACAO.toString());
                }
            }).isInstanceOfSatisfying(FalhaRegistradora.class, falha -> {
                assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.TIMEOUT);
                assertThat(falha.resultadoIndeterminado()).isTrue();
            }));
            assertThat(chamadas.get()).isEqualTo(1);
            assertThat(pedido.get()).isEqualTo(metodo);
            assertThat(credencial.get()).isEqualTo("Bearer " + token);
        } finally {
            liberar.countDown();
        }
    }

    private ConexaoSignataria conexao(Duration leitura) {
        return new ConexaoSignataria(URI.create(url()), token, Duration.ofSeconds(2), leitura);
    }

    private String url() { return "http://127.0.0.1:" + servidor.getAddress().getPort(); }

    private static void responder(HttpExchange exchange, int status, String corpo) throws IOException {
        byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }
}
