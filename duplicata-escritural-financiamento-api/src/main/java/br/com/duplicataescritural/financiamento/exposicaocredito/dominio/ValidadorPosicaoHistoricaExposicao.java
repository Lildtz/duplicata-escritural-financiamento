package br.com.duplicataescritural.financiamento.exposicaocredito.dominio;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.OperacaoRecebida;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.VinculoAlocacao;

import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.validarCnpj;
import static br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.valorEmCentavos;

public final class ValidadorPosicaoHistoricaExposicao {
    public ResultadoValidacao validar(PosicaoHistoricaExposicao posicao) {
        var motivos = EnumSet.noneOf(Motivo.class);
        var manifesto = posicao.manifesto();
        var esperadas = manifesto.filter(evidencia -> evidencia.referencia().equals(posicao.referencia()))
                .map(PosicaoHistoricaExposicao.ManifestoCobertura::operacoes);
        if (manifesto.isEmpty()) {
            motivos.add(Motivo.MANIFESTO_AUSENTE);
        } else if (esperadas.isEmpty()) {
            motivos.add(Motivo.REFERENCIA_DO_MANIFESTO_DIVERGENTE);
        }
        var vinculosEsperadosPorId = indexarVinculos(
                manifesto.map(PosicaoHistoricaExposicao.ManifestoCobertura::operacoes).orElseGet(Map::of), motivos);
        boolean entregaPodeSerParcial = manifesto.isEmpty() && posicao.completudeDeclarada() != CompletudeDeclarada.COMPLETA;
        var idsOperacoes = new HashSet<UUID>();
        var sacadosPorDuplicata = new HashMap<ReferenciaDuplicata, String>();
        var operacoes = new ArrayList<OperacaoCreditoNaPosicao>();

        for (var operacao : posicao.operacoesRecebidas()) {
            var id = operacao.idOperacao();
            if (!idsOperacoes.add(id)) {
                motivos.add(Motivo.OPERACAO_REPETIDA);
            }
            var alocacoesEsperadas = esperadas.map(mapa -> mapa.getOrDefault(id, Map.of()));
            if (esperadas.isPresent() && !esperadas.orElseThrow().containsKey(id)) {
                motivos.add(Motivo.OPERACAO_INESPERADA);
            }
            var idsAlocacoes = new HashSet<UUID>();
            for (var alocacao : operacao.alocacoes()) {
                if (!idsAlocacoes.add(alocacao.idAlocacao())) {
                    motivos.add(Motivo.ALOCACAO_REPETIDA);
                }
                var vinculo = new VinculoAlocacao(alocacao.duplicata(), alocacao.cnpjSacado());
                verificarSacado(sacadosPorDuplicata, vinculo, Motivo.SACADO_DIVERGENTE_NA_POSICAO, motivos);
                alocacoesEsperadas.ifPresent(mapa -> reconciliarAlocacao(alocacao.idAlocacao(), vinculo,
                        mapa, vinculosEsperadosPorId, motivos));
            }

            boolean faltamAlocacoesEsperadas = alocacoesEsperadas
                    .filter(mapa -> !idsAlocacoes.containsAll(mapa.keySet())).isPresent();
            if (faltamAlocacoesEsperadas) {
                motivos.add(Motivo.ALOCACAO_ESPERADA_AUSENTE);
            }
            if (faltamAlocacoesEsperadas || entregaPodeSerParcial) {
                validarTotaisParciais(operacao, motivos);
            } else {
                reconciliarOperacao(operacao, operacoes, motivos);
            }
        }
        if (esperadas.filter(mapa -> !idsOperacoes.containsAll(mapa.keySet())).isPresent()) {
            motivos.add(Motivo.OPERACAO_ESPERADA_AUSENTE);
        }

        switch (posicao.completudeDeclarada()) {
            case PARCIAL -> motivos.add(Motivo.COMPLETUDE_DECLARADA_PARCIAL);
            case DESCONHECIDA -> motivos.add(Motivo.COMPLETUDE_DECLARADA_DESCONHECIDA);
            case COMPLETA -> { }
        }
        var estado = motivos.stream().map(motivo -> motivo.estado).max(Estado::compareTo).orElse(Estado.COMPLETA);
        boolean coberturaReconciliada = motivos.stream().noneMatch(motivo -> motivo.impedeReconciliacao);
        var conjunto = estado == Estado.COMPLETA
                ? Optional.of(new ConjuntoAlocacoesValidado(posicao.referencia().escopo(), operacoes.stream()
                        .sorted(Comparator.comparing(OperacaoCreditoNaPosicao::idOperacao)).toList()))
                : Optional.<ConjuntoAlocacoesValidado>empty();
        return new ResultadoValidacao(posicao.completudeDeclarada(), coberturaReconciliada, estado,
                List.copyOf(motivos), conjunto);
    }

    private static Map<UUID, Set<VinculoAlocacao>> indexarVinculos(Map<UUID, Map<UUID, VinculoAlocacao>> esperadas,
            Set<Motivo> motivos) {
        var vinculosPorId = new HashMap<UUID, Set<VinculoAlocacao>>();
        var sacadosPorDuplicata = new HashMap<ReferenciaDuplicata, String>();
        for (var alocacoes : esperadas.values()) {
            if (alocacoes.isEmpty()) {
                motivos.add(Motivo.OPERACAO_MANIFESTADA_SEM_ALOCACOES);
            }
            alocacoes.forEach((id, vinculo) -> {
                try {
                    validarCnpj(vinculo.cnpjSacado(), "CNPJ do sacado no manifesto");
                } catch (IllegalArgumentException falha) {
                    motivos.add(Motivo.CNPJ_DO_SACADO_INVALIDO_NO_MANIFESTO);
                }
                vinculosPorId.computeIfAbsent(id, chave -> new HashSet<>()).add(vinculo);
                verificarSacado(sacadosPorDuplicata, vinculo, Motivo.SACADO_DIVERGENTE_NO_MANIFESTO, motivos);
            });
        }
        return vinculosPorId;
    }

    private static void verificarSacado(Map<ReferenciaDuplicata, String> sacados, VinculoAlocacao vinculo,
            Motivo divergencia, Set<Motivo> motivos) {
        var anterior = sacados.putIfAbsent(vinculo.duplicata(), vinculo.cnpjSacado());
        if (anterior != null && !anterior.equals(vinculo.cnpjSacado())) {
            motivos.add(divergencia);
        }
    }

    private static void reconciliarAlocacao(UUID id, VinculoAlocacao recebido, Map<UUID, VinculoAlocacao> esperadas,
            Map<UUID, Set<VinculoAlocacao>> vinculosPorId, Set<Motivo> motivos) {
        var esperado = esperadas.get(id);
        if (recebido.equals(esperado)) {
            return;
        }
        // Um ID sozinho pode reaparecer em outras operações. O vínculo completo distingue a atribuição.
        if (vinculosPorId.getOrDefault(id, Set.of()).contains(recebido)) {
            motivos.add(Motivo.ALOCACAO_VINCULADA_A_OUTRA_OPERACAO);
        } else if (esperado == null) {
            motivos.add(Motivo.ALOCACAO_INESPERADA);
        } else {
            motivos.add(Motivo.VINCULO_DA_ALOCACAO_DIVERGENTE);
        }
    }

    private static void reconciliarOperacao(OperacaoRecebida recebida, List<OperacaoCreditoNaPosicao> operacoes,
            Set<Motivo> motivos) {
        var alocacoes = recebida.alocacoes().stream().sorted(Comparator.comparing(AlocacaoPrincipal::idAlocacao)).toList();
        try {
            operacoes.add(new OperacaoCreditoNaPosicao(recebida.idOperacao(), recebida.principalContratado(),
                    recebida.saldoDevedorPrincipal(), alocacoes));
        } catch (IllegalArgumentException falha) {
            motivos.add(Motivo.OPERACAO_NAO_RECONCILIADA);
        }
    }

    private static void validarTotaisParciais(OperacaoRecebida operacao, Set<Motivo> motivos) {
        BigDecimal principalRestante;
        BigDecimal saldoRestante;
        try {
            principalRestante = valorEmCentavos(operacao.principalContratado(), "Principal da operação");
            saldoRestante = valorEmCentavos(operacao.saldoDevedorPrincipal(), "Saldo da operação");
        } catch (IllegalArgumentException falha) {
            motivos.add(Motivo.OPERACAO_NAO_RECONCILIADA);
            return;
        }
        for (var alocacao : operacao.alocacoes()) {
            principalRestante = principalRestante.subtract(alocacao.principalContratado());
            saldoRestante = saldoRestante.subtract(alocacao.saldoDevedorPrincipal());
        }
        // A viabilidade do residual indica apenas que a entrega é compatível com os totais.
        if (saldoRestante.signum() < 0 || saldoRestante.compareTo(principalRestante) > 0) {
            motivos.add(Motivo.OPERACAO_NAO_RECONCILIADA);
        }
    }

    public enum Estado { COMPLETA, COBERTURA_DESCONHECIDA, INCOMPLETA, INCONSISTENTE }

    public enum Motivo {
        MANIFESTO_AUSENTE(Estado.COBERTURA_DESCONHECIDA, true),
        COMPLETUDE_DECLARADA_DESCONHECIDA(Estado.COBERTURA_DESCONHECIDA, false),
        COMPLETUDE_DECLARADA_PARCIAL(Estado.INCOMPLETA, false),
        OPERACAO_ESPERADA_AUSENTE(Estado.INCOMPLETA, true),
        ALOCACAO_ESPERADA_AUSENTE(Estado.INCOMPLETA, true),
        REFERENCIA_DO_MANIFESTO_DIVERGENTE(Estado.INCONSISTENTE, true),
        OPERACAO_MANIFESTADA_SEM_ALOCACOES(Estado.INCONSISTENTE, true),
        CNPJ_DO_SACADO_INVALIDO_NO_MANIFESTO(Estado.INCONSISTENTE, true),
        SACADO_DIVERGENTE_NO_MANIFESTO(Estado.INCONSISTENTE, true),
        OPERACAO_INESPERADA(Estado.INCONSISTENTE, true),
        OPERACAO_REPETIDA(Estado.INCONSISTENTE, true),
        ALOCACAO_INESPERADA(Estado.INCONSISTENTE, true),
        ALOCACAO_REPETIDA(Estado.INCONSISTENTE, true),
        ALOCACAO_VINCULADA_A_OUTRA_OPERACAO(Estado.INCONSISTENTE, true),
        VINCULO_DA_ALOCACAO_DIVERGENTE(Estado.INCONSISTENTE, true),
        SACADO_DIVERGENTE_NA_POSICAO(Estado.INCONSISTENTE, false),
        OPERACAO_NAO_RECONCILIADA(Estado.INCONSISTENTE, false);

        private final Estado estado;
        private final boolean impedeReconciliacao;

        Motivo(Estado estado, boolean impedeReconciliacao) {
            this.estado = estado;
            this.impedeReconciliacao = impedeReconciliacao;
        }
    }

    public record ResultadoValidacao(CompletudeDeclarada completudeDeclarada, boolean coberturaReconciliada,
            Estado estado, List<Motivo> motivos, Optional<ConjuntoAlocacoesValidado> conjuntoValidado) {
        public ResultadoValidacao {
            motivos = List.copyOf(motivos);
            if ((estado == Estado.COMPLETA) != conjuntoValidado.isPresent()) {
                throw new IllegalArgumentException("Conjunto validado exige posição completa");
            }
        }

        public boolean consistente() {
            return estado != Estado.INCONSISTENTE;
        }
    }
}
