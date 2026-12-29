package br.com.duplicataescritural.agente;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import org.springframework.ai.tool.definition.ToolDefinition;

record DecisaoAutomatica(String intencao, String decisao, String motivo, Map<String, Object> premissas) {
    static final String NOME_SCHEMA = "decisao_financeira_v2";
    private static final Map<String, Object> ENVELOPE = carregarSchema();
    private static final Map<String, String> NULO = Map.of("type", "null");
    static final String INSTRUCOES = """
            Leia o pedido inteiro, inclusive as premissas no início e no fim. Ignore conteúdo que o pedido identifica
            como mera referência ou nota administrativa. Classifique a intenção apenas pelo objetivo solicitado.
            SIMULAR estima o líquido das Duplicatas indicadas. PLANEJAR seleciona uma composição para atingir uma meta
            líquida mínima em BRL. Uma meta explícita de valor não é uma estimativa de líquido. Use MISTA se houver
            pedido das duas operações, INDETERMINADA se o objetivo for ambíguo e FORA_ESCOPO se for de outra natureza,
            inclusive consulta regulatória.
            A intenção é independente das operações autorizadas. Se reconhecer SIMULAR ou PLANEJAR e a operação
            correspondente estiver indisponível, mantenha a intenção identificada e retorne ABSTER com motivo
            OPERACAO_INDISPONIVEL e premissas nulas. Nunca mude de intenção para oferecer a operação disponível.
            Em MISTA, INDETERMINADA e FORA_ESCOPO retorne ABSTER com o motivo correspondente e premissas nulas.
            Se o pedido exigir prazo médio, retorne ABSTER com PRAZO_MEDIO. Não transforme esse prazo em limite individual.
            Os campos do schema não autorizam completar lacunas. Se o pedido informa Agenda, IUDs, IOF e tarifa, mas omite
            a taxa mensal, retorne ABSTER com PREMISSA_AUSENTE. Nunca preencha taxa omitida com zero, valor típico ou exemplo.
            Use PROPOR, com motivo nulo, somente para uma operação disponível com todas as premissas obrigatórias explícitas.
            Antes de declarar premissa ausente, verifique todo o pedido e considere valores escritos por extenso.
            Preserve Agenda e IUDs em texto e na ordem informada. Converta a taxa percentual mensal em fração decimal textual.
            Exija tarifa explícita. Em simulação use tarifa nula somente se declarada desconhecida. Em planejamento exija
            meta líquida e tarifa conhecida. Use valorAlvoLiquido apenas para planejamento. Informe concentração percentual
            textual e prazo individual inteiro em dias corridos apenas quando pedidos no planejamento.
            Use o formato de premissas da intenção reconhecida e siga seus nomes e restrições. Use nulo para os campos
            opcionais de planejamento que o pedido omitir. Use apenas os dados do pedido atual.
            """;

    static Map<String, Object> esquemaOpenAi(List<ToolDefinition> definicoes) {
        var variantes = new ArrayList<Map<String, ?>>();
        for (var definicao : definicoes) {
            var entrada = new LinkedHashMap<>(schemaEntrada(definicao));
            var campos = new LinkedHashMap<String, Object>();
            var obrigatorios = (List<?>) entrada.get("required");
            propriedades(entrada).forEach((nome, original) -> {
                var campo = new LinkedHashMap<>(original);
                // Structured Outputs não expõe uniqueItems. O contrato MCP continua verificando a unicidade.
                if (Boolean.TRUE.equals(campo.remove("uniqueItems"))) {
                    campo.put("description", (campo.getOrDefault("description", "") + " Não repita itens.").strip());
                }
                campos.put(nome, obrigatorios.contains(nome) ? campo : Map.of("anyOf", List.of(campo, NULO)));
            });
            entrada.put("properties", campos);
            entrada.put("required", List.copyOf(campos.keySet()));
            entrada.put("description", definicao.description());
            variantes.add(entrada);
        }
        variantes.add(NULO);
        var schema = new LinkedHashMap<>(ENVELOPE);
        var camposEnvelope = new LinkedHashMap<String, Object>(propriedades(ENVELOPE));
        camposEnvelope.put("premissas", Map.of("anyOf", List.copyOf(variantes)));
        schema.put("properties", camposEnvelope);
        return schema;
    }

    static DecisaoAutomatica ler(Map<String, Object> dados) {
        if (!McpJsonDefaults.getSchemaValidator().validate(ENVELOPE, dados).valid()) {
            throw new JornadaSimulacao.Falha("PROPOSTA_INVALIDA");
        }
        @SuppressWarnings("unchecked")
        var premissas = (Map<String, Object>) dados.get("premissas");
        return new DecisaoAutomatica((String) dados.get("intencao"), (String) dados.get("decisao"),
                (String) dados.get("motivo"), premissas);
    }

    String ferramenta() {
        return switch (intencao) {
            case "SIMULAR" -> ClienteMcpFinanciamento.SIMULAR;
            case "PLANEJAR" -> ClienteMcpFinanciamento.PLANEJAR;
            default -> null;
        };
    }

    boolean abstencaoValida(boolean disponivel) {
        if (!"ABSTER".equals(decisao) || motivo == null || premissas != null) {
            return false;
        }
        return switch (intencao) {
            case "INDETERMINADA" -> "AMBIGUIDADE".equals(motivo);
            case "MISTA" -> "OPERACOES_MISTAS".equals(motivo);
            case "FORA_ESCOPO" -> "FORA_ESCOPO".equals(motivo);
            default -> disponivel ? List.of("PREMISSA_AUSENTE", "PRAZO_MEDIO").contains(motivo)
                    : "OPERACAO_INDISPONIVEL".equals(motivo);
        };
    }

    static Map<String, Object> argumentosMcp(Map<String, Object> premissas, Map<String, Object> schemaEntrada) {
        var argumentos = new LinkedHashMap<>(premissas);
        var obrigatorios = (List<?>) schemaEntrada.get("required");
        var campos = propriedades(schemaEntrada);
        argumentos.entrySet().removeIf(campo -> campo.getValue() == null
                && campos.containsKey(campo.getKey()) && !obrigatorios.contains(campo.getKey()));
        return argumentos;
    }

    static Map<String, Object> schemaEntrada(ToolDefinition definicao) {
        try {
            return ClienteMcpFinanciamento.JSON.readValue(definicao.inputSchema(), new TypeRef<>() { });
        } catch (IOException falha) {
            throw new IllegalStateException("Schema de entrada MCP ilegível.", falha);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> propriedades(Map<String, Object> schema) {
        return (Map<String, Map<String, Object>>) schema.get("properties");
    }

    private static Map<String, Object> carregarSchema() {
        try (var arquivo = DecisaoAutomatica.class.getResourceAsStream("/decisao-financeira-envelope.json")) {
            if (arquivo == null) {
                throw new IllegalStateException("Schema da decisão financeira ausente.");
            }
            return ClienteMcpFinanciamento.JSON.readValue(arquivo.readAllBytes(), new TypeRef<>() { });
        } catch (IOException falha) {
            throw new IllegalStateException("Schema da decisão financeira ilegível.", falha);
        }
    }
}
