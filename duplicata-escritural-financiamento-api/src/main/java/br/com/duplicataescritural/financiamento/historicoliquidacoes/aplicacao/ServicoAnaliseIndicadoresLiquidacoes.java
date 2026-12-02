package br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Calculada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.Indeterminada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.ReferenciaAnalise;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.aplicacao.AnaliseIndicadoresLiquidacoes.SemBase;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.AnalisadorIndicadoresLiquidacoes.JanelaVencimentos;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ValidadorPosicaoHistoricaLiquidacoes.Estado;

public final class ServicoAnaliseIndicadoresLiquidacoes {
    private final Function<UUID, Optional<PosicaoHistoricaLiquidacoes>> buscarPosicao;
    private final ValidadorPosicaoHistoricaLiquidacoes validador = new ValidadorPosicaoHistoricaLiquidacoes();
    private final AnalisadorIndicadoresLiquidacoes analisador = new AnalisadorIndicadoresLiquidacoes();

    public ServicoAnaliseIndicadoresLiquidacoes(Function<UUID, Optional<PosicaoHistoricaLiquidacoes>> buscarPosicao) {
        this.buscarPosicao = Objects.requireNonNull(buscarPosicao, "Fonte de posições obrigatória");
    }

    public Optional<AnaliseIndicadoresLiquidacoes> analisar(UUID idPosicao, JanelaVencimentos janela, Cortes cortes) {
        Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório");
        Objects.requireNonNull(janela, "Janela de vencimentos obrigatória");
        Objects.requireNonNull(cortes, "Cortes obrigatórios");
        janela.validarFimAte(cortes.efetividade());
        return buscarPosicao.apply(idPosicao).map(posicao -> {
            if (!idPosicao.equals(posicao.idPosicao())) {
                throw new IllegalStateException("Histórico retornou posição com identificador divergente");
            }
            return analisarPosicao(posicao, janela, cortes);
        });
    }

    private AnaliseIndicadoresLiquidacoes analisarPosicao(PosicaoHistoricaLiquidacoes posicao, JanelaVencimentos janela,
            Cortes cortes) {
        if (!posicao.cortes().equals(cortes)) {
            throw new IllegalArgumentException("Cortes solicitados diferentes dos cortes da posição histórica");
        }

        var referencia = new ReferenciaAnalise(posicao.idPosicao(), posicao.origem(), posicao.versao(),
                posicao.cortes(), janela);
        var validacao = validador.validar(posicao);
        if (validacao.estado() != Estado.VALIDA) {
            return new Indeterminada(referencia, validacao.estado(), validacao.motivos());
        }
        var indicadores = analisador.calcular(validacao, janela);
        return indicadores.semBase() ? new SemBase(referencia) : new Calculada(referencia, indicadores);
    }
}
