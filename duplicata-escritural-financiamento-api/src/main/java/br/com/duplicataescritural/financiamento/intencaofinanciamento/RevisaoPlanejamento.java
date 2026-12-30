package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.VersaoFotografia;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Selecionada;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Atendido;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;

public record RevisaoPlanejamento(int versao, Fotografia fotografia, Premissas premissas, List<String> iudsSolicitados,
        int encontrados, long totalNaCarteira, List<Duplicata> composicao, List<Concentracao> concentracaoPorSacado,
        Totais totais) {
    public RevisaoPlanejamento {
        if (versao != 1) {
            throw new IllegalArgumentException("Versão de revisão incompatível");
        }
        iudsSolicitados = List.copyOf(iudsSolicitados);
        composicao = List.copyOf(composicao);
        concentracaoPorSacado = List.copyOf(concentracaoPorSacado);
    }

    static RevisaoPlanejamento de(Atendido resultado) {
        var evidencias = resultado.evidencias();
        var pedido = evidencias.pedido();
        var escopo = evidencias.triagemNominal().escopo();
        var composicao = resultado.composicao();
        var desconto = composicao.desconto();
        var iof = (IofCalculado) composicao.custos().iof();
        var selecionadas = composicao.duplicatas().stream()
                .collect(Collectors.toMap(Selecionada::iud, Function.identity()));
        var itens = desconto.duplicatas().stream().map(linha -> {
            var item = selecionadas.get(linha.iud());
            return new Duplicata(item.iud(), item.cnpjSacado(), item.vencimento(), linha.diasCorridos(),
                    decimal(item.valorNominal()), decimal(linha.saldoRemanescente()), decimal(linha.encargoFinanceiro()),
                    decimal(linha.valorAntecipadoAntesDeTributosETarifas()));
        }).sorted(Comparator.comparing(Duplicata::iud)).toList();
        var concentracao = composicao.concentracao().grupos().stream().map(grupo ->
                new Concentracao(grupo.cnpjSacado(), decimal(grupo.totalNominal()),
                        decimal(grupo.participacaoPercentual()), grupo.quantidadeDuplicatas()))
                .sorted(Comparator.comparing(Concentracao::cnpjSacado)).toList();
        var premissas = new Premissas(decimal(pedido.valorAlvoLiquido()), decimal(pedido.taxaDescontoMensal()),
                pedido.premissasCustos().enquadramento(), decimal(pedido.premissasCustos().tarifa().orElseThrow()),
                pedido.concentracaoNominalMaximaPorSacado().map(RevisaoPlanejamento::decimal).orElse(null),
                pedido.prazoMaximoDiasCorridos().isPresent() ? pedido.prazoMaximoDiasCorridos().getAsInt() : null);
        var totais = new Totais("BRL", decimal(composicao.concentracao().totalNominalConsiderado()),
                decimal(desconto.saldoRemanescenteTotal()), decimal(desconto.encargoFinanceiroTotal()),
                decimal(desconto.valorAntecipadoTotalAntesDeTributosETarifas()),
                decimal(iof.valorDiario()), decimal(iof.valorAdicional()), decimal(iof.valorTotal()),
                premissas.tarifa(), decimal(composicao.liquido()));
        return new RevisaoPlanejamento(1,
                new Fotografia(escopo.idAgenda(), escopo.idCarteira(), escopo.referenciaEm(), escopo.versao(),
                        escopo.dataComercial()), premissas, escopo.iudsSolicitados().stream().sorted().toList(),
                escopo.quantidadeEncontrada(), escopo.quantidadeNaCarteira(), itens, concentracao, totais);
    }

    private static String decimal(BigDecimal valor) {
        return valor.stripTrailingZeros().toPlainString();
    }

    public record Fotografia(String agenda, String carteira, Instant referenciaEm, VersaoFotografia versao,
            LocalDate dataComercial) { }

    public record Premissas(String meta, String taxaMensal, EnquadramentoIof regimeIof, String tarifa,
            String tetoConcentracao, Integer prazoMaximoDias) {
        Pedido pedido() {
            return new Pedido(new BigDecimal(meta), new BigDecimal(taxaMensal),
                    new PremissasCustos(regimeIof, Optional.of(new BigDecimal(tarifa))),
                    Optional.ofNullable(tetoConcentracao).map(BigDecimal::new),
                    prazoMaximoDias == null ? OptionalInt.empty() : OptionalInt.of(prazoMaximoDias));
        }
    }

    public record Duplicata(String iud, String cnpjSacado, LocalDate vencimento, long prazoDias, String nominal,
            String saldoRemanescente, String desconto, String antecipacao) { }

    public record Concentracao(String cnpjSacado, String nominal, String percentual, int quantidade) { }

    public record Totais(String moeda, String nominal, String saldoRemanescente, String desconto, String antecipacao,
            String iofDiario, String iofAdicional, String iof, String tarifa, String liquidoEstimado) { }
}
