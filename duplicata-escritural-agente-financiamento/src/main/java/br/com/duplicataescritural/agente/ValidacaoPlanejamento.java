package br.com.duplicataescritural.agente;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static br.com.duplicataescritural.agente.JornadaSimulacao.iudsDaResposta;
import static br.com.duplicataescritural.agente.JornadaSimulacao.mesmoDecimal;
import static java.util.stream.Collectors.groupingBy;

final class ValidacaoPlanejamento {
    private static final String ALVO = "valorAlvoLiquido";
    private static final String TETO = "concentracaoNominalMaximaPorSacado";
    private static final String PRAZO = "prazoMaximoDiasCorridos";
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final String ANTECIPADO = "valorAntecipadoAntesDeTributosETarifas";
    private static final Set<String> MOTIVOS_EXCLUSAO = Set.of("AUSENTE_NA_FOTOGRAFIA", "INELEGIVEL",
            "INDETERMINADO", "PRAZO_EXCEDIDO", "EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO");
    private static final Set<String> MOTIVOS_INDETERMINACAO = Set.of("EVIDENCIA_INSUFICIENTE",
            "VIGENCIA_FISCAL_FORA_DO_RECORTE", "OPCAO_PELO_SIMPLES_DESCONHECIDA",
            "ENQUADRAMENTO_DESCONHECIDO", "ENQUADRAMENTO_FORA_DO_RECORTE");
    private static final Set<String> IMPEDIMENTOS_CONCLUSIVOS = Set.of("SALDO_REMANESCENTE_ZERO",
            "PRINCIPAL_SOB_EFEITOS_POSITIVO", "VALOR_ANTECIPADO_NAO_POSITIVO");

    private ValidacaoPlanejamento() { }

    static void validarPedido(Map<String, Object> pedido) {
        if (decimal(pedido, ALVO).signum() <= 0
                || pedido.containsKey(TETO) && (decimal(pedido, TETO).signum() <= 0
                        || decimal(pedido, TETO).compareTo(CEM) > 0)
                || pedido.containsKey(PRAZO) && !(pedido.get(PRAZO) instanceof Integer)) {
            throw new JornadaSimulacao.Falha("ARGUMENTOS_INVALIDOS");
        }
    }

    static void validarResposta(Map<?, ?> dados, Map<String, Object> confirmado) {
        var pedido = (Map<?, ?>) dados.get("pedido");
        var iuds = (List<?>) confirmado.get("iuds");
        exigir(Objects.equals(dados.get("referenciaAgenda"), confirmado.get("referenciaAgenda"))
                && pedido.size() == confirmado.size() - 2
                && Objects.equals(pedido.get("enquadramentoIof"), confirmado.get("enquadramentoIof"))
                && Objects.equals(pedido.get(PRAZO), confirmado.get(PRAZO)));
        for (var campo : List.of(ALVO, "taxaDescontoMensal", "tarifa", TETO)) {
            exigir(mesmoDecimal(pedido.get(campo), confirmado.get(campo)));
        }

        var fotografia = (Map<?, ?>) dados.get("fotografia");
        LocalDate data;
        try {
            data = LocalDate.parse((String) fotografia.get("dataComercial"));
            exigir(data.equals(Instant.parse((String) fotografia.get("referenciaEm"))
                    .atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate()));
        } catch (DateTimeException falha) {
            throw new JornadaSimulacao.Falha("RESPOSTA_MCP_INVALIDA");
        }
        var recorte = (Map<?, ?>) dados.get("recorte");
        var exclusoes = iudsDaResposta(dados.get("exclusoes"), iuds);
        var linhasExcluidas = linhas(dados, "exclusoes");
        long ausentes = linhasExcluidas.stream().filter(item -> "AUSENTE_NA_FOTOGRAFIA".equals(item.get("motivo"))).count();
        var encontrados = numero(recorte, "quantidadeEncontrada");
        var estado = dados.get("estado");
        var motivo = dados.get("motivo");
        exigir(iuds.stream().map(String.class::cast).sorted().toList().equals(recorte.get("iudsSolicitados"))
                && encontrados == iuds.size() - ausentes && encontrados <= numero(recorte, "quantidadeNaCarteira"));
        for (var linha : linhasExcluidas) {
            var categoria = linha.get("motivo");
            exigir(MOTIVOS_EXCLUSAO.contains(categoria)
                    && ("PRAZO_EXCEDIDO".equals(categoria)
                        ? pedido.containsKey(PRAZO) && linha.containsKey("diasCorridos")
                                && numero(linha, "diasCorridos") > numero(pedido, PRAZO)
                        : !linha.containsKey("diasCorridos"))
                    && (!"INDETERMINADO".equals(categoria) || "INDETERMINADO".equals(estado)));
        }

        var selecionadas = numero(recorte, "quantidadeSelecionada");
        if ("ATENDIDO".equals(estado)) {
            var composicao = (Map<?, ?>) dados.get("composicao");
            var liquido = validarComposicao(composicao, iuds, exclusoes, pedido, data);
            exigir(selecionadas == linhas(composicao, "duplicatas").size()
                    && liquido.subtract(decimal(pedido, ALVO)).compareTo(decimal(dados, "excedente")) == 0);
        } else {
            exigir(selecionadas == 0);
            if ("INDETERMINADO".equals(estado)) {
                exigir(MOTIVOS_INDETERMINACAO.contains(motivo));
            }
            if ("INSUFICIENTE_NO_RECORTE".equals(estado)) {
                validarInsuficiencia((String) motivo, pedido, linhasExcluidas, iuds.size() - exclusoes.size(),
                        "VERSIONADA".equals(fotografia.get("versao")));
            }
            if (dados.get("diagnostico") instanceof Map<?, ?> diagnostico) {
                var liquido = validarComposicao((Map<?, ?>) diagnostico.get("melhorComposicao"), iuds, exclusoes, pedido, data);
                var falta = decimal(diagnostico, "faltaParaAlvo");
                exigir(falta.signum() > 0 && decimal(pedido, ALVO).subtract(liquido).compareTo(falta) == 0);
            }
        }
    }

    private static void validarInsuficiencia(String motivo, Map<?, ?> pedido, List<Map<?, ?>> exclusoes, int candidatas,
            boolean versionada) {
        exigir(versionada || candidatas == 0);
        for (var exclusao : exclusoes) {
            if ("EVIDENCIA_FINANCEIRA_OU_IMPEDIMENTO".equals(exclusao.get("motivo"))) {
                var detalhes = (List<?>) exclusao.get("detalhes");
                exigir(versionada && !detalhes.isEmpty() && IMPEDIMENTOS_CONCLUSIVOS.containsAll(detalhes));
            }
        }
        var teto = pedido.containsKey(TETO) ? decimal(pedido, TETO) : CEM;
        exigir(switch (motivo) {
            case "SEM_CANDIDATAS" -> candidatas == 0;
            case "CONCENTRACAO_EXCEDIDA" -> candidatas > 0 && teto.compareTo(CEM) < 0;
            // Cada candidata pode adicionar, no máximo, um Sacado ao denominador da composição.
            case "LIQUIDO_NAO_POSITIVO", "ALVO_NAO_ATINGIDO" ->
                    teto.multiply(BigDecimal.valueOf(candidatas)).compareTo(CEM) >= 0;
            default -> false;
        });
    }

    private static BigDecimal validarComposicao(Map<?, ?> composicao, List<?> iuds, Set<Object> exclusoes,
            Map<?, ?> pedido, LocalDate data) {
        exigir(Collections.disjoint(exclusoes, iudsDaResposta(composicao.get("duplicatas"), iuds)));
        var duplicatas = linhas(composicao, "duplicatas");
        long maiorPrazo = 0;
        for (var item : duplicatas) {
            long dias = numero(item, "diasCorridos");
            try {
                exigir(dias == ChronoUnit.DAYS.between(data, LocalDate.parse((String) item.get("vencimento"))));
            } catch (DateTimeException falha) {
                throw new JornadaSimulacao.Falha("RESPOSTA_MCP_INVALIDA");
            }
            maiorPrazo = Math.max(maiorPrazo, dias);
            exigir(decimal(item, "valorNominal").signum() > 0 && decimal(item, ANTECIPADO).signum() > 0
                    && decimal(item, "saldoRemanescente").subtract(decimal(item, "encargoFinanceiro"))
                            .compareTo(decimal(item, ANTECIPADO)) == 0);
        }
        exigir(maiorPrazo == numero(composicao, "prazoMaximoObservadoDiasCorridos")
                && (!pedido.containsKey(PRAZO) || maiorPrazo <= numero(pedido, PRAZO)));
        var nominal = somar(duplicatas, "valorNominal");
        var antecipado = somar(duplicatas, ANTECIPADO);
        var iof = decimal(composicao, "iofDiario").add(decimal(composicao, "iofAdicional"));
        var tarifa = decimal(pedido, "tarifa");
        var liquido = decimal(composicao, "valorLiquidoEstimado");
        exigir(nominal.compareTo(decimal(composicao, "totalNominal")) == 0
                && antecipado.compareTo(decimal(composicao, ANTECIPADO)) == 0
                && somar(duplicatas, "saldoRemanescente").compareTo(decimal(composicao, "saldoRemanescenteTotal")) == 0
                && somar(duplicatas, "encargoFinanceiro").compareTo(decimal(composicao, "encargoFinanceiroTotal")) == 0
                && iof.compareTo(decimal(composicao, "iofTotal")) == 0
                && tarifa.compareTo(decimal(composicao, "tarifa")) == 0
                && liquido.signum() > 0 && antecipado.subtract(iof).subtract(tarifa).compareTo(liquido) == 0);
        var porSacado = duplicatas.stream().collect(groupingBy(item -> item.get("cnpjSacado")));
        for (var grupo : linhas(composicao, "concentracaoPorSacado")) {
            var itens = porSacado.remove(grupo.get("cnpjSacado"));
            exigir(itens != null && itens.size() == numero(grupo, "quantidadeDuplicatas"));
            var subtotal = somar(itens, "valorNominal");
            var base = subtotal.multiply(CEM);
            exigir(subtotal.compareTo(decimal(grupo, "totalNominal")) == 0
                    && base.divide(nominal, 2, RoundingMode.HALF_UP).compareTo(decimal(grupo, "participacaoPercentual")) == 0
                    && (!pedido.containsKey(TETO) || base.compareTo(nominal.multiply(decimal(pedido, TETO))) <= 0));
        }
        exigir(porSacado.isEmpty());
        return liquido;
    }

    private static List<Map<?, ?>> linhas(Map<?, ?> dados, String campo) {
        return ((List<?>) dados.get(campo)).stream().<Map<?, ?>>map(item -> (Map<?, ?>) item).toList();
    }

    private static BigDecimal somar(List<Map<?, ?>> linhas, String campo) {
        return linhas.stream().map(linha -> decimal(linha, campo)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal decimal(Map<?, ?> dados, String campo) {
        return new BigDecimal((String) dados.get(campo));
    }

    private static long numero(Map<?, ?> dados, String campo) {
        return ((Number) dados.get(campo)).longValue();
    }

    private static void exigir(boolean condicao) {
        if (!condicao) {
            throw new JornadaSimulacao.Falha("RESPOSTA_MCP_INVALIDA");
        }
    }
}
