package br.com.duplicataescritural.agente;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ResumoFinanceiro {
    private static final Locale BRASIL = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu", BRASIL);

    private ResumoFinanceiro() { }

    static String formatar(Map<?, ?> dados) {
        if ("FALHA".equals(dados.get("estado"))) {
            return "Consulta financeira interrompida\n" + dados.get("mensagem");
        }
        var linhas = new ArrayList<String>();
        if (dados.containsKey("pedido")) {
            planejamento(dados, linhas);
        } else {
            simulacao(dados, linhas);
        }
        var fotografia = (Map<?, ?>) dados.get("fotografia");
        try {
            linhas.add("Fotografia da Agenda em " + LocalDate.parse((String) fotografia.get("dataComercial")).format(DATA));
        } catch (DateTimeParseException ignorada) {
            linhas.add("Data comercial da fotografia indisponível.");
        }
        linhas.add("Simulação histórica limitada aos IUDs consultados. Sem aprovação de crédito.");
        return String.join("\n", linhas);
    }

    private static void simulacao(Map<?, ?> dados, List<String> linhas) {
        var estado = (String) dados.get("estado");
        var custos = objeto(dados, "custos");
        var liquido = custos.get("valorLiquidoEstimado");
        linhas.add("Simulação — " + switch (estado) {
            case "CALCULADA" -> liquido == null ? "Líquido estimado indisponível" : "Líquido estimado de " + reais(liquido);
            case "SEM_ITENS" -> "Nenhuma Duplicata selecionada";
            case "IMPEDIDA" -> "Simulação impedida";
            default -> "Dados insuficientes para concluir";
        });
        if ("CALCULADA".equals(estado)) {
            if (liquido == null) {
                motivos(linhas, "Motivos", itens(custos, "motivosSemLiquido"));
            }
            var desconto = objeto(dados, "desconto");
            valor(linhas, "Saldo remanescente", desconto.get("saldoRemanescenteTotal"));
            valor(linhas, "Desconto", desconto.get("encargoFinanceiroTotal"));
            valor(linhas, "Antecipação antes de IOF e tarifa", desconto.get("valorAntecipadoTotalAntesDeTributosETarifas"));
            var iof = objeto(custos, "iof");
            valor(linhas, "IOF", iof.get("valorTotal"));
            if (iof.get("motivo") != null) {
                motivos(linhas, "Motivo do IOF indeterminado", List.of(iof.get("motivo")));
            }
            valor(linhas, "Tarifa", custos.get("tarifa"));
            linhas.add("Duplicatas selecionadas na triagem: " + itens(dados, "selecionadas").size());
        }
        detalhes(linhas, "Impedimentos ou dados insuficientes", dados, "impedimentos", "motivos");
        detalhes(linhas, "Exclusões", dados, "exclusoes", "motivosElegibilidade");
    }

    private static void planejamento(Map<?, ?> dados, List<String> linhas) {
        var pedido = objeto(dados, "pedido");
        var diagnostico = objeto(dados, "diagnostico");
        var composicao = diagnostico.isEmpty() ? objeto(dados, "composicao") : objeto(diagnostico, "melhorComposicao");
        linhas.add("Planejamento — " + switch ((String) dados.get("estado")) {
            case "ATENDIDO" -> "Meta atingida no recorte";
            case "INSUFICIENTE_NO_RECORTE" -> "Meta não atingida no recorte";
            default -> "Dados insuficientes para concluir";
        });
        valor(linhas, "Meta de líquido", pedido.get("valorAlvoLiquido"));
        valor(linhas, diagnostico.isEmpty() ? "Líquido estimado" : "Melhor líquido admissível no recorte",
                composicao.get("valorLiquidoEstimado"));
        valor(linhas, "Falta para a meta", diagnostico.get("faltaParaAlvo"));
        valor(linhas, "Excedente sobre a meta", dados.get("excedente"));
        if (dados.get("motivo") != null && diagnostico.isEmpty()) {
            motivos(linhas, "Motivo", List.of(dados.get("motivo")));
        }
        var recorte = objeto(dados, "recorte");
        var solicitadas = itens(recorte, "iudsSolicitados").size();
        var encontradas = ((Number) recorte.get("quantidadeEncontrada")).intValue();
        linhas.add("Recorte de Duplicatas: " + solicitadas + " solicitadas · " + encontradas + " encontradas");
        if (!composicao.isEmpty()) {
            var selecionadas = itens(composicao, "duplicatas").size();
            linhas.add((diagnostico.isEmpty() ? "Duplicatas na composição: " : "Duplicatas na composição de diagnóstico: ")
                    + selecionadas);
            int foraDaComposicao = solicitadas - itens(dados, "exclusoes").size() - selecionadas;
            if (foraDaComposicao > 0) {
                linhas.add("Elegíveis fora da composição: " + foraDaComposicao);
            }
            valor(linhas, "Valor nominal da composição", composicao.get("totalNominal"));
            valor(linhas, "Saldo remanescente", composicao.get("saldoRemanescenteTotal"));
            valor(linhas, "Desconto", composicao.get("encargoFinanceiroTotal"));
            valor(linhas, "IOF", composicao.get("iofTotal"));
            valor(linhas, "Tarifa", composicao.get("tarifa"));
        }
        if (pedido.get("concentracaoNominalMaximaPorSacado") instanceof String teto) {
            linhas.add("Teto informado por Sacado: " + numero(teto, 0) + "% do nominal da composição");
        }
        if (pedido.get("prazoMaximoDiasCorridos") instanceof Number prazo) {
            linhas.add("Vencimento máximo informado por Duplicata: " + prazo.longValue() + " dias corridos");
        }
        detalhes(linhas, "Exclusões", dados, "exclusoes", "detalhes");
    }

    private static void detalhes(List<String> linhas, String rotulo, Map<?, ?> dados, String grupo, String campo) {
        var codigos = new ArrayList<>();
        for (var item : itens(dados, grupo)) {
            var registro = (Map<?, ?>) item;
            if (registro.get("motivo") != null) {
                codigos.add(registro.get("motivo"));
            }
            codigos.addAll(itens(registro, campo));
        }
        motivos(linhas, rotulo, codigos);
    }

    private static void motivos(List<String> linhas, String rotulo, List<?> codigos) {
        if (!codigos.isEmpty()) {
            var textos = codigos.stream().map(codigo -> motivo((String) codigo)).distinct().toList();
            linhas.add(rotulo + ": " + String.join(" · ", textos));
        }
    }

    private static String motivo(String codigo) {
        return switch (codigo) {
            case "SEM_CANDIDATAS" -> "nenhuma Duplicata candidata após as exclusões";
            case "CONCENTRACAO_EXCEDIDA" -> "nenhuma composição respeitou o teto de concentração por Sacado";
            case "LIQUIDO_NAO_POSITIVO", "VALOR_LIQUIDO_NAO_POSITIVO" -> "o líquido estimado ficou em zero ou abaixo";
            case "EVIDENCIA_INSUFICIENTE", "INDETERMINADO" -> "evidência insuficiente para concluir";
            case "AUSENTE_NA_FOTOGRAFIA" -> "Duplicata ausente da fotografia";
            case "INELEGIVEL" -> "Duplicata inelegível";
            case "PRAZO_EXCEDIDO" -> "vencimento acima do prazo informado";
            case "VENCIMENTO_ANTERIOR_A_REFERENCIA", "VENCIMENTO_NA_DATA_REFERENCIA" -> "vencimento até a data da fotografia";
            case "VALOR_NOMINAL_NAO_POSITIVO" -> "valor nominal em zero ou abaixo";
            case "VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO" -> "valor nominal com fração de centavo";
            case "EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO" -> "evidência financeira insuficiente ou impedimento";
            case "FOTOGRAFIA_LEGADA" -> "fotografia legada sem as evidências financeiras exigidas";
            case "SALDO_REMANESCENTE_DESCONHECIDO" -> "saldo remanescente desconhecido";
            case "SALDO_REMANESCENTE_CONTRADITORIO" -> "evidências de saldo remanescente contraditórias";
            case "PRINCIPAL_SOB_EFEITOS_DESCONHECIDO" -> "valor sujeito a efeitos desconhecido";
            case "PRINCIPAL_SOB_EFEITOS_CONTRADITORIO", "PRINCIPAL_COMPROMETIDO_CONTRADITORIO",
                    "PRINCIPAL_PAGO_CONTRADITORIO", "MEDIDAS_COMPROVADAS_INCOMPATIVEIS" -> "evidências financeiras incompatíveis";
            case "SALDO_REMANESCENTE_ZERO" -> "saldo remanescente zerado";
            case "PRINCIPAL_SOB_EFEITOS_POSITIVO" -> "há valor sujeito a efeitos";
            case "VALOR_ANTECIPADO_NAO_POSITIVO" -> "a antecipação ficou em zero ou abaixo";
            case "TARIFA_DESCONHECIDA" -> "tarifa desconhecida";
            case "IOF_INDETERMINADO" -> "IOF indeterminado";
            case "OPCAO_PELO_SIMPLES_DESCONHECIDA" -> "opção pelo Simples Nacional desconhecida";
            case "VIGENCIA_FISCAL_FORA_DO_RECORTE" -> "data fora do recorte fiscal da simulação";
            case "ENQUADRAMENTO_DESCONHECIDO" -> "enquadramento de IOF desconhecido";
            case "ENQUADRAMENTO_FORA_DO_RECORTE" -> "enquadramento de IOF fora do recorte da simulação";
            default -> "detalhe disponível no resultado estruturado";
        };
    }

    private static void valor(List<String> linhas, String rotulo, Object valor) {
        if (valor != null) {
            linhas.add(rotulo + ": " + reais(valor));
        }
    }

    private static String reais(Object valor) {
        return "R$ " + numero((String) valor, 2);
    }

    private static String numero(String texto, int casasMinimas) {
        var valor = new BigDecimal(texto.strip());
        var formato = NumberFormat.getNumberInstance(BRASIL);
        formato.setMaximumFractionDigits(Math.max(casasMinimas, valor.stripTrailingZeros().scale()));
        formato.setMinimumFractionDigits(casasMinimas);
        return formato.format(valor);
    }

    private static Map<?, ?> objeto(Map<?, ?> dados, String campo) {
        return dados.get(campo) instanceof Map<?, ?> objeto ? objeto : Map.of();
    }

    private static List<?> itens(Map<?, ?> dados, String campo) {
        return dados.get(campo) instanceof List<?> itens ? itens : List.of();
    }
}
