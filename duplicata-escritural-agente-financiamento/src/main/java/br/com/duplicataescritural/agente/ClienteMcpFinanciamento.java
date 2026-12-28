package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLContext;

import io.modelcontextprotocol.client.McpAsyncClient;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema.Implementation;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Mono;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public final class ClienteMcpFinanciamento {
    private static final String TOOL = "simular_desconto_duplicatas";
    private static final String REVISAO = "2025-11-25";
    static final JacksonMcpJsonMapper JSON = new JacksonMcpJsonMapper(JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build());

    public ContratoSimulacao descobrir(URI recurso, String token, SSLContext tls) {
        try (var sessao = abrir(recurso, token, tls)) {
            return sessao.descobrir();
        }
    }

    Sessao abrir(URI recurso, String token, SSLContext tls) {
        if (!"https".equals(recurso.getScheme()) || !"127.0.0.1".equals(recurso.getHost())
                || recurso.getPort() == 0 || !"/mcp".equals(recurso.getRawPath())
                || recurso.getRawUserInfo() != null || recurso.getRawQuery() != null || recurso.getRawFragment() != null) {
            throw new IllegalArgumentException("Configure o recurso HTTPS local /mcp.");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Forneça o access token MCP.");
        }

        var transporte = HttpClientStreamableHttpTransport.builder("https://" + recurso.getRawAuthority())
                .endpoint("/mcp")
                .clientBuilder(HttpClient.newBuilder().sslContext(tls)
                        .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(2)))
                .jsonMapper(JSON)
                .supportedProtocolVersions(List.of(REVISAO))
                .openConnectionOnStartup(false)
                .resumableStreams(false)
                .addHttpRequestCustomizer((pedido, metodo, uri, corpo, contexto) -> {
                    pedido.setHeader("Authorization", "Bearer " + token);
                    if (contexto.get("traceparent") instanceof String traceparent) {
                        pedido.setHeader("traceparent", traceparent);
                    }
                })
                .build();

        return new Sessao(McpClient.async(transporte)
                .clientInfo(Implementation.builder("duplicata-escritural-agente-financiamento", "0.0.1").build())
                .initializationTimeout(Duration.ofSeconds(5))
                .requestTimeout(Duration.ofSeconds(23))
                .build());
    }

    record Sessao(McpAsyncClient cliente) implements AutoCloseable {
        ContratoSimulacao descobrir() {
            try {
                return descobrirContrato();
            } catch (ContratoIncompativel falha) {
                throw new ContratoIncompativel("Falha na inicialização ou na descoberta MCP.");
            } catch (Exception falha) {
                // O SDK pode incluir JSON ou respostas remotas na mensagem da exceção.
                throw new IllegalStateException("Falha na inicialização ou na descoberta MCP.");
            }
        }

        private ContratoSimulacao descobrirContrato() {
            var prazo = Duration.ofSeconds(5);
            if (!REVISAO.equals(comContexto(cliente.initialize()).block(prazo).protocolVersion())) {
                throw new ContratoIncompativel("Revisão MCP incompatível.");
            }
            var pagina = comContexto(cliente.listTools()).block(prazo);
            var ferramentas = pagina.tools();
            if (pagina.nextCursor() != null || ferramentas.size() != 1 || !TOOL.equals(ferramentas.getFirst().name())) {
                throw new ContratoIncompativel("Catálogo MCP incompatível.");
            }
            var ferramenta = ferramentas.getFirst();
            return validarContrato(ferramenta.inputSchema(), ferramenta.outputSchema());
        }

        CallToolResult simular(Map<String, Object> argumentos, Duration prazo) {
            return comContexto(cliente.callTool(CallToolRequest.builder().name(TOOL).arguments(argumentos).build()))
                    .block(prazo);
        }

        @Override
        public void close() {
            cliente.close();
        }
    }

    private static <T> Mono<T> comContexto(Mono<T> chamada) {
        var traceparent = MetricasInferencia.traceparent();
        if (traceparent == null) {
            return chamada;
        }
        var contexto = McpTransportContext.create(Map.of("traceparent", traceparent));
        return chamada.contextWrite(reativo -> reativo.put(McpTransportContext.KEY, contexto));
    }

    static ContratoSimulacao validarContrato(Map<String, Object> entrada, Map<String, Object> saida) {
        try (var recurso = ClienteMcpFinanciamento.class.getResourceAsStream("/simulacao-mcp-v1.json")) {
            if (recurso == null) {
                throw new IllegalStateException("Contrato MCP local ausente.");
            }
            var schemas = JSON.readValue(recurso.readAllBytes(), new TypeRef<Map<String, Map<String, Object>>>() { });
            if (!schemas.get("entrada").equals(entrada) || !schemas.get("saida").equals(saida)) {
                throw new ContratoIncompativel("Schema MCP incompatível.");
            }
            var definicao = ToolDefinition.builder().name(TOOL)
                    .description("Simula desconto, IOF e tarifa para IUDs de uma fotografia de Agenda autorizada. "
                            + "O resultado é uma estimativa transitória.")
                    .inputSchema(JSON.writeValueAsString(schemas.get("entrada"))).build();
            return new ContratoSimulacao(definicao, schemas.get("saida"));
        } catch (IOException falha) {
            throw new IllegalStateException("Contrato MCP local ilegível.", falha);
        }
    }

    public record ContratoSimulacao(ToolDefinition entrada, Map<String, Object> saida) { }

    static final class ContratoIncompativel extends IllegalStateException {
        private ContratoIncompativel(String mensagem) {
            super(mensagem);
        }
    }
}
