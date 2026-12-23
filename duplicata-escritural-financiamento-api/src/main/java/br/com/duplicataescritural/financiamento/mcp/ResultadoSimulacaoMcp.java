package br.com.duplicataescritural.financiamento.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.Calculada;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.Impedida;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.ImpedimentoFinanceiro;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.Indeterminada;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.ResultadoComCustos;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.SemItens;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.CustosDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofIndeterminado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.SimulacaoDesconto;

final class ResultadoSimulacaoMcp {
    static final String SCHEMA = """
            {
              "type": "object",
              "required": ["estado"],
              "additionalProperties": false,
              "properties": {
                "estado": {"enum": ["CALCULADA", "SEM_ITENS", "INDETERMINADA", "IMPEDIDA", "FALHA"]},
                "codigo": {"type": "string"},
                "mensagem": {"type": "string"},
                "referenciaAgenda": {"type": "string", "pattern": "^[A-Za-z0-9_-]{1,64}$"},
                "fotografia": {"type": "object", "additionalProperties": false,
                  "required": ["referenciaEm", "versao", "dataComercial"],
                  "properties": {
                  "referenciaEm": {"type": "string", "format": "date-time"},
                  "versao": {"enum": ["LEGADA", "VERSIONADA"]},
                  "dataComercial": {"type": "string", "format": "date"}
                }},
                "selecionadas": {"type": "array", "maxItems": 10, "items": {"type": "object",
                  "additionalProperties": false, "required": ["iud", "vencimento", "valorNominal"], "properties": {
                  "iud": {"$ref": "#/$defs/iud"}, "vencimento": {"type": "string", "format": "date"},
                  "valorNominal": {"$ref": "#/$defs/decimal"}
                }}},
                "exclusoes": {"type": "array", "maxItems": 10, "items": {"type": "object",
                  "additionalProperties": false, "required": ["iud", "motivo", "motivosElegibilidade"], "properties": {
                  "iud": {"$ref": "#/$defs/iud"}, "motivo": {"$ref": "#/$defs/codigo"},
                  "motivosElegibilidade": {"$ref": "#/$defs/motivos"}
                }}},
                "impedimentos": {"type": "array", "maxItems": 10, "items": {"type": "object",
                  "additionalProperties": false, "required": ["iud", "motivos"], "properties": {
                  "iud": {"$ref": "#/$defs/iud"}, "motivos": {"$ref": "#/$defs/motivos"}
                }}},
                "desconto": {"type": "object", "additionalProperties": false,
                  "required": ["dataAntecipacao", "taxaDescontoMensal", "saldoRemanescenteTotal",
                    "encargoFinanceiroTotal", "valorAntecipadoTotalAntesDeTributosETarifas", "duplicatas"],
                  "properties": {
                  "dataAntecipacao": {"type": "string", "format": "date"},
                  "taxaDescontoMensal": {"$ref": "#/$defs/decimal"},
                  "saldoRemanescenteTotal": {"$ref": "#/$defs/decimal"},
                  "encargoFinanceiroTotal": {"$ref": "#/$defs/decimal"},
                  "valorAntecipadoTotalAntesDeTributosETarifas": {"$ref": "#/$defs/decimal"},
                  "duplicatas": {"type": "array", "minItems": 1, "maxItems": 10, "items": {"type": "object",
                    "additionalProperties": false, "required": ["iud", "vencimento", "diasCorridos",
                      "saldoRemanescente", "encargoFinanceiro", "valorAntecipadoAntesDeTributosETarifas"], "properties": {
                    "iud": {"$ref": "#/$defs/iud"}, "vencimento": {"type": "string", "format": "date"},
                    "diasCorridos": {"type": "integer"},
                    "saldoRemanescente": {"$ref": "#/$defs/decimal"},
                    "encargoFinanceiro": {"$ref": "#/$defs/decimal"},
                    "valorAntecipadoAntesDeTributosETarifas": {"$ref": "#/$defs/decimal"}
                  }}}
                }},
                "custos": {"type": "object", "additionalProperties": false,
                  "required": ["enquadramentoIof", "motivosSemLiquido", "iof"], "properties": {
                  "enquadramentoIof": {"$ref": "#/$defs/codigo"},
                  "tarifa": {"$ref": "#/$defs/decimal"},
                  "valorAposIofAntesDeTarifa": {"$ref": "#/$defs/decimal"},
                  "valorLiquidoEstimado": {"$ref": "#/$defs/decimal"},
                  "motivosSemLiquido": {"$ref": "#/$defs/motivos"},
                  "iof": {"type": "object", "additionalProperties": false, "required": ["estado"], "properties": {
                    "estado": {"enum": ["CALCULADO", "INDETERMINADO"]},
                    "motivo": {"$ref": "#/$defs/codigo"}, "regraFiscal": {"$ref": "#/$defs/codigo"},
                    "dataAntecipacao": {"type": "string", "format": "date"},
                    "baseOperacao": {"$ref": "#/$defs/decimal"}, "aliquotaDiaria": {"$ref": "#/$defs/decimal"},
                    "aliquotaAdicional": {"$ref": "#/$defs/decimal"}, "valorDiario": {"$ref": "#/$defs/decimal"},
                    "valorAdicional": {"$ref": "#/$defs/decimal"}, "valorTotal": {"$ref": "#/$defs/decimal"}
                  }}
                }}
              },
              "$defs": {
                "iud": {"type": "string", "pattern": "^[0-9]{20}$"},
                "codigo": {"type": "string", "pattern": "^[A-Z0-9_]+$", "maxLength": 80},
                "decimal": {"type": "string", "pattern": "^-?[0-9]+(\\\\.[0-9]+)?$"},
                "motivos": {"type": "array", "items": {"$ref": "#/$defs/codigo"}}
              }
            }
            """;

    private ResultadoSimulacaoMcp() { }

    static Map<String, Object> converter(String referenciaAgenda, ResultadoComCustos resultado) {
        var simulacao = resultado.simulacao();
        var selecao = simulacao.selecao();
        var escopo = selecao.escopo();
        var dados = new LinkedHashMap<String, Object>();
        dados.put("referenciaAgenda", referenciaAgenda);
        dados.put("fotografia", Map.of("referenciaEm", escopo.referenciaEm().toString(),
                "versao", escopo.versao().name(), "dataComercial", escopo.dataComercial().toString()));
        dados.put("exclusoes", selecao.exclusoes().stream().map(item -> Map.of(
                "iud", item.iud(), "motivo", item.motivo().name(),
                "motivosElegibilidade", item.motivosElegibilidade().stream().map(Enum::name).toList())).toList());
        if (selecao instanceof ServicoSelecaoNominalRde.Calculada calculada) {
            dados.put("selecionadas", calculada.selecionadas().stream().map(item -> Map.of(
                    "iud", item.iud(), "vencimento", item.vencimento().toString(),
                    "valorNominal", item.valorNominal().toPlainString())).toList());
        }
        switch (simulacao) {
            case Calculada calculada -> {
                dados.put("estado", "CALCULADA");
                dados.put("desconto", desconto(calculada.desconto()));
                resultado.custos().ifPresent(custos -> dados.put("custos", custos(custos)));
            }
            case SemItens ignorada -> dados.put("estado", "SEM_ITENS");
            case Indeterminada indeterminada -> {
                dados.put("estado", "INDETERMINADA");
                dados.put("impedimentos", impedimentos(indeterminada.impedimentos()));
            }
            case Impedida impedida -> {
                dados.put("estado", "IMPEDIDA");
                dados.put("impedimentos", impedimentos(impedida.impedimentos()));
            }
        }
        return dados;
    }

    private static List<Map<String, Object>> impedimentos(List<ImpedimentoFinanceiro> itens) {
        return itens.stream().map(item -> Map.<String, Object>of(
                "iud", item.iud(), "motivos", item.motivos().stream().map(Enum::name).toList())).toList();
    }

    private static Map<String, Object> desconto(SimulacaoDesconto desconto) {
        var duplicatas = desconto.duplicatas().stream().map(item -> Map.of(
                "iud", item.iud(), "vencimento", item.vencimento().toString(), "diasCorridos", item.diasCorridos(),
                "saldoRemanescente", item.saldoRemanescente().toPlainString(),
                "encargoFinanceiro", item.encargoFinanceiro().toPlainString(),
                "valorAntecipadoAntesDeTributosETarifas", item.valorAntecipadoAntesDeTributosETarifas().toPlainString()))
                .toList();
        return Map.of("dataAntecipacao", desconto.dataAntecipacao().toString(),
                "taxaDescontoMensal", desconto.taxaDescontoMensal().toPlainString(), "duplicatas", duplicatas,
                "saldoRemanescenteTotal", desconto.saldoRemanescenteTotal().toPlainString(),
                "encargoFinanceiroTotal", desconto.encargoFinanceiroTotal().toPlainString(),
                "valorAntecipadoTotalAntesDeTributosETarifas", desconto.valorAntecipadoTotalAntesDeTributosETarifas().toPlainString());
    }

    private static Map<String, Object> custos(CustosDesconto custos) {
        var dados = new LinkedHashMap<String, Object>();
        dados.put("enquadramentoIof", custos.premissas().enquadramento().name());
        custos.premissas().tarifa().ifPresent(valor -> dados.put("tarifa", valor.toPlainString()));
        custos.valorAposIofAntesDeTarifa().ifPresent(valor -> dados.put("valorAposIofAntesDeTarifa", valor.toPlainString()));
        custos.valorLiquidoEstimado().ifPresent(valor -> dados.put("valorLiquidoEstimado", valor.toPlainString()));
        dados.put("motivosSemLiquido", custos.motivosSemLiquido().stream().map(Enum::name).toList());
        dados.put("iof", switch (custos.iof()) {
            case IofCalculado iof -> Map.of("estado", "CALCULADO", "regraFiscal", iof.regraFiscal(),
                    "dataAntecipacao", iof.dataAntecipacao().toString(), "baseOperacao", iof.baseOperacao().toPlainString(),
                    "aliquotaDiaria", iof.aliquotaDiaria().toPlainString(), "aliquotaAdicional", iof.aliquotaAdicional().toPlainString(),
                    "valorDiario", iof.valorDiario().toPlainString(), "valorAdicional", iof.valorAdicional().toPlainString(),
                    "valorTotal", iof.valorTotal().toPlainString());
            case IofIndeterminado iof -> Map.of("estado", "INDETERMINADO", "motivo", iof.motivo().name());
        });
        return dados;
    }
}
