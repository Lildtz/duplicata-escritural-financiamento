package br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao;

import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.Indicadores;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.JanelaVencimentos;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Motivo;

public sealed interface AnaliseIndicadoresLiquidacoes {
    ReferenciaAnalise referencia();

    record ReferenciaAnalise(UUID idPosicao, String origem, String versao, Cortes cortes, JanelaVencimentos janela) { }

    record Calculada(ReferenciaAnalise referencia, Indicadores indicadores) implements AnaliseIndicadoresLiquidacoes { }

    record SemBase(ReferenciaAnalise referencia) implements AnaliseIndicadoresLiquidacoes { }

    record Indeterminada(ReferenciaAnalise referencia, Estado estadoDaPosicao, List<Motivo> motivos)
            implements AnaliseIndicadoresLiquidacoes {
        public Indeterminada {
            motivos = List.copyOf(motivos);
        }
    }
}
