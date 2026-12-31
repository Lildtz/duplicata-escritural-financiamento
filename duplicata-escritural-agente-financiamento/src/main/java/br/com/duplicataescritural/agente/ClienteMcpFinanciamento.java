package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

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
    static final String SIMULAR = "simular_desconto_duplicatas";
    static final String PLANEJAR = "planejar_financiamento";
    private static final String REVISAO = "2025-11-25";
    static final JacksonMcpJsonMapper JSON = new JacksonMcpJsonMapper(JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build());

    public ContratoSimulacao descobrir(URI recurso, String token, SSLContext tls) {
        try (var sessao = abrir(recurso, token, tls)) {
            return sessao.descobrir(SIMULAR, () -> Duration.ofSeconds(5).toNanos());
        }
    }

    Sessao abrir(URI recurso, String token, SSLContext tls) {
        validarRecurso(recurso);
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Forneça o access token MCP.");
        }

        var transporte = HttpClientStreamableHttpTransport.builder("https://" + recurso.getRawAuthority())
                .endpoint("/mcp")
                .clientBuilder(HttpClient.newBuilder().sslContext(tls)
                        .proxy(HttpClient.Builder.NO_PROXY)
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

    static void validarRecurso(URI recurso) {
        if (!"https".equals(recurso.getScheme()) || !"127.0.0.1".equals(recurso.getHost())
                || recurso.getPort() == 0 || recurso.getPort() > 65535 || !"/mcp".equals(recurso.getRawPath())
                || recurso.getRawUserInfo() != null || recurso.getRawQuery() != null || recurso.getRawFragment() != null) {
            throw new IllegalArgumentException("Configure o recurso HTTPS local /mcp.");
        }
    }

    record Sessao(McpAsyncClient cliente) implements AutoCloseable {
        ContratoSimulacao descobrir(String nome, LongSupplier restante) {
            var selecionado = descobrirCatalogo(restante).get(nome);
            if (selecionado == null) {
                throw new ContratoIncompativel("Ferramenta MCP esperada ausente.");
            }
            return selecionado;
        }

        Map<String, ContratoSimulacao> descobrirCatalogo(LongSupplier restante) {
            try {
                return lerCatalogo(restante);
            } catch (JornadaSimulacao.Falha falha) {
                throw falha;
            } catch (ContratoIncompativel falha) {
                throw new ContratoIncompativel("Falha na inicialização ou na descoberta MCP.");
            } catch (Exception falha) {
                restante.getAsLong();
                // O SDK pode incluir JSON ou respostas remotas na mensagem da exceção.
                throw new IllegalStateException("Falha na inicialização ou na descoberta MCP.");
            }
        }

        private Map<String, ContratoSimulacao> lerCatalogo(LongSupplier restante) {
            var prazo = prazoDescoberta(restante);
            if (!REVISAO.equals(comContexto(cliente.initialize()).block(prazo).protocolVersion())) {
                throw new ContratoIncompativel("Revisão MCP incompatível.");
            }
            prazo = prazoDescoberta(restante);
            var pagina = comContexto(cliente.listTools()).block(prazo);
            if (pagina.nextCursor() != null || pagina.tools().isEmpty()) {
                throw new ContratoIncompativel("Catálogo MCP incompatível.");
            }
            var contratos = new HashMap<String, ContratoSimulacao>();
            for (var ferramenta : pagina.tools()) {
                var chave = ferramenta.name();
                if (contratos.containsKey(chave)) {
                    throw new ContratoIncompativel("Ferramenta MCP duplicada.");
                }
                contratos.put(chave, contrato(chave, ferramenta.inputSchema(), ferramenta.outputSchema()));
            }
            return Map.copyOf(contratos);
        }

        private static Duration prazoDescoberta(LongSupplier restante) {
            return Duration.ofNanos(Math.min(Duration.ofSeconds(5).toNanos(), restante.getAsLong()));
        }

        CallToolResult simular(Map<String, Object> argumentos, Duration prazo) {
            return chamar(SIMULAR, argumentos, prazo);
        }

        CallToolResult chamar(String nome, Map<String, Object> argumentos, Duration prazo) {
            return comContexto(cliente.callTool(CallToolRequest.builder().name(nome).arguments(argumentos).build()))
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
        return contrato(SIMULAR, entrada, saida);
    }

    static ContratoSimulacao contratoPlanejamentoLocal() {
        return contrato(PLANEJAR, null, null, false);
    }

    private static ContratoSimulacao contrato(String nome, Map<String, Object> entrada, Map<String, Object> saida) {
        return contrato(nome, entrada, saida, true);
    }

    private static ContratoSimulacao contrato(String nome, Map<String, Object> entrada, Map<String, Object> saida,
            boolean validarDescoberta) {
        var arquivo = switch (nome) {
            case SIMULAR -> "/simulacao-mcp-v1.json";
            case PLANEJAR -> "/planejamento-mcp-v1.json";
            default -> throw new ContratoIncompativel("Ferramenta MCP desconhecida.");
        };
        try (var recurso = ClienteMcpFinanciamento.class.getResourceAsStream(arquivo)) {
            if (recurso == null) {
                throw new IllegalStateException("Contrato MCP local ausente.");
            }
            var schemas = JSON.readValue(recurso.readAllBytes(), new TypeRef<Map<String, Map<String, Object>>>() { });
            if (validarDescoberta && (!schemas.get("entrada").equals(entrada) || !schemas.get("saida").equals(saida))) {
                throw new ContratoIncompativel("Schema MCP incompatível.");
            }
            var definicao = ToolDefinition.builder().name(nome)
                    .description(PLANEJAR.equals(nome)
                            ? "Busca uma composição entre os IUDs informados para atingir o líquido mínimo em BRL."
                            : "Simula desconto, IOF e tarifa para IUDs de uma fotografia de Agenda autorizada. "
                                    + "O resultado é uma estimativa transitória.")
                    .inputSchema(JSON.writeValueAsString(schemas.get("entrada"))).build();
            return new ContratoSimulacao(definicao, schemas.get("saida"));
        } catch (IOException falha) {
            throw new IllegalStateException("Contrato MCP local ilegível.", falha);
        }
    }

    public record ContratoSimulacao(ToolDefinition entrada, Map<String, Object> saida) { }

    static final class ContratoIncompativel extends IllegalStateException {
        ContratoIncompativel(String mensagem) {
            super(mensagem);
        }
    }
}
