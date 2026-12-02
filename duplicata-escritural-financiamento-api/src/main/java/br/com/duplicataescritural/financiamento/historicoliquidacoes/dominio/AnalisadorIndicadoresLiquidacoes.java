package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Estorno;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.ResultadoValidacao;

public final class AnalisadorIndicadoresLiquidacoes {
    private final MotorReconstrucaoLiquidacao motor = new MotorReconstrucaoLiquidacao();

    public Indicadores calcular(ResultadoValidacao validacao, JanelaVencimentos janela) {
        if (validacao.estado() != Estado.VALIDA) {
            throw new IllegalArgumentException("Indicadores exigem posição histórica válida");
        }
        var posicao = validacao.posicao();
        var cortes = posicao.cortes();
        janela.validarFimAte(cortes.efetividade());
        var eventosPorObrigacao = posicao.eventosRecebidos().stream()
                .collect(Collectors.groupingBy(evento -> evento.movimento().obrigacao()));
        var sacadores = new TreeMap<String, TotaisSacador>();
        var sacados = new TreeMap<String, TotaisSacado>();

        for (var obrigacao : posicao.obrigacoesRecebidas()) {
            var vencimento = obrigacao.vencimento();
            if (!janela.contem(vencimento)) {
                continue;
            }
            var eventos = eventosPorObrigacao.getOrDefault(obrigacao.referencia(), List.of());
            var noVencimento = motor.reconstruir(obrigacao, eventos, new Cortes(vencimento, cortes.conhecimento()));
            boolean pontualSustentada = noVencimento.situacao() == SituacaoPagamento.LIQUIDADA
                    && eventos.stream().noneMatch(evento -> estornoPosteriorVisivel(evento, vencimento, cortes));
            sacadores.merge(obrigacao.referencia().cnpjSacador(),
                    new TotaisSacador(1, obrigacao.principalExigivel(), noVencimento.principalAmortizadoLiquido()),
                    TotaisSacador::somar);
            sacados.merge(obrigacao.cnpjSacado(), new TotaisSacado(1, pontualSustentada ? 1 : 0), TotaisSacado::somar);
        }

        var porSacador = sacadores.entrySet().stream()
                .map(item -> item.getValue().indicador(item.getKey())).toList();
        var porSacado = sacados.entrySet().stream()
                .map(item -> item.getValue().indicador(item.getKey())).toList();
        return new Indicadores(porSacador, porSacado);
    }

    private static boolean estornoPosteriorVisivel(EventoLiquidacao evento, LocalDate vencimento, Cortes cortes) {
        // Em um histórico válido, o primeiro movimento que tira uma obrigação da quitação é um estorno positivo.
        var movimento = evento.movimento();
        return evento instanceof Estorno
                && movimento.dataEfetiva().isAfter(vencimento)
                && !movimento.dataEfetiva().isAfter(cortes.efetividade())
                && !movimento.registradoNaOrigemEm().isAfter(cortes.conhecimento());
    }

    private static BigDecimal percentual(BigDecimal numerador, BigDecimal denominador) {
        return numerador.movePointRight(2).divide(denominador, 2, RoundingMode.HALF_UP);
    }

    public record JanelaVencimentos(LocalDate inicio, LocalDate fim) {
        public JanelaVencimentos {
            Objects.requireNonNull(inicio, "Início da janela obrigatório");
            Objects.requireNonNull(fim, "Fim da janela obrigatório");
            if (inicio.isAfter(fim)) {
                throw new IllegalArgumentException("Janela de vencimentos invertida");
            }
        }

        boolean contem(LocalDate vencimento) {
            return !vencimento.isBefore(inicio) && !vencimento.isAfter(fim);
        }

        public void validarFimAte(LocalDate efetividade) {
            if (fim.isAfter(efetividade)) {
                throw new IllegalArgumentException("Fim da janela posterior ao corte efetivo");
            }
        }
    }

    public record Indicadores(List<AmortizacaoPorSacador> porSacador, List<PontualidadePorSacado> porSacado) {
        public Indicadores {
            porSacador = List.copyOf(porSacador);
            porSacado = List.copyOf(porSacado);
        }

        public boolean semBase() {
            return porSacador.isEmpty() && porSacado.isEmpty();
        }
    }

    public record AmortizacaoPorSacador(String cnpjSacador, int quantidadeDuplicatas, BigDecimal principalExigivel,
            BigDecimal principalAmortizadoAteVencimento, BigDecimal percentual) { }

    public record PontualidadePorSacado(String cnpjSacado, int quantidadeDuplicatas, int quitacoesPontuaisSustentadas,
            int semQuitacaoPontualSustentada, BigDecimal percentual) { }

    private record TotaisSacador(int quantidade, BigDecimal exigivel, BigDecimal amortizado) {
        TotaisSacador somar(TotaisSacador outro) {
            return new TotaisSacador(quantidade + outro.quantidade, exigivel.add(outro.exigivel),
                    amortizado.add(outro.amortizado));
        }

        AmortizacaoPorSacador indicador(String cnpj) {
            return new AmortizacaoPorSacador(cnpj, quantidade, exigivel, amortizado, percentual(amortizado, exigivel));
        }
    }

    private record TotaisSacado(int quantidade, int pontuais) {
        TotaisSacado somar(TotaisSacado outro) {
            return new TotaisSacado(quantidade + outro.quantidade, pontuais + outro.pontuais);
        }

        PontualidadePorSacado indicador(String cnpj) {
            return new PontualidadePorSacado(cnpj, quantidade, pontuais, quantidade - pontuais,
                    percentual(BigDecimal.valueOf(pontuais), BigDecimal.valueOf(quantidade)));
        }
    }
}
