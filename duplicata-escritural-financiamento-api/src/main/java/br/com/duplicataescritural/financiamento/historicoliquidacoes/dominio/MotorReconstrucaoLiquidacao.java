package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Estorno;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Liquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Movimento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;

public final class MotorReconstrucaoLiquidacao {
    private static final Comparator<Movimento> ORDEM_EFETIVA = Comparator.comparing(Movimento::dataEfetiva)
            .thenComparing(Movimento::sequencia, Comparator.nullsFirst(Comparator.naturalOrder()));

    public ProjecaoFinanceira reconstruir(ObrigacaoLiquidacao obrigacao, List<? extends EventoLiquidacao> eventos,
            Cortes cortes) {
        Objects.requireNonNull(obrigacao, "Obrigação obrigatória");
        Objects.requireNonNull(eventos, "Lista de eventos obrigatória");
        Objects.requireNonNull(cortes, "Cortes obrigatórios");
        if (cortes.efetividade().isBefore(obrigacao.inicio())) {
            throw new IllegalArgumentException("Corte efetivo anterior ao início da obrigação");
        }

        var movimentos = selecionarMovimentos(obrigacao, eventos, cortes);
        Map<Chave, BigDecimal> reversiveis = new HashMap<>();
        BigDecimal amortizado = BigDecimal.ZERO.setScale(2);
        BigDecimal principal = obrigacao.principalExigivel();
        for (var evento : movimentos) {
            var movimento = evento.movimento();
            var valor = movimento.valorPrincipal();
            switch (evento) {
                case Liquidacao liquidacao -> {
                    amortizado = amortizado.add(valor);
                    if (amortizado.compareTo(principal) > 0) {
                        throw new IllegalArgumentException("Liquidação ultrapassa o principal exigível");
                    }
                    reversiveis.put(movimento.chave(), valor);
                }
                case Estorno estorno -> {
                    var chaveOriginal = estorno.liquidacaoOriginal();
                    var reversivel = reversiveis.get(chaveOriginal);
                    if (reversivel == null) {
                        throw new IllegalArgumentException("Liquidação original ausente nos cortes ou posterior ao estorno");
                    }
                    if (valor.compareTo(reversivel) > 0) {
                        throw new IllegalArgumentException("Estorno ultrapassa o valor reversível da liquidação original");
                    }
                    reversiveis.put(chaveOriginal, reversivel.subtract(valor));
                    amortizado = amortizado.subtract(valor);
                }
                default -> throw tipoNaoSuportado();
            }
        }

        var saldo = principal.subtract(amortizado);
        return new ProjecaoFinanceira(obrigacao.referencia(), cortes, amortizado, saldo,
                situacao(amortizado, saldo));
    }

    private static List<EventoLiquidacao> selecionarMovimentos(ObrigacaoLiquidacao obrigacao,
            List<? extends EventoLiquidacao> eventos, Cortes cortes) {
        if (eventos.stream().anyMatch(evento -> !(evento instanceof Liquidacao || evento instanceof Estorno))) {
            throw tipoNaoSuportado();
        }
        Map<Chave, EventoLiquidacao> porChave = new HashMap<>();
        for (var evento : eventos) {
            var anterior = porChave.putIfAbsent(evento.movimento().chave(), evento);
            if (anterior != null && !anterior.equals(evento)) {
                throw new IllegalArgumentException("Conflito de idempotência na chave do evento");
            }
        }

        var eventosUnicos = porChave.values();
        if (eventosUnicos.stream().anyMatch(evento -> !evento.movimento().obrigacao().equals(obrigacao.referencia()))) {
            throw new IllegalArgumentException("Evento vinculado a outra obrigação");
        }
        if (eventosUnicos.stream().anyMatch(evento -> evento.movimento().dataEfetiva().isBefore(obrigacao.inicio()))) {
            throw new IllegalArgumentException("Evento efetivo anterior ao início da obrigação");
        }

        var selecionados = eventosUnicos.stream()
                .filter(evento -> !evento.movimento().dataEfetiva().isAfter(cortes.efetividade())
                        && !evento.movimento().registradoNaOrigemEm().isAfter(cortes.conhecimento()))
                .sorted(Comparator.comparing(EventoLiquidacao::movimento, ORDEM_EFETIVA))
                .toList();
        for (int i = 1; i < selecionados.size(); i++) {
            var anterior = selecionados.get(i - 1).movimento();
            var atual = selecionados.get(i).movimento();
            if (anterior.dataEfetiva().equals(atual.dataEfetiva())
                    && (anterior.sequencia() == null || anterior.sequencia().equals(atual.sequencia())
                            || !anterior.chave().origem().equals(atual.chave().origem()))) {
                throw new IllegalArgumentException("Sequência ambígua para movimentos na mesma data efetiva");
            }
        }
        return selecionados;
    }

    private static IllegalArgumentException tipoNaoSuportado() {
        return new IllegalArgumentException("Tipo de evento de liquidação não suportado");
    }

    private static SituacaoPagamento situacao(BigDecimal amortizado, BigDecimal saldo) {
        if (amortizado.signum() == 0) {
            return SituacaoPagamento.EM_ABERTO;
        }
        return saldo.signum() == 0 ? SituacaoPagamento.LIQUIDADA : SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
    }

    public record Cortes(LocalDate efetividade, Instant conhecimento) {
        public Cortes {
            Objects.requireNonNull(efetividade, "Corte de efetividade obrigatório");
            Objects.requireNonNull(conhecimento, "Corte de conhecimento obrigatório");
        }
    }

    /** Projeção dos eventos fornecidos para os cortes informados. A cobertura do histórico é desconhecida. */
    public record ProjecaoFinanceira(Referencia obrigacao, Cortes cortes, BigDecimal principalAmortizadoLiquido,
            BigDecimal saldoPrincipal, SituacaoPagamento situacao) { }

    public enum SituacaoPagamento { EM_ABERTO, PARCIALMENTE_LIQUIDADA, LIQUIDADA }
}
