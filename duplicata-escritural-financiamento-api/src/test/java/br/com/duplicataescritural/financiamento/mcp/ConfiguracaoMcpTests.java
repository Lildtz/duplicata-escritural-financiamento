package br.com.duplicataescritural.financiamento.mcp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.ENDPOINT;
import static br.com.duplicataescritural.financiamento.mcp.ConfiguracaoMcp.METADADOS;
import static org.assertj.core.api.Assertions.assertThat;

class ConfiguracaoMcpTests {
    private final WebApplicationContextRunner contexto = new WebApplicationContextRunner()
            .withUserConfiguration(ConfiguracaoMcp.class)
            .withPropertyValues("financiamento.mcp.habilitado=true", "server.address=127.0.0.1",
                    "server.ssl.enabled=true", "financiamento.mcp.recurso=https://127.0.0.1:8080/mcp",
                    "financiamento.mcp.emissor=https://emissor.example.test",
                    "financiamento.mcp.chave-publica=file:///fixture/emissor.pem");

    @Test
    void desabilitadoPorPadraoMesmoComPropriedadesDaAutoConfiguracaoDoSpringAi() throws Exception {
        try (var app = new SpringApplicationBuilder(FinanciamentoApplication.class).run("--server.port=0",
                "--server.address=127.0.0.1", "--spring.ai.mcp.server.enabled=true",
                "--spring.ai.mcp.server.protocol=SSE", "--spring.ai.mcp.server.streamable-http.mcp-endpoint=/outro")) {
            assertThat(app.getBeansOfType(ConfiguracaoMcp.class)).isEmpty();
            var base = "http://127.0.0.1:" + app.getEnvironment().getRequiredProperty("local.server.port");
            try (var http = HttpClient.newHttpClient()) {
                for (var rota : new String[] {ENDPOINT, METADADOS, "/sse", "/outro"}) {
                    var pedido = HttpRequest.newBuilder(URI.create(base + rota)).timeout(Duration.ofSeconds(5));
                    assertThat(http.send(pedido.GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode())
                            .isEqualTo(404);
                    assertThat(http.send(pedido.POST(HttpRequest.BodyPublishers.noBody()).build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(404);
                }
            }
        }
    }

    @Test
    void recusaHabilitacaoForaDoPerfilLocal() {
        contexto.run(app -> assertThat(app).getFailure()
                .hasRootCauseMessage("MCP exige perfil local, bind em 127.0.0.1 e HTTPS"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"server.address=0.0.0.0", "server.address=", "server.ssl.enabled=false",
            "server.port=8180", "server.servlet.context-path=/banco", "spring.mvc.servlet.path=/interno",
            "server.forward-headers-strategy=framework", "management.server.port=9090",
            "management.server.address=127.0.0.1", "financiamento.mcp.recurso=https://127.0.0.1/outro",
            "financiamento.mcp.emissor=http://emissor.example.test", "spring.security.filter.dispatcher-types=ERROR",
            "financiamento.mcp.chave-publica=https://emissor.example.test/chave.pem"})
    void recusaConfiguracaoIncompativel(String propriedade) {
        contexto.withPropertyValues("spring.profiles.active=local", propriedade)
                .run(app -> assertThat(app).getFailure().hasRootCauseInstanceOf(IllegalStateException.class));
    }
}
