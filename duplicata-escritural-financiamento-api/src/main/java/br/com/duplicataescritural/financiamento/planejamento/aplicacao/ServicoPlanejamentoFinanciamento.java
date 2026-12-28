package br.com.duplicataescritural.financiamento.planejamento.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.DuplicataNominalPorIud;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ResumoConcentracaoNominal;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Busca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.FotografiaConsultadaPorIuds;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Duplicata;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.SelecaoNominal;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Selecionada;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.ImpedimentoFinanceiro;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.MotivoFinanceiro;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.CustosDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofIndeterminado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.MotivoIofIndeterminado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DuplicataParaDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.SimulacaoDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.ValorAntecipadoNaoPositivo;

public final class ServicoPlanejamentoFinanciamento {
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(15), Duration.ofMillis(100), 15, 25);
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final Comparator<Composicao> DESEMPATE = Comparator
            .comparingInt((Composicao composicao) -> composicao.duplicatas().size())
            .thenComparing(composicao -> composicao.duplicatas().stream()
                    .map(Selecionada::iud).collect(Collectors.joining()));
    private static final Comparator<Composicao> MENOR_LIQUIDO =
            Comparator.comparing(Composicao::liquido).thenComparing(DESEMPATE);
    private static final Comparator<Composicao> MAIOR_LIQUIDO =
            Comparator.comparing(Composicao::liquido).reversed().thenComparing(DESEMPATE);

    private final ServicoJornadaRde jornada;
    private final ServicoSelecaoNominalRde selecao;
    private final AnalisadorConcentracaoSacado concentracao = new AnalisadorConcentracaoSacado();
    private final MotorSimulacaoDescontoDuplicatas motor = new MotorSimulacaoDescontoDuplicatas();
    private final LongSupplier nanos;

    public ServicoPlanejamentoFinanciamento(ServicoJornadaRde jornada, ServicoSelecaoNominalRde selecao) {
        this(jornada, selecao, System::nanoTime);
    }

    ServicoPlanejamentoFinanciamento(ServicoJornadaRde jornada, ServicoSelecaoNominalRde selecao, LongSupplier nanos) {
        this.jornada = jornada;
        this.selecao = selecao;
        this.nanos = nanos;
    }

    public Busca<Resultado> planejar(Recibo recibo, String cnpjSacador, List<String> iuds, Pedido pedido) {
        Objects.requireNonNull(pedido, "Pedido de planejamento obrigatório");
        long inicio = nanos.getAsLong();
        var busca = jornada.consultarFotografiaPorIuds(recibo, cnpjSacador, iuds, LIMITES);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }
        var resultado = planejarNaFotografia(busca.valor(), pedido);
        if (nanos.getAsLong() - inicio >= LIMITES.prazo().toNanos()) {
            return new Busca<>(EstadoBusca.LIMITE_ATINGIDO, null);
        }
        return new Busca<>(EstadoBusca.ENCONTRADO, resultado);
    }

    private Resultado planejarNaFotografia(FotografiaConsultadaPorIuds fotografia, Pedido pedido) {
        var triagem = selecao.selecionarNaFotografia(fotografia);
        if (!(triagem instanceof ServicoSelecaoNominalRde.Calculada calculada)) {
            return new Indeterminado(new Evidencias(pedido, triagem, List.of(), List.of()), Optional.empty());
        }

        var data = triagem.escopo().dataComercial();
        var medidasPorIud = fotografia.consultas().stream()
                .flatMap(consulta -> consulta.busca().duplicatas().itens().stream())
                .collect(Collectors.toMap(Duplicata::iud, Duplicata::medidas));
        var candidatas = new ArrayList<Candidata>();
        var prazosExcedidos = new ArrayList<PrazoExcedido>();
        var impedimentos = new ArrayList<ImpedimentoFinanceiro>();

        for (var item : calculada.selecionadas()) {
            long dias = ChronoUnit.DAYS.between(data, item.vencimento());
            if (pedido.prazoMaximoDiasCorridos().isPresent() && dias > pedido.prazoMaximoDiasCorridos().getAsInt()) {
                prazosExcedidos.add(new PrazoExcedido(item.iud(), dias));
                continue;
            }

            var medidas = medidasPorIud.get(item.iud());
            var motivos = ServicoSimulacaoDescontoRde.avaliarMedidas(triagem.escopo().versao(), medidas);
            if (!motivos.isEmpty()) {
                impedimentos.add(new ImpedimentoFinanceiro(item.iud(), motivos));
                continue;
            }

            var paraDesconto = new DuplicataParaDesconto(item.iud(), item.vencimento(), medidas.saldoRemanescente().valor());
            try {
                motor.simular(data, pedido.taxaDescontoMensal(), List.of(paraDesconto));
                candidatas.add(new Candidata(item, paraDesconto));
            } catch (ValorAntecipadoNaoPositivo impedida) {
                impedimentos.add(new ImpedimentoFinanceiro(item.iud(), List.of(MotivoFinanceiro.VALOR_ANTECIPADO_NAO_POSITIVO)));
            }
        }

        var evidencias = new Evidencias(pedido, triagem, prazosExcedidos, impedimentos);
        if (impedimentos.stream().flatMap(item -> item.motivos().stream()).anyMatch(MotivoFinanceiro::indetermina)) {
            return new Indeterminado(evidencias, Optional.empty());
        }
        if (candidatas.isEmpty()) {
            return new InsuficienteNoRecorte(evidencias, MotivoInsuficiencia.SEM_CANDIDATAS, Optional.empty());
        }
        candidatas.sort(Comparator.comparing(candidata -> candidata.item().iud()));
        return avaliarCombinacoes(evidencias, candidatas);
    }

    private Resultado avaliarCombinacoes(Evidencias evidencias, List<Candidata> candidatas) {
        var pedido = evidencias.pedido();
        var data = evidencias.triagemNominal().escopo().dataComercial();
        Composicao vencedora = null;
        Composicao melhorAbaixoDoAlvo = null;
        boolean respeitouConcentracao = false;
        // A jornada limita a fotografia a dez IUDs distintos, portanto há até 1.023 combinações.
        for (int mascara = 1; mascara < (1 << candidatas.size()); mascara++) {
            var itens = new ArrayList<Selecionada>();
            var paraDesconto = new ArrayList<DuplicataParaDesconto>();
            var nominais = new ArrayList<DuplicataNominalPorIud>();
            for (int indice = 0; indice < candidatas.size(); indice++) {
                if ((mascara & (1 << indice)) == 0) continue;

                var candidata = candidatas.get(indice);
                var item = candidata.item();
                itens.add(item);
                paraDesconto.add(candidata.desconto());
                nominais.add(new DuplicataNominalPorIud(item.iud(), item.cnpjSacado(), item.valorNominal()));
            }
            var resumo = concentracao.analisarPorIud(nominais);
            if (pedido.concentracaoNominalMaximaPorSacado().isPresent()
                    && excedeConcentracao(resumo, pedido.concentracaoNominalMaximaPorSacado().orElseThrow())) {
                continue;
            }
            respeitouConcentracao = true;
            var desconto = motor.simular(data, pedido.taxaDescontoMensal(), paraDesconto);
            var custos = CalculoCustosDesconto.calcular(desconto, pedido.premissasCustos());
            if (custos.iof() instanceof IofIndeterminado iof) {
                return new Indeterminado(evidencias, Optional.of(iof.motivo()));
            }
            if (custos.valorLiquidoEstimado().isEmpty()) continue;

            var composicao = new Composicao(itens, resumo, desconto, custos);
            if (composicao.liquido().compareTo(pedido.valorAlvoLiquido()) >= 0) {
                if (vencedora == null || MENOR_LIQUIDO.compare(composicao, vencedora) < 0) vencedora = composicao;
            } else if (melhorAbaixoDoAlvo == null || MAIOR_LIQUIDO.compare(composicao, melhorAbaixoDoAlvo) < 0) {
                melhorAbaixoDoAlvo = composicao;
            }
        }

        if (vencedora != null) {
            return new Atendido(evidencias, vencedora, vencedora.liquido().subtract(pedido.valorAlvoLiquido()));
        }
        if (melhorAbaixoDoAlvo != null) {
            var diagnostico = new Diagnostico(melhorAbaixoDoAlvo, pedido.valorAlvoLiquido().subtract(melhorAbaixoDoAlvo.liquido()));
            return new InsuficienteNoRecorte(evidencias, MotivoInsuficiencia.ALVO_NAO_ATINGIDO, Optional.of(diagnostico));
        }
        var motivo = respeitouConcentracao ? MotivoInsuficiencia.LIQUIDO_NAO_POSITIVO
                : MotivoInsuficiencia.CONCENTRACAO_EXCEDIDA;
        return new InsuficienteNoRecorte(evidencias, motivo, Optional.empty());
    }

    private static boolean excedeConcentracao(ResumoConcentracaoNominal resumo, BigDecimal tetoPercentual) {
        var limite = resumo.totalNominalConsiderado().multiply(tetoPercentual);
        return resumo.grupos().stream().anyMatch(grupo -> grupo.totalNominal().multiply(CEM).compareTo(limite) > 0);
    }

    private record Candidata(Selecionada item, DuplicataParaDesconto desconto) { }

    public record Pedido(BigDecimal valorAlvoLiquido, BigDecimal taxaDescontoMensal, PremissasCustos premissasCustos,
            Optional<BigDecimal> concentracaoNominalMaximaPorSacado, OptionalInt prazoMaximoDiasCorridos) {
        public Pedido {
            if (valorAlvoLiquido == null || valorAlvoLiquido.signum() <= 0
                    || valorAlvoLiquido.stripTrailingZeros().scale() > 2) {
                throw new IllegalArgumentException("Valor-alvo deve ser positivo e representável em centavos");
            }
            MotorSimulacaoDescontoDuplicatas.validarTaxaDescontoMensal(taxaDescontoMensal);
            Objects.requireNonNull(premissasCustos, "Premissas de custos obrigatórias");
            if (premissasCustos.tarifa().isEmpty() || switch (premissasCustos.enquadramento()) {
                case REGIME_GERAL_PJ, SIMPLES_NACIONAL_COMPROVADO -> false;
                default -> true;
            }) {
                throw new IllegalArgumentException("Informe o regime fiscal suportado e a tarifa da operação");
            }
            if (concentracaoNominalMaximaPorSacado.filter(teto -> teto.signum() <= 0 || teto.compareTo(CEM) > 0).isPresent()
                    || prazoMaximoDiasCorridos.isPresent() && prazoMaximoDiasCorridos.getAsInt() <= 0) {
                throw new IllegalArgumentException("Teto de concentração ou prazo máximo inválido");
            }
        }
    }

    public sealed interface Resultado permits Atendido, InsuficienteNoRecorte, Indeterminado {
        Evidencias evidencias();
    }

    public record Atendido(Evidencias evidencias, Composicao composicao, BigDecimal excedente) implements Resultado { }

    public record InsuficienteNoRecorte(Evidencias evidencias, MotivoInsuficiencia motivo,
            Optional<Diagnostico> diagnostico) implements Resultado { }

    public record Indeterminado(Evidencias evidencias, Optional<MotivoIofIndeterminado> motivoIof) implements Resultado { }

    public record Evidencias(Pedido pedido, SelecaoNominal triagemNominal, List<PrazoExcedido> prazosExcedidos,
            List<ImpedimentoFinanceiro> impedimentosFinanceiros) {
        public Evidencias {
            prazosExcedidos = List.copyOf(prazosExcedidos);
            impedimentosFinanceiros = List.copyOf(impedimentosFinanceiros);
        }
    }

    public record Composicao(List<Selecionada> duplicatas, ResumoConcentracaoNominal concentracao,
            SimulacaoDesconto desconto, CustosDesconto custos) {
        public Composicao { duplicatas = List.copyOf(duplicatas); }
        public BigDecimal liquido() { return custos.valorLiquidoEstimado().orElseThrow(); }
    }

    public record Diagnostico(Composicao melhorComposicao, BigDecimal faltaParaAlvo) { }

    public record PrazoExcedido(String iud, long diasCorridos) { }

    public enum MotivoInsuficiencia { SEM_CANDIDATAS, CONCENTRACAO_EXCEDIDA, LIQUIDO_NAO_POSITIVO, ALVO_NAO_ATINGIDO }
}
