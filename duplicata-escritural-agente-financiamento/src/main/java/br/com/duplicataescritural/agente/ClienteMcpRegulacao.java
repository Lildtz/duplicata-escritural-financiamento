package br.com.duplicataescritural.agente;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.opentelemetry.context.Context;

final class ClienteMcpRegulacao {
    private static final String FERRAMENTA = "consultar_regulacao";
    private static final String REVISAO = "2025-11-25";
    private static final int MAX_RESPOSTA_BYTES = 64 * 1024;
    private static final TypeRef<Map<String, Object>> OBJETO = new TypeRef<>() { };

    static String consultar(Path distribuicao, Map<String, Object> argumentos, List<String> opcoes) throws Exception {
        var comando = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", distribuicao.toAbsolutePath().resolve("lib") + java.io.File.separator + "*",
                "br.com.duplicataescritural.regulacao.ConsultaRegulatoria", "--mcp"));
        comando.addAll(opcoes);
        var metricas = MetricasInferencia.iniciar(() -> System.getenv(MetricasInferencia.DIRETORIO));
        return consultar(comando, argumentos, 40, metricas);
    }

    static String consultar(List<String> comando, Map<String, Object> argumentos, long prazoSegundos) throws Exception {
        return consultar(comando, argumentos, prazoSegundos, MetricasInferencia.DESATIVADAS);
    }

    static String consultar(List<String> comando, Map<String, Object> argumentos, long prazoSegundos,
            MetricasInferencia metricas) throws Exception {
        try (var etapa = metricas.etapa("regulatoria", "consulta_cliente")) {
            try {
                var resposta = executar(comando, argumentos, prazoSegundos, metricas);
                etapa.resultado("sucesso");
                return resposta;
            } catch (TimeoutException falha) {
                etapa.resultado("timeout");
                throw falha;
            }
        }
    }

    private static String executar(List<String> comando, Map<String, Object> argumentos, long prazoSegundos,
            MetricasInferencia metricas) throws Exception {
        var launcher = new ProcessBuilder(comando).redirectError(ProcessBuilder.Redirect.DISCARD);
        launcher.environment().keySet().removeIf(nome -> !List.of("SystemRoot", "WINDIR", "TEMP", "TMP")
                .stream().anyMatch(nome::equalsIgnoreCase));
        try {
            var diretorioMetricas = System.getenv(MetricasInferencia.DIRETORIO);
            if (!MetricasInferencia.emCi() && diretorioMetricas != null && !diretorioMetricas.isBlank()) {
                launcher.environment().put(MetricasInferencia.DIRETORIO, diretorioMetricas);
            }
        } catch (SecurityException | UnsupportedOperationException falha) {
            // A configuração opcional de métricas não condiciona a chamada MCP.
        }
        var processo = launcher.start();
        var consulta = new FutureTask<>(Context.current().wrap(() -> trocar(processo, argumentos, metricas)));
        try {
            Thread.startVirtualThread(consulta);
            return consulta.get(prazoSegundos, TimeUnit.SECONDS);
        } finally {
            try {
                if (consulta.cancel(true)) {
                    processo.destroyForcibly();
                }
                processo.getOutputStream().close();
                if (!processo.waitFor(1, TimeUnit.SECONDS)) {
                    processo.destroyForcibly();
                    if (!processo.waitFor(2, TimeUnit.SECONDS)) {
                        throw new IOException("Subprocesso regulatorio ainda ativo.");
                    }
                }
            } finally {
                if (processo.isAlive()) {
                    processo.destroyForcibly();
                }
                processo.getInputStream().close();
            }
        }
    }

    private static String trocar(Process processo, Map<String, Object> argumentos, MetricasInferencia metricas)
            throws IOException {
        var entrada = new BufferedInputStream(processo.getInputStream());
        var saida = new BufferedOutputStream(processo.getOutputStream());
        Map<?, ?> ferramenta;
        try (var etapa = metricas.etapa("regulatoria", "mcp_descoberta")) {
            var inicial = chamar(entrada, saida, 1, "initialize", Map.of("protocolVersion", REVISAO,
                    "capabilities", Map.of(), "clientInfo", Map.of("name", "agente-financiamento", "version", "1")));
            exigir(REVISAO.equals(inicial.get("protocolVersion")));
            enviar(saida, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"));
            var lista = chamar(entrada, saida, 2, "tools/list", Map.of());
            exigir(lista.get("nextCursor") == null);
            if (!(lista.get("tools") instanceof List<?> ferramentas) || ferramentas.size() != 1
                    || !(ferramentas.getFirst() instanceof Map<?, ?> encontrada)
                    || !FERRAMENTA.equals(encontrada.get("name"))) {
                throw new IOException("Catalogo MCP incompativel.");
            }
            ferramenta = encontrada;
            etapa.resultado("sucesso");
        }
        validar(ferramenta.get("inputSchema"), argumentos);
        try (var etapa = metricas.etapa("regulatoria", "mcp_chamada")) {
            var parametros = new HashMap<String, Object>(Map.of("name", FERRAMENTA, "arguments", argumentos));
            var traceparent = MetricasInferencia.traceparent();
            if (traceparent != null) {
                parametros.put("_meta", Map.of("traceparent", traceparent));
            }
            var resposta = chamar(entrada, saida, 3, "tools/call", parametros);
            var dados = resposta.get("structuredContent");
            exigir(!Boolean.TRUE.equals(resposta.get("isError")));
            validar(ferramenta.get("outputSchema"), dados);
            var json = McpJsonDefaults.getMapper().writeValueAsString(dados);
            etapa.resultado("sucesso");
            return json;
        }
    }

    private static void validar(Object schema, Object dados) throws IOException {
        exigir(schema instanceof Map<?, ?> mapa && "object".equals(mapa.get("type"))
                && mapa.get("required") instanceof List<?> campos && !campos.isEmpty()
                && dados instanceof Map<?, ?>);
        var contrato = McpJsonDefaults.getMapper().convertValue(schema, OBJETO);
        exigir(McpJsonDefaults.getSchemaValidator().validate(contrato, dados).valid());
    }

    private static Map<String, Object> chamar(BufferedInputStream entrada, BufferedOutputStream saida,
            int id, String metodo, Map<String, ?> parametros) throws IOException {
        enviar(saida, Map.of("jsonrpc", "2.0", "id", id, "method", metodo, "params", parametros));
        var linha = new ByteArrayOutputStream();
        for (int byteLido; (byteLido = entrada.read()) != '\n'; ) {
            exigir(byteLido != -1 && linha.size() < MAX_RESPOSTA_BYTES);
            linha.write(byteLido);
        }
        var mapper = McpJsonDefaults.getMapper();
        var mensagem = mapper.readValue(linha.toString(StandardCharsets.UTF_8), OBJETO);
        exigir("2.0".equals(mensagem.get("jsonrpc")) && Integer.valueOf(id).equals(mensagem.get("id"))
                && !mensagem.containsKey("error") && mensagem.get("result") instanceof Map<?, ?>);
        return mapper.convertValue(mensagem.get("result"), OBJETO);
    }

    private static void enviar(BufferedOutputStream saida, Map<String, ?> mensagem) throws IOException {
        saida.write(McpJsonDefaults.getMapper().writeValueAsString(mensagem).getBytes(StandardCharsets.UTF_8));
        saida.write('\n');
        saida.flush();
    }

    private static void exigir(boolean condicao) throws IOException {
        if (!condicao) {
            throw new IOException("Resposta ou argumentos MCP incompativeis.");
        }
    }

    private ClienteMcpRegulacao() { }
}
