package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.ProjecaoFinanceira;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;

public final class ValidadorPosicaoHistoricaLiquidacoes {
    private final MotorReconstrucaoLiquidacao motor = new MotorReconstrucaoLiquidacao();

    public ResultadoValidacao validar(PosicaoHistoricaLiquidacoes posicao) {
        Objects.requireNonNull(posicao, "Posição obrigatória");
        var motivos = EnumSet.noneOf(Motivo.class);
        var obrigacoes = reconciliarObrigacoes(posicao, motivos);
        var eventos = reconciliarEventos(posicao, motivos);
        boolean manifestoReconciliado = motivos.isEmpty();
        boolean coberturaTemporalDemonstrada = verificarCoberturaTemporal(posicao, motivos);
        switch (posicao.completudeDeclarada()) {
            case PARCIAL -> motivos.add(Motivo.COMPLETUDE_DECLARADA_PARCIAL);
            case DESCONHECIDA -> motivos.add(Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA);
            case COMPLETA -> { }
        }

        Map<Referencia, ProjecaoFinanceira> projecoes = motivos.isEmpty()
                ? reconstruir(posicao, obrigacoes, eventos, motivos)
                : Map.of();
        return new ResultadoValidacao(posicao, estado(motivos), manifestoReconciliado,
                coberturaTemporalDemonstrada, List.copyOf(motivos), projecoes);
    }

    private static Map<Referencia, ObrigacaoLiquidacao> reconciliarObrigacoes(PosicaoHistoricaLiquidacoes posicao,
            Set<Motivo> motivos) {
        var esperadas = posicao.manifesto().obrigacoes();
        var recebidas = new HashMap<Referencia, ObrigacaoLiquidacao>();
        for (var obrigacao : posicao.obrigacoesRecebidas()) {
            if (recebidas.putIfAbsent(obrigacao.referencia(), obrigacao) != null) {
                motivos.add(Motivo.OBRIGACAO_RECEBIDA_DUPLICADA);
            }
            var eventosEsperados = esperadas.get(obrigacao.referencia());
            if (eventosEsperados == null) {
                motivos.add(Motivo.OBRIGACAO_RECEBIDA_NAO_DECLARADA);
            } else if (eventosEsperados.values().stream().anyMatch(evento -> evento.dataEfetiva().isBefore(obrigacao.inicio()))) {
                motivos.add(Motivo.EVENTO_ANTERIOR_A_OBRIGACAO);
            }
            if (obrigacao.inicio().isAfter(posicao.cortes().efetividade())) {
                motivos.add(Motivo.OBRIGACAO_POSTERIOR_AO_CORTE);
            }
        }
        if (!recebidas.keySet().containsAll(esperadas.keySet())) {
            motivos.add(Motivo.OBRIGACAO_ESPERADA_AUSENTE);
        }
        return recebidas;
    }

    private static Map<Referencia, Map<Chave, EventoLiquidacao>> reconciliarEventos(PosicaoHistoricaLiquidacoes posicao,
            Set<Motivo> motivos) {
        var manifesto = posicao.manifesto().obrigacoes();
        var chavesEsperadas = new HashSet<Chave>();
        manifesto.values().forEach(esperados -> esperados.keySet().forEach(chave -> {
            if (!chavesEsperadas.add(chave)) {
                motivos.add(Motivo.CHAVE_ESPERADA_EM_MULTIPLAS_OBRIGACOES);
            }
        }));

        var recebidosPorChave = new HashMap<Chave, EventoLiquidacao>();
        var recebidosPorObrigacao = new HashMap<Referencia, Map<Chave, EventoLiquidacao>>();
        for (var evento : posicao.eventosRecebidos()) {
            var movimento = evento.movimento();
            var anterior = recebidosPorChave.putIfAbsent(movimento.chave(), evento);
            if (anterior != null && !anterior.equals(evento)) {
                motivos.add(Motivo.CONFLITO_DE_IDEMPOTENCIA);
            }
            recebidosPorObrigacao.computeIfAbsent(movimento.obrigacao(), referencia -> new HashMap<>())
                    .putIfAbsent(movimento.chave(), evento);
            var esperados = manifesto.getOrDefault(movimento.obrigacao(), Map.of());
            var esperado = esperados.get(movimento.chave());
            if (esperado == null) {
                motivos.add(chavesEsperadas.contains(movimento.chave())
                        ? Motivo.EVENTO_VINCULADO_A_OUTRA_OBRIGACAO : Motivo.EVENTO_RECEBIDO_NAO_DECLARADO);
            } else if (!esperado.dataEfetiva().equals(movimento.dataEfetiva())
                    || !esperado.registradoNaOrigemEm().equals(movimento.registradoNaOrigemEm())) {
                motivos.add(Motivo.DATAS_DO_EVENTO_DIVERGEM_DO_MANIFESTO);
            }
        }
        manifesto.forEach((referencia, esperados) -> {
            var recebidos = recebidosPorObrigacao.getOrDefault(referencia, Map.of());
            esperados.forEach((chave, esperado) -> {
                if (esperado.dentroDosCortes(posicao.cortes()) && !recebidos.containsKey(chave)) {
                    motivos.add(Motivo.EVENTO_ESPERADO_AUSENTE);
                }
            });
        });
        return recebidosPorObrigacao;
    }

    private static boolean verificarCoberturaTemporal(PosicaoHistoricaLiquidacoes posicao, Set<Motivo> motivos) {
        var evidencia = posicao.manifesto().coberturaTemporal();
        if (evidencia.isEmpty()) {
            motivos.add(Motivo.COBERTURA_TEMPORAL_NAO_INFORMADA);
            return false;
        }
        var cobertura = evidencia.orElseThrow();
        boolean intervaloSuficiente = !(cobertura.desdeEfetividade().isAfter(posicao.cortes().efetividade())
                || cobertura.ateEfetividade().isBefore(posicao.cortes().efetividade())
                || posicao.obrigacoesRecebidas().stream()
                        .filter(obrigacao -> posicao.manifesto().obrigacoes().containsKey(obrigacao.referencia()))
                        .anyMatch(obrigacao -> cobertura.desdeEfetividade().isAfter(obrigacao.inicio())));
        if (!intervaloSuficiente) {
            motivos.add(Motivo.INTERVALO_EFETIVO_INSUFICIENTE);
        }
        boolean conhecimentoSuficiente = !cobertura.conhecimentoConsolidadoAte().isBefore(posicao.cortes().conhecimento());
        if (!conhecimentoSuficiente) {
            motivos.add(Motivo.CONHECIMENTO_CONSOLIDADO_INSUFICIENTE);
        }
        return intervaloSuficiente && conhecimentoSuficiente && !motivos.contains(Motivo.OBRIGACAO_ESPERADA_AUSENTE);
    }

    private Map<Referencia, ProjecaoFinanceira> reconstruir(PosicaoHistoricaLiquidacoes posicao,
            Map<Referencia, ObrigacaoLiquidacao> obrigacoes,
            Map<Referencia, Map<Chave, EventoLiquidacao>> eventosPorObrigacao, Set<Motivo> motivos) {
        var projecoes = new HashMap<Referencia, ProjecaoFinanceira>();
        try {
            obrigacoes.forEach((referencia, obrigacao) -> projecoes.put(referencia,
                    motor.reconstruir(obrigacao, List.copyOf(eventosPorObrigacao.getOrDefault(referencia, Map.of()).values()),
                            posicao.cortes())));
        } catch (IllegalArgumentException falha) {
            motivos.add(Motivo.RECONSTRUCAO_FINANCEIRA_INVALIDA);
            return Map.of();
        }
        return projecoes;
    }

    private static Estado estado(Set<Motivo> motivos) {
        return motivos.stream().map(motivo -> motivo.estado).max(Estado::compareTo).orElse(Estado.VALIDA);
    }

    public enum Estado { VALIDA, COBERTURA_DESCONHECIDA, INCOMPLETA, INCONSISTENTE }

    public enum Motivo {
        COMPLETUDE_DECLARADA_PARCIAL(Estado.INCOMPLETA),
        COMPLETUDE_DECLARADA_DESCONHECIDA(Estado.COBERTURA_DESCONHECIDA),
        COBERTURA_TEMPORAL_NAO_INFORMADA(Estado.COBERTURA_DESCONHECIDA),
        INTERVALO_EFETIVO_INSUFICIENTE(Estado.INCOMPLETA),
        CONHECIMENTO_CONSOLIDADO_INSUFICIENTE(Estado.INCOMPLETA),
        OBRIGACAO_ESPERADA_AUSENTE(Estado.INCOMPLETA),
        EVENTO_ESPERADO_AUSENTE(Estado.INCOMPLETA),
        OBRIGACAO_RECEBIDA_NAO_DECLARADA(Estado.INCONSISTENTE),
        OBRIGACAO_RECEBIDA_DUPLICADA(Estado.INCONSISTENTE),
        OBRIGACAO_POSTERIOR_AO_CORTE(Estado.INCONSISTENTE),
        CHAVE_ESPERADA_EM_MULTIPLAS_OBRIGACOES(Estado.INCONSISTENTE),
        EVENTO_ANTERIOR_A_OBRIGACAO(Estado.INCONSISTENTE),
        EVENTO_RECEBIDO_NAO_DECLARADO(Estado.INCONSISTENTE),
        EVENTO_VINCULADO_A_OUTRA_OBRIGACAO(Estado.INCONSISTENTE),
        DATAS_DO_EVENTO_DIVERGEM_DO_MANIFESTO(Estado.INCONSISTENTE),
        CONFLITO_DE_IDEMPOTENCIA(Estado.INCONSISTENTE),
        RECONSTRUCAO_FINANCEIRA_INVALIDA(Estado.INCONSISTENTE);

        private final Estado estado;

        Motivo(Estado estado) {
            this.estado = estado;
        }
    }

    public record ResultadoValidacao(PosicaoHistoricaLiquidacoes posicao, Estado estado,
            boolean manifestoReconciliado, boolean coberturaTemporalDemonstrada, List<Motivo> motivos,
            Map<Referencia, ProjecaoFinanceira> projecoes) {
        public ResultadoValidacao {
            motivos = List.copyOf(motivos);
            projecoes = Map.copyOf(projecoes);
            if (estado != Estado.VALIDA && !projecoes.isEmpty()) {
                throw new IllegalArgumentException("Projeções exigem posição válida");
            }
        }

        public boolean validaSemMovimentos() {
            return estado == Estado.VALIDA && posicao.manifesto().obrigacoes().values().stream()
                    .flatMap(eventos -> eventos.values().stream())
                    .noneMatch(evento -> evento.dentroDosCortes(posicao.cortes()));
        }
    }
}
