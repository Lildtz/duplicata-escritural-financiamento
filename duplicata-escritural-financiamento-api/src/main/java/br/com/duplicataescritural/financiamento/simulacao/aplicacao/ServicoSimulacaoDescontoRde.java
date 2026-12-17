package br.com.duplicataescritural.financiamento.simulacao.aplicacao;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Busca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.FotografiaConsultadaPorIuds;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Medida;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.MedidasFinanceiras;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.VersaoFotografia;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.SelecaoNominal;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.CustosDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DuplicataParaDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.SimulacaoDesconto;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.ValorAntecipadoNaoPositivo;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.EstadoMedida.*;
import static br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.MotivoFinanceiro.*;

public final class ServicoSimulacaoDescontoRde {
    private final ServicoJornadaRde jornada;
    private final ServicoSelecaoNominalRde selecaoNominal;
    private final MotorSimulacaoDescontoDuplicatas motor;

    public ServicoSimulacaoDescontoRde(ServicoJornadaRde jornada, ServicoSelecaoNominalRde selecaoNominal,
            MotorSimulacaoDescontoDuplicatas motor) {
        this.jornada = jornada;
        this.selecaoNominal = selecaoNominal;
        this.motor = motor;
    }

    public Busca<ResultadoSimulacao> simular(Recibo recibo, String cnpjSacador, List<String> iuds,
            BigDecimal taxaDescontoMensal, Limites limites) {
        MotorSimulacaoDescontoDuplicatas.validarTaxaDescontoMensal(taxaDescontoMensal);
        var busca = jornada.consultarFotografiaPorIuds(recibo, cnpjSacador, iuds, limites);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }
        var fotografia = busca.valor();
        var resultado = switch (selecaoNominal.selecionarNaFotografia(fotografia)) {
            case ServicoSelecaoNominalRde.Indeterminada selecao -> new Indeterminada(selecao, List.of());
            case ServicoSelecaoNominalRde.Calculada selecao -> simularSelecao(selecao, fotografia, taxaDescontoMensal);
        };
        return new Busca<>(busca.estado(), resultado);
    }

    public Busca<ResultadoComCustos> simularComCustos(Recibo recibo, String cnpjSacador, List<String> iuds,
            BigDecimal taxaDescontoMensal, PremissasCustos premissas, Limites limites) {
        Objects.requireNonNull(premissas, "Premissas de custos obrigatórias");
        var busca = simular(recibo, cnpjSacador, iuds, taxaDescontoMensal, limites);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }
        var resultado = busca.valor();
        var custos = resultado instanceof Calculada calculada
                ? Optional.of(CalculoCustosDesconto.calcular(calculada.desconto(), premissas))
                : Optional.<CustosDesconto>empty();
        return new Busca<>(busca.estado(), new ResultadoComCustos(resultado, custos));
    }

    private ResultadoSimulacao simularSelecao(ServicoSelecaoNominalRde.Calculada selecao,
            FotografiaConsultadaPorIuds fotografia, BigDecimal taxaDescontoMensal) {
        if (selecao.selecionadas().isEmpty()) {
            return new SemItens(selecao);
        }

        var medidasPorIud = new HashMap<String, MedidasFinanceiras>();
        for (var consulta : fotografia.consultas()) {
            for (var item : consulta.busca().duplicatas().itens()) {
                medidasPorIud.put(item.iud(), item.medidas());
            }
        }

        var duplicatas = new ArrayList<DuplicataParaDesconto>();
        var impedimentos = new ArrayList<ImpedimentoFinanceiro>();
        for (var item : selecao.selecionadas()) {
            var medidas = medidasPorIud.get(item.iud());
            var motivos = avaliarMedidas(selecao.escopo().versao(), medidas);
            if (motivos.isEmpty()) {
                duplicatas.add(new DuplicataParaDesconto(item.iud(), item.vencimento(), medidas.saldoRemanescente().valor()));
            } else {
                impedimentos.add(new ImpedimentoFinanceiro(item.iud(), motivos));
            }
        }
        if (!impedimentos.isEmpty()) {
            var indeterminada = impedimentos.stream().flatMap(item -> item.motivos().stream())
                    .anyMatch(MotivoFinanceiro::indetermina);
            return indeterminada ? new Indeterminada(selecao, impedimentos) : new Impedida(selecao, impedimentos);
        }

        try {
            return new Calculada(selecao, motor.simular(selecao.escopo().dataComercial(), taxaDescontoMensal, duplicatas));
        } catch (ValorAntecipadoNaoPositivo falha) {
            var itens = falha.iuds().stream()
                    .map(iud -> new ImpedimentoFinanceiro(iud, List.of(VALOR_ANTECIPADO_NAO_POSITIVO))).toList();
            return new Impedida(selecao, itens);
        }
    }

    private static List<MotivoFinanceiro> avaliarMedidas(VersaoFotografia versao, MedidasFinanceiras medidas) {
        if (versao == VersaoFotografia.LEGADA) {
            return List.of(FOTOGRAFIA_LEGADA);
        }

        var motivos = new ArrayList<MotivoFinanceiro>();
        var saldo = medidas.saldoRemanescente();
        var efeitos = medidas.principalSobEfeitos();
        var comprometido = medidas.principalComprometido();
        switch (saldo.estado()) {
            case DESCONHECIDO -> motivos.add(SALDO_REMANESCENTE_DESCONHECIDO);
            case CONTRADITORIO -> motivos.add(SALDO_REMANESCENTE_CONTRADITORIO);
            case COMPROVADO -> {
                if (saldo.valor().signum() == 0) motivos.add(SALDO_REMANESCENTE_ZERO);
            }
        }
        switch (efeitos.estado()) {
            case DESCONHECIDO -> motivos.add(PRINCIPAL_SOB_EFEITOS_DESCONHECIDO);
            case CONTRADITORIO -> motivos.add(PRINCIPAL_SOB_EFEITOS_CONTRADITORIO);
            case COMPROVADO -> {
                if (efeitos.valor().signum() > 0) motivos.add(PRINCIPAL_SOB_EFEITOS_POSITIVO);
            }
        }
        if (comprometido.estado() == CONTRADITORIO) {
            motivos.add(PRINCIPAL_COMPROMETIDO_CONTRADITORIO);
        }
        if (medidas.principalPago().estado() == CONTRADITORIO) {
            motivos.add(PRINCIPAL_PAGO_CONTRADITORIO);
        }
        if (supera(efeitos, saldo) || supera(comprometido, efeitos) || supera(comprometido, saldo)) {
            motivos.add(MEDIDAS_COMPROVADAS_INCOMPATIVEIS);
        }
        return motivos;
    }

    private static boolean supera(Medida medida, Medida limite) {
        return medida.estado() == COMPROVADO && limite.estado() == COMPROVADO
                && medida.valor().compareTo(limite.valor()) > 0;
    }

    public sealed interface ResultadoSimulacao permits Calculada, SemItens, Indeterminada, Impedida {
        SelecaoNominal selecao();
    }

    public record ResultadoComCustos(ResultadoSimulacao simulacao, Optional<CustosDesconto> custos) { }

    public record Calculada(ServicoSelecaoNominalRde.Calculada selecao, SimulacaoDesconto desconto)
            implements ResultadoSimulacao { }

    public record SemItens(ServicoSelecaoNominalRde.Calculada selecao) implements ResultadoSimulacao { }

    public record Indeterminada(SelecaoNominal selecao, List<ImpedimentoFinanceiro> impedimentos)
            implements ResultadoSimulacao {
        public Indeterminada { impedimentos = List.copyOf(impedimentos); }
    }

    public record Impedida(ServicoSelecaoNominalRde.Calculada selecao, List<ImpedimentoFinanceiro> impedimentos)
            implements ResultadoSimulacao {
        public Impedida { impedimentos = List.copyOf(impedimentos); }
    }

    public record ImpedimentoFinanceiro(String iud, List<MotivoFinanceiro> motivos) {
        public ImpedimentoFinanceiro { motivos = List.copyOf(motivos); }
    }

    public enum MotivoFinanceiro {
        FOTOGRAFIA_LEGADA, SALDO_REMANESCENTE_DESCONHECIDO, SALDO_REMANESCENTE_CONTRADITORIO,
        PRINCIPAL_SOB_EFEITOS_DESCONHECIDO, PRINCIPAL_SOB_EFEITOS_CONTRADITORIO,
        PRINCIPAL_COMPROMETIDO_CONTRADITORIO, PRINCIPAL_PAGO_CONTRADITORIO, MEDIDAS_COMPROVADAS_INCOMPATIVEIS,
        SALDO_REMANESCENTE_ZERO, PRINCIPAL_SOB_EFEITOS_POSITIVO, VALOR_ANTECIPADO_NAO_POSITIVO;

        private boolean indetermina() {
            return switch (this) {
                case SALDO_REMANESCENTE_ZERO, PRINCIPAL_SOB_EFEITOS_POSITIVO, VALOR_ANTECIPADO_NAO_POSITIVO -> false;
                default -> true;
            };
        }
    }
}
