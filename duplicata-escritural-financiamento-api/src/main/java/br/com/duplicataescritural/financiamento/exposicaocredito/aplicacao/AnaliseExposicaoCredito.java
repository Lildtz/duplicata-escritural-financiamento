package br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito.ExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Motivo;

/** Exposição de principal atribuída analiticamente aos sacados no universo declarado da posição. */
public sealed interface AnaliseExposicaoCredito
        permits AnaliseExposicaoCredito.Calculada, AnaliseExposicaoCredito.SemBase, AnaliseExposicaoCredito.Indeterminada {
    ReferenciaPosicao referencia();

    record Calculada(ReferenciaPosicao referencia, ExposicaoCredito exposicao, int quantidadeOperacoes)
            implements AnaliseExposicaoCredito {
        public Calculada {
            Objects.requireNonNull(referencia);
            Objects.requireNonNull(exposicao);
            if (!referencia.escopo().equals(exposicao.escopo())) {
                throw new IllegalArgumentException("Escopo da exposição diverge da posição analisada");
            }
            if (quantidadeOperacoes <= 0 || exposicao.exposicaoTotal().signum() <= 0 || exposicao.grupos().isEmpty()) {
                throw new IllegalArgumentException("Análise calculada exige operações e exposição positiva por sacado");
            }
        }
    }

    enum MotivoSemBase { SEM_OPERACOES, SEM_SALDO_DE_PRINCIPAL }

    record SemBase(ReferenciaPosicao referencia, MotivoSemBase motivo) implements AnaliseExposicaoCredito {
        private static final BigDecimal ZERO_EM_CENTAVOS = BigDecimal.ZERO.setScale(2);

        public SemBase {
            Objects.requireNonNull(referencia);
            Objects.requireNonNull(motivo);
        }

        public BigDecimal exposicaoTotal() {
            return ZERO_EM_CENTAVOS;
        }
    }

    record Indeterminada(ReferenciaPosicao referencia, CompletudeDeclarada completudeDeclarada, Estado estado,
            boolean coberturaReconciliada, List<Motivo> motivos) implements AnaliseExposicaoCredito {
        public Indeterminada {
            Objects.requireNonNull(referencia);
            Objects.requireNonNull(completudeDeclarada);
            Objects.requireNonNull(estado);
            motivos = List.copyOf(motivos);
            if (estado == Estado.COMPLETA || motivos.isEmpty()) {
                throw new IllegalArgumentException("Análise indeterminada exige rejeição da posição com diagnóstico");
            }
        }
    }
}
