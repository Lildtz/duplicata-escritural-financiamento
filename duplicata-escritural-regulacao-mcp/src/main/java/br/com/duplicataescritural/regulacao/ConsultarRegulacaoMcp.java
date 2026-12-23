package br.com.duplicataescritural.regulacao;

import java.io.InputStream;
import java.io.PrintStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Semaphore;

import br.com.duplicataescritural.regulacao.CatalogoRegulatorio.Evidencia;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;

record ConsultarRegulacaoMcp(ConsultaCatalogo consulta, Semaphore chamadaAtiva) {
    private static final Map<String, Object> ENTRADA = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("pergunta"), "properties", Map.of(
                    "pergunta", Map.of("type", "string", "minLength", 1, "maxLength", 500),
                    "dataReferencia", Map.of("type", "string", "pattern", "^[0-9]{4}-[0-9]{2}-[0-9]{2}$"),
                    "sintetizar", Map.of("type", "boolean", "default", false)));
    private static final String SAIDA = """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["estado", "catalogoSha256", "recuperacao", "fichas", "sintese"],
              "properties": {
                "estado": {"enum": ["ENCONTRADA", "SEM_EVIDENCIAS", "SEM_COBERTURA_TEMPORAL"]},
                "catalogoSha256": {"$ref": "#/$defs/sha256"},
                "recuperacao": {"enum": ["LEXICAL", "SEMANTICA", "SEMANTICA_INDISPONIVEL"]},
                "fichas": {"type": "array", "maxItems": 5, "items": {"$ref": "#/$defs/ficha"}},
                "sintese": {
                  "type": "object",
                  "additionalProperties": false,
                  "required": ["estado", "afirmacoes"],
                  "properties": {
                    "estado": {"enum": ["NAO_SOLICITADA", "SEM_FICHAS", "SEM_EVIDENCIAS", "GERADA", "INDISPONIVEL"]},
                    "afirmacoes": {"type": "array", "maxItems": 3, "items": {"$ref": "#/$defs/afirmacao"}}
                  }
                }
              },
              "$defs": {
                "sha256": {"type": "string", "pattern": "^[a-f0-9]{64}$"},
                "dataOpcional": {"type": ["string", "null"], "format": "date"},
                "ficha": {
                  "type": "object",
                  "additionalProperties": false,
                  "required": ["id", "tipo", "orgao", "documento", "edicao", "consultadoEm", "vigenteDesde",
                    "vigenteAte", "coberturaDesde", "coberturaAte", "sha256Fonte", "url", "localizador", "nota"],
                  "properties": {
                    "id": {"type": "string"},
                    "tipo": {"enum": ["LEI", "NORMA", "CONVENCAO", "MANUAL"]},
                    "orgao": {"type": "string"},
                    "documento": {"type": "string"},
                    "edicao": {"type": "string"},
                    "consultadoEm": {"type": "string", "format": "date"},
                    "vigenteDesde": {"$ref": "#/$defs/dataOpcional"},
                    "vigenteAte": {"$ref": "#/$defs/dataOpcional"},
                    "coberturaDesde": {"$ref": "#/$defs/dataOpcional"},
                    "coberturaAte": {"$ref": "#/$defs/dataOpcional"},
                    "sha256Fonte": {"anyOf": [{"$ref": "#/$defs/sha256"}, {"type": "null"}]},
                    "url": {"type": "string", "format": "uri"},
                    "localizador": {"type": "string"},
                    "nota": {"type": "string"}
                  }
                },
                "afirmacao": {
                  "type": "object",
                  "additionalProperties": false,
                  "required": ["texto", "ids"],
                  "properties": {
                    "texto": {"type": "string", "minLength": 1, "maxLength": 400},
                    "ids": {"type": "array", "minItems": 1, "maxItems": 3, "uniqueItems": true,
                      "items": {"type": "string"}}
                  }
                }
              }
            }
            """;

    static void iniciar(ConsultaCatalogo consulta, InputStream entrada, PrintStream protocolo, PrintStream erros) {
        System.setOut(erros);
        var mapper = McpJsonDefaults.getMapper();
        var transporte = new StdioServerTransportProvider(mapper, entrada, protocolo, 8192);
        var contrato = Tool.builder("consultar_regulacao", ENTRADA)
                .description("Consulta fichas regulatórias locais por pergunta e data opcional. "
                        + "Pode sintetizar as evidências recuperadas para fins informativos.")
                .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false)
                        .openWorldHint(false).build())
                .outputSchema(mapper, SAIDA).build();
        var ferramenta = new ConsultarRegulacaoMcp(consulta, new Semaphore(1));
        McpServer.sync(transporte).serverInfo("duplicata-escritural-regulacao-mcp", "0.0.1")
                .validateToolInputs(false)
                .toolCall(contrato, (sessao, pedido) -> ferramenta.executar(pedido))
                .build();
    }

    private CallToolResult executar(CallToolRequest pedido) {
        long inicio = System.nanoTime();
        try (var etapa = consulta.metricas().chamadaMcp(pedido.meta())) {
            var resposta = consultar(pedido.arguments(), inicio);
            etapa.resultado(Boolean.TRUE.equals(resposta.isError()) ? "rejeitada" : "sucesso");
            return resposta;
        }
    }

    private CallToolResult consultar(Map<String, Object> args, long inicio) {
        if (args == null || !McpJsonDefaults.getSchemaValidator().validate(ENTRADA, args).valid()) {
            return erro("Argumentos incompatíveis com o schema da consulta regulatória.");
        }
        if (!chamadaAtiva.tryAcquire()) {
            return erro("Consulta regulatória ocupada.");
        }
        try {
            var data = (String) args.get("dataReferencia");
            var resultado = consulta.consultar((String) args.get("pergunta"), data == null ? null : LocalDate.parse(data),
                    Boolean.TRUE.equals(args.get("sintetizar")), System::nanoTime, inicio);
            var afirmacoes = resultado.afirmacoes().stream().map(a -> Map.of("texto", a.texto(),
                    "ids", a.referencias().stream().map(Evidencia::id).toList())).toList();
            return CallToolResult.builder().structuredContent(Map.of(
                    "estado", resultado.estado().name(), "catalogoSha256", consulta.catalogo().revisao(),
                    "recuperacao", resultado.recuperacao().name(),
                    "fichas", resultado.fichas().stream().map(ConsultarRegulacaoMcp::ficha).toList(),
                    "sintese", Map.of("estado", resultado.sintese().name(), "afirmacoes", afirmacoes)))
                    .build();
        } catch (IllegalArgumentException | DateTimeParseException falha) {
            return erro("Pergunta ou data de referência inválida.");
        } finally {
            chamadaAtiva.release();
        }
    }

    private static Map<String, Object> ficha(Evidencia e) {
        var ficha = new LinkedHashMap<String, Object>();
        ficha.put("id", e.id());
        ficha.put("tipo", e.tipo().name());
        ficha.put("orgao", e.orgao());
        ficha.put("documento", e.documento());
        ficha.put("edicao", e.edicao());
        ficha.put("consultadoEm", e.consultadoEm().toString());
        ficha.put("vigenteDesde", Objects.toString(e.vigenteDesde(), null));
        ficha.put("vigenteAte", Objects.toString(e.vigenteAte(), null));
        ficha.put("coberturaDesde", Objects.toString(e.coberturaDesde(), null));
        ficha.put("coberturaAte", Objects.toString(e.coberturaAte(), null));
        ficha.put("sha256Fonte", e.sha256Fonte().equals("-") ? null : e.sha256Fonte());
        ficha.put("url", e.url().toString());
        ficha.put("localizador", e.localizador());
        ficha.put("nota", e.nota());
        return ficha;
    }

    private static CallToolResult erro(String mensagem) {
        return CallToolResult.builder(List.of(TextContent.builder(mensagem).build())).isError(true).build();
    }
}
