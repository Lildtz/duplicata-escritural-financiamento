package br.com.duplicataescritural.financiamento.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Selecionada;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.*;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DescontoPorDuplicata;

final class ResultadoPlanejamentoMcp {
    static final String SCHEMA = """
            {
              "type": "object", "additionalProperties": false, "required": ["estado"],
              "properties": {
                "estado": {"enum": ["ATENDIDO", "INSUFICIENTE_NO_RECORTE", "INDETERMINADO", "FALHA"]},
                "codigo": {"$ref": "#/$defs/codigo"},
                "mensagem": {"type": "string"},
                "referenciaAgenda": {"type": "string", "pattern": "^[A-Za-z0-9_-]{1,64}$"},
                "fotografia": {"type": "object", "additionalProperties": false,
                  "required": ["referenciaEm", "versao", "dataComercial"], "properties": {
                    "referenciaEm": {"type": "string", "format": "date-time"},
                    "versao": {"enum": ["LEGADA", "VERSIONADA"]},
                    "dataComercial": {"type": "string", "format": "date"}
                  }},
                "pedido": {"type": "object", "additionalProperties": false,
                  "required": ["valorAlvoLiquido", "taxaDescontoMensal", "enquadramentoIof", "tarifa"], "properties": {
                    "valorAlvoLiquido": {"$ref": "#/$defs/decimal"}, "taxaDescontoMensal": {"$ref": "#/$defs/decimal"},
                    "enquadramentoIof": {"enum": ["REGIME_GERAL_PJ", "SIMPLES_NACIONAL_COMPROVADO"]},
                    "tarifa": {"$ref": "#/$defs/decimal"}, "concentracaoNominalMaximaPorSacado": {"$ref": "#/$defs/decimal"},
                    "prazoMaximoDiasCorridos": {"type": "integer", "minimum": 1}
                  }},
                "recorte": {"type": "object", "additionalProperties": false,
                  "required": ["iudsSolicitados", "quantidadeEncontrada", "quantidadeSelecionada", "quantidadeNaCarteira"],
                  "properties": {
                    "iudsSolicitados": {"type": "array", "minItems": 1, "maxItems": 10, "uniqueItems": true,
                      "items": {"$ref": "#/$defs/iud"}},
                    "quantidadeEncontrada": {"type": "integer", "minimum": 0, "maximum": 10},
                    "quantidadeSelecionada": {"type": "integer", "minimum": 0, "maximum": 10},
                    "quantidadeNaCarteira": {"type": "integer", "minimum": 0}
                  }},
                "exclusoes": {"type": "array", "maxItems": 10, "items": {"type": "object", "additionalProperties": false,
                  "required": ["iud", "motivo", "detalhes"], "properties": {
                    "iud": {"$ref": "#/$defs/iud"}, "motivo": {"$ref": "#/$defs/codigo"},
                    "detalhes": {"type": "array", "items": {"$ref": "#/$defs/codigo"}},
                    "diasCorridos": {"type": "integer", "minimum": 1}
                  }}},
                "composicao": {"$ref": "#/$defs/composicao"},
                "excedente": {"$ref": "#/$defs/decimal"},
                "motivo": {"$ref": "#/$defs/codigo"},
                "diagnostico": {"type": "object", "additionalProperties": false,
                  "required": ["melhorComposicao", "faltaParaAlvo"], "properties": {
                    "melhorComposicao": {"$ref": "#/$defs/composicao"}, "faltaParaAlvo": {"$ref": "#/$defs/decimal"}
                  }}
              },
              "allOf": [
                {"if": {"properties": {"estado": {"const": "FALHA"}}},
                 "then": {"required": ["codigo", "mensagem"], "maxProperties": 3},
                 "else": {"required": ["referenciaAgenda", "fotografia", "pedido", "recorte", "exclusoes"],
                   "not": {"anyOf": [{"required": ["codigo"]}, {"required": ["mensagem"]}]}}},
                {"if": {"properties": {"estado": {"const": "ATENDIDO"}}},
                 "then": {"required": ["composicao", "excedente"],
                   "not": {"anyOf": [{"required": ["diagnostico"]}, {"required": ["motivo"]}]}},
                 "else": {"not": {"anyOf": [{"required": ["composicao"]}, {"required": ["excedente"]}]}}},
                {"if": {"properties": {"estado": {"const": "INSUFICIENTE_NO_RECORTE"}}},
                 "then": {"required": ["motivo"], "properties": {"motivo": {"enum": [
                   "SEM_CANDIDATAS", "CONCENTRACAO_EXCEDIDA", "LIQUIDO_NAO_POSITIVO", "ALVO_NAO_ATINGIDO"]}},
                   "if": {"properties": {"motivo": {"const": "ALVO_NAO_ATINGIDO"}}},
                   "then": {"required": ["diagnostico"]}, "else": {"not": {"required": ["diagnostico"]}}},
                 "else": {"not": {"required": ["diagnostico"]}}},
                {"if": {"properties": {"estado": {"const": "INDETERMINADO"}}}, "then": {"required": ["motivo"]}}
              ],
              "$defs": {
                "iud": {"type": "string", "pattern": "^[0-9]{20}$"},
                "codigo": {"type": "string", "pattern": "^[A-Z0-9_]+$", "maxLength": 80},
                "decimal": {"type": "string", "pattern": "^[0-9]+(\\\\.[0-9]+)?$"},
                "cnpj": {"type": "string", "pattern": "^[A-Z0-9]{12}[0-9]{2}$"},
                "composicao": {"type": "object", "additionalProperties": false,
                  "required": ["duplicatas", "concentracaoPorSacado", "totalNominal", "prazoMaximoObservadoDiasCorridos",
                    "saldoRemanescenteTotal", "encargoFinanceiroTotal", "valorAntecipadoAntesDeTributosETarifas",
                    "iofDiario", "iofAdicional", "iofTotal", "tarifa", "valorLiquidoEstimado"],
                  "properties": {
                    "totalNominal": {"$ref": "#/$defs/decimal"},
                    "prazoMaximoObservadoDiasCorridos": {"type": "integer", "minimum": 1},
                    "saldoRemanescenteTotal": {"$ref": "#/$defs/decimal"},
                    "encargoFinanceiroTotal": {"$ref": "#/$defs/decimal"},
                    "valorAntecipadoAntesDeTributosETarifas": {"$ref": "#/$defs/decimal"},
                    "iofDiario": {"$ref": "#/$defs/decimal"}, "iofAdicional": {"$ref": "#/$defs/decimal"},
                    "iofTotal": {"$ref": "#/$defs/decimal"}, "tarifa": {"$ref": "#/$defs/decimal"},
                    "valorLiquidoEstimado": {"$ref": "#/$defs/decimal"},
                    "duplicatas": {"type": "array", "minItems": 1, "maxItems": 10,
                      "items": {"type": "object", "additionalProperties": false,
                        "required": ["iud", "cnpjSacado", "vencimento", "diasCorridos", "valorNominal",
                          "saldoRemanescente", "encargoFinanceiro", "valorAntecipadoAntesDeTributosETarifas"],
                        "properties": {
                          "iud": {"$ref": "#/$defs/iud"}, "cnpjSacado": {"$ref": "#/$defs/cnpj"},
                          "vencimento": {"type": "string", "format": "date"}, "diasCorridos": {"type": "integer", "minimum": 1},
                          "valorNominal": {"$ref": "#/$defs/decimal"}, "saldoRemanescente": {"$ref": "#/$defs/decimal"},
                          "encargoFinanceiro": {"$ref": "#/$defs/decimal"},
                          "valorAntecipadoAntesDeTributosETarifas": {"$ref": "#/$defs/decimal"}
                        }}},
                    "concentracaoPorSacado": {"type": "array", "minItems": 1, "maxItems": 10,
                      "items": {"type": "object", "additionalProperties": false,
                        "required": ["cnpjSacado", "totalNominal", "participacaoPercentual", "quantidadeDuplicatas"],
                        "properties": {"cnpjSacado": {"$ref": "#/$defs/cnpj"}, "totalNominal": {"$ref": "#/$defs/decimal"},
                          "participacaoPercentual": {"$ref": "#/$defs/decimal"}, "quantidadeDuplicatas": {"type": "integer", "minimum": 1}
                        }}}
                  }}
              }
            }
            """;

    private ResultadoPlanejamentoMcp() { }

    static Map<String, Object> converter(String referenciaAgenda, Resultado resultado) {
        var evidencias = resultado.evidencias();
        var escopo = evidencias.triagemNominal().escopo();
        var dados = new LinkedHashMap<String, Object>();
        dados.put("referenciaAgenda", referenciaAgenda);
        dados.put("fotografia", Map.of("referenciaEm", escopo.referenciaEm().toString(),
                "versao", escopo.versao().name(), "dataComercial", escopo.dataComercial().toString()));
        dados.put("pedido", pedido(evidencias.pedido()));
        dados.put("recorte", Map.of("iudsSolicitados", escopo.iudsSolicitados(),
                "quantidadeEncontrada", escopo.quantidadeEncontrada(), "quantidadeNaCarteira", escopo.quantidadeNaCarteira(),
                "quantidadeSelecionada", resultado instanceof Atendido atendido ? atendido.composicao().duplicatas().size() : 0));
        dados.put("exclusoes", exclusoes(evidencias));
        switch (resultado) {
            case Atendido atendido -> {
                dados.put("estado", "ATENDIDO");
                dados.put("composicao", composicao(atendido.composicao()));
                dados.put("excedente", atendido.excedente().toPlainString());
            }
            case InsuficienteNoRecorte insuficiente -> {
                dados.put("estado", "INSUFICIENTE_NO_RECORTE");
                dados.put("motivo", insuficiente.motivo().name());
                insuficiente.diagnostico().ifPresent(diagnostico -> dados.put("diagnostico", Map.of(
                        "melhorComposicao", composicao(diagnostico.melhorComposicao()),
                        "faltaParaAlvo", diagnostico.faltaParaAlvo().toPlainString())));
            }
            case Indeterminado indeterminado -> {
                dados.put("estado", "INDETERMINADO");
                dados.put("motivo", indeterminado.motivoIof().map(Enum::name).orElse("EVIDENCIA_INSUFICIENTE"));
            }
        }
        return dados;
    }

    private static Map<String, Object> pedido(Pedido pedido) {
        var dados = new LinkedHashMap<String, Object>();
        dados.put("valorAlvoLiquido", pedido.valorAlvoLiquido().toPlainString());
        dados.put("taxaDescontoMensal", pedido.taxaDescontoMensal().toPlainString());
        dados.put("enquadramentoIof", pedido.premissasCustos().enquadramento().name());
        dados.put("tarifa", pedido.premissasCustos().tarifa().orElseThrow().toPlainString());
        pedido.concentracaoNominalMaximaPorSacado().ifPresent(teto ->
                dados.put("concentracaoNominalMaximaPorSacado", teto.toPlainString()));
        pedido.prazoMaximoDiasCorridos().ifPresent(teto -> dados.put("prazoMaximoDiasCorridos", teto));
        return dados;
    }

    private static List<Map<String, Object>> exclusoes(Evidencias evidencias) {
        var itens = new ArrayList<Map<String, Object>>();
        for (var item : evidencias.triagemNominal().exclusoes()) {
            itens.add(Map.of("iud", item.iud(), "motivo", item.motivo().name(),
                    "detalhes", item.motivosElegibilidade().stream().map(Enum::name).toList()));
        }
        for (var item : evidencias.prazosExcedidos()) {
            itens.add(Map.of("iud", item.iud(), "motivo", "PRAZO_EXCEDIDO", "detalhes", List.of(),
                    "diasCorridos", item.diasCorridos()));
        }
        for (var item : evidencias.impedimentosFinanceiros()) {
            itens.add(Map.of("iud", item.iud(), "motivo", "EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO",
                    "detalhes", item.motivos().stream().map(Enum::name).toList()));
        }
        return itens;
    }

    private static Map<String, Object> composicao(Composicao composicao) {
        var dados = new LinkedHashMap<String, Object>();
        var desconto = composicao.desconto();
        var iof = (IofCalculado) composicao.custos().iof();
        var itensPorIud = composicao.duplicatas().stream().collect(Collectors.toMap(Selecionada::iud, Function.identity()));
        dados.put("duplicatas", desconto.duplicatas().stream().map(linha -> {
            var item = itensPorIud.get(linha.iud());
            return Map.of("iud", item.iud(), "cnpjSacado", item.cnpjSacado(), "vencimento", item.vencimento().toString(),
                    "diasCorridos", linha.diasCorridos(), "valorNominal", item.valorNominal().toPlainString(),
                    "saldoRemanescente", linha.saldoRemanescente().toPlainString(),
                    "encargoFinanceiro", linha.encargoFinanceiro().toPlainString(),
                    "valorAntecipadoAntesDeTributosETarifas", linha.valorAntecipadoAntesDeTributosETarifas().toPlainString());
        }).toList());
        dados.put("concentracaoPorSacado", composicao.concentracao().grupos().stream().map(grupo ->
                Map.of("cnpjSacado", grupo.cnpjSacado(), "totalNominal", grupo.totalNominal().toPlainString(),
                        "participacaoPercentual", grupo.participacaoPercentual().toPlainString(),
                        "quantidadeDuplicatas", grupo.quantidadeDuplicatas())).toList());
        dados.put("totalNominal", composicao.concentracao().totalNominalConsiderado().toPlainString());
        dados.put("prazoMaximoObservadoDiasCorridos", desconto.duplicatas().stream()
                .mapToLong(DescontoPorDuplicata::diasCorridos).max().orElseThrow());
        dados.put("saldoRemanescenteTotal", desconto.saldoRemanescenteTotal().toPlainString());
        dados.put("encargoFinanceiroTotal", desconto.encargoFinanceiroTotal().toPlainString());
        dados.put("valorAntecipadoAntesDeTributosETarifas", desconto.valorAntecipadoTotalAntesDeTributosETarifas().toPlainString());
        dados.put("iofDiario", iof.valorDiario().toPlainString());
        dados.put("iofAdicional", iof.valorAdicional().toPlainString());
        dados.put("iofTotal", iof.valorTotal().toPlainString());
        dados.put("tarifa", composicao.custos().premissas().tarifa().orElseThrow().toPlainString());
        dados.put("valorLiquidoEstimado", composicao.liquido().toPlainString());
        return dados;
    }
}
