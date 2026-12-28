package br.com.duplicataescritural.financiamento.mcp;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;

final class SimularDescontoDuplicatasMcp {
    static final String NOME = "simular_desconto_duplicatas";
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(15), Duration.ofMillis(100), 15, 25);
    private static final String DECIMAL = "^[0-9]+(\\.[0-9]+)?$";
    private static final Map<String, Object> ENTRADA = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("referenciaAgenda", "iuds", "taxaDescontoMensal", "enquadramentoIof", "tarifa"),
            "properties", Map.of(
                    "referenciaAgenda", Map.of("type", "string", "pattern", VinculosSimulacaoMcp.FORMATO_REFERENCIA,
                            "description", "Referência de Agenda provisionada pelo Banco DUP."),
                    "iuds", Map.of("type", "array", "minItems", 1, "maxItems", 10, "uniqueItems", true,
                            "items", Map.of("type", "string", "pattern", "^[0-9]{20}$")),
                    "taxaDescontoMensal", Map.of("type", "string", "pattern", DECIMAL,
                            "description", "Fração decimal mensal, por exemplo 0.02 para 2% ao mês."),
                    "enquadramentoIof", Map.of("type", "string", "enum",
                            Arrays.stream(EnquadramentoIof.values()).map(Enum::name).toList()),
                    "tarifa", Map.of("type", List.of("string", "null"), "pattern", "^[0-9]+(\\.[0-9]{1,2}0*)?$",
                            "description", "Tarifa em BRL com valor exato em centavos. Null indica desconhecida.")));

    private final ServicoSimulacaoDescontoRde simulacao;
    private final VinculosSimulacaoMcp vinculos;

    SimularDescontoDuplicatasMcp(ServicoSimulacaoDescontoRde simulacao, VinculosSimulacaoMcp vinculos) {
        this.simulacao = simulacao;
        this.vinculos = vinculos;
    }

    Tool contrato() {
        return Tool.builder(NOME, ENTRADA)
                .description("Simula desconto, IOF e tarifa para IUDs de uma fotografia de Agenda autorizada. "
                        + "O resultado é uma estimativa transitória.")
                .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false).openWorldHint(true).build())
                .outputSchema(McpJsonDefaults.getMapper(), ResultadoSimulacaoMcp.SCHEMA)
                .build();
    }

    CallToolResult executar(McpTransportContext contexto, CallToolRequest pedido) {
        if (!(contexto.get(VinculosSimulacaoMcp.CHAMADOR) instanceof VinculosSimulacaoMcp.Chamador chamador)) {
            return agendaInacessivel();
        }
        var argumentos = pedido.arguments();
        if (argumentos == null) {
            return erro("PARAMETROS_INVALIDOS", "Envie os argumentos da ferramenta.");
        }
        if (!McpJsonDefaults.getSchemaValidator().validate(ENTRADA, argumentos).valid()) {
            return erro("PARAMETROS_INVALIDOS", "Argumentos incompatíveis com o schema da ferramenta.");
        }
        var referencia = (String) argumentos.get("referenciaAgenda");
        var autorizada = vinculos.autorizar(chamador, referencia);
        if (autorizada.isEmpty()) {
            return agendaInacessivel();
        }
        var agenda = autorizada.orElseThrow();
        var iuds = ((List<?>) argumentos.get("iuds")).stream().map(String.class::cast).toList();
        var taxa = new BigDecimal((String) argumentos.get("taxaDescontoMensal"));
        PremissasCustos premissas;
        try {
            var enquadramento = EnquadramentoIof.valueOf((String) argumentos.get("enquadramentoIof"));
            var tarifa = Optional.ofNullable((String) argumentos.get("tarifa")).map(BigDecimal::new);
            premissas = new PremissasCustos(enquadramento, tarifa);
        } catch (IllegalArgumentException falha) {
            return erro("PARAMETROS_INVALIDOS", "Informe as premissas fiscais e uma tarifa em centavos exatos ou nula.");
        }

        try {
            var busca = simulacao.simularComCustos(agenda.recibo(), agenda.cnpjSacador(), iuds, taxa, premissas, LIMITES);
            return switch (busca.estado()) {
                case ENCONTRADO -> resposta(ResultadoSimulacaoMcp.converter(referencia, busca.valor()), false);
                case NAO_ENCONTRADO -> agendaInacessivel();
                case NAO_DISPONIVEL -> erro("NAO_DISPONIVEL", "A fotografia da Agenda ainda não está disponível.");
                case LIMITE_ATINGIDO -> erro("LIMITE_ATINGIDO", "O orçamento da consulta RDE foi atingido.");
            };
        } catch (FalhaRegistradora falha) {
            return switch (falha.motivo()) {
                case RECURSO_NAO_ENCONTRADO, ACESSO_NEGADO -> agendaInacessivel();
                default -> erro(falha.motivo().name(), "A consulta RDE falhou.");
            };
        }
    }

    private static CallToolResult agendaInacessivel() {
        return erro("AGENDA_INACESSIVEL", "Agenda indisponível para esta solicitação.");
    }

    private static CallToolResult erro(String codigo, String mensagem) {
        return resposta(Map.of("estado", "FALHA", "codigo", codigo, "mensagem", mensagem), true);
    }

    private static CallToolResult resposta(Map<String, Object> resultado, boolean erro) {
        try {
            var texto = TextContent.builder(McpJsonDefaults.getMapper().writeValueAsString(resultado)).build();
            return CallToolResult.builder(List.of(texto)).isError(erro).structuredContent(resultado).build();
        } catch (IOException falha) {
            throw new IllegalStateException("Falha ao serializar resultado MCP", falha);
        }
    }
}
