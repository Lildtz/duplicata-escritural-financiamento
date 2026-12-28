package br.com.duplicataescritural.financiamento.mcp;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca.ENCONTRADO;
import static br.com.duplicataescritural.financiamento.mcp.RespostaFerramentaMcp.*;

final class PlanejarFinanciamentoMcp {
    static final String NOME = "planejar_financiamento";
    private static final Map<String, Object> DECIMAL = Map.of("type", "string", "pattern", "^[0-9]+(\\.[0-9]+)?$");
    private static final Map<String, Object> BRL = Map.of("type", "string", "pattern", "^[0-9]+(\\.[0-9]{1,2}0*)?$");
    private static final Map<String, Object> ENTRADA = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("referenciaAgenda", "iuds", "valorAlvoLiquido", "taxaDescontoMensal", "enquadramentoIof", "tarifa"),
            "properties", Map.of(
                    "referenciaAgenda", Map.of("type", "string", "pattern", VinculosSimulacaoMcp.FORMATO_REFERENCIA),
                    "iuds", Map.of("type", "array", "minItems", 1, "maxItems", 10, "uniqueItems", true,
                            "items", Map.of("type", "string", "pattern", "^[0-9]{20}$")),
                    "valorAlvoLiquido", BRL,
                    "taxaDescontoMensal", DECIMAL,
                    "enquadramentoIof", Map.of("type", "string", "enum", List.of("REGIME_GERAL_PJ", "SIMPLES_NACIONAL_COMPROVADO")),
                    "tarifa", BRL,
                    "concentracaoNominalMaximaPorSacado", DECIMAL,
                    "prazoMaximoDiasCorridos", Map.of("type", "integer", "minimum", 1, "maximum", Integer.MAX_VALUE)));

    private final ServicoPlanejamentoFinanciamento planejamento;
    private final VinculosSimulacaoMcp vinculos;

    PlanejarFinanciamentoMcp(ServicoPlanejamentoFinanciamento planejamento, VinculosSimulacaoMcp vinculos) {
        this.planejamento = planejamento;
        this.vinculos = vinculos;
    }

    Tool contrato() {
        return Tool.builder(NOME, ENTRADA)
                .description("Busca uma composição entre os IUDs informados para atingir o líquido mínimo em BRL. "
                        + "A taxa é uma fração mensal, a concentração é percentual e o prazo limita cada vencimento em dias corridos. "
                        + "O resultado é uma estimativa da fotografia autorizada.")
                .annotations(ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false).openWorldHint(true).build())
                .outputSchema(McpJsonDefaults.getMapper(), ResultadoPlanejamentoMcp.SCHEMA)
                .build();
    }

    CallToolResult executar(McpTransportContext contexto, CallToolRequest chamada) {
        if (!(contexto.get(VinculosSimulacaoMcp.CHAMADOR) instanceof VinculosSimulacaoMcp.Chamador chamador)) {
            return agendaInacessivel();
        }
        var argumentos = chamada.arguments();
        if (argumentos == null || !McpJsonDefaults.getSchemaValidator().validate(ENTRADA, argumentos).valid()) {
            return parametrosInvalidos();
        }

        var referencia = (String) argumentos.get("referenciaAgenda");
        var autorizada = vinculos.autorizar(chamador, referencia);
        if (autorizada.isEmpty()) return agendaInacessivel();
        var agenda = autorizada.orElseThrow();
        var iuds = ((List<?>) argumentos.get("iuds")).stream().map(String.class::cast).toList();
        Pedido pedido;
        try {
            var premissas = new PremissasCustos(EnquadramentoIof.valueOf((String) argumentos.get("enquadramentoIof")),
                    Optional.of(decimal(argumentos, "tarifa")));
            var concentracao = Optional.ofNullable((String) argumentos.get("concentracaoNominalMaximaPorSacado"))
                    .map(BigDecimal::new);
            var prazo = argumentos.get("prazoMaximoDiasCorridos");
            var prazoMaximo = prazo == null ? OptionalInt.empty()
                    : OptionalInt.of(new BigDecimal(prazo.toString()).intValueExact());
            pedido = new Pedido(decimal(argumentos, "valorAlvoLiquido"), decimal(argumentos, "taxaDescontoMensal"),
                    premissas, concentracao, prazoMaximo);
        } catch (IllegalArgumentException | ArithmeticException falha) {
            return parametrosInvalidos();
        }

        try {
            var busca = planejamento.planejar(agenda.recibo(), agenda.cnpjSacador(), iuds, pedido);
            return busca.estado() == ENCONTRADO ? resposta(ResultadoPlanejamentoMcp.converter(referencia, busca.valor()), false)
                    : falhaBusca(busca.estado());
        } catch (FalhaRegistradora falha) {
            return falhaRegistradora(falha);
        }
    }

    private static BigDecimal decimal(Map<String, Object> argumentos, String campo) {
        return new BigDecimal((String) argumentos.get(campo));
    }

    private static CallToolResult parametrosInvalidos() {
        return erro("PARAMETROS_INVALIDOS", "Argumentos incompatíveis com o contrato de planejamento.");
    }
}
