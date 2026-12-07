package br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Calculada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.Indeterminada;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.MotivoSemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.aplicacao.AnaliseExposicaoCredito.SemBase;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AnalisadorExposicaoCredito;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ValidadorPosicaoHistoricaExposicao.Estado;

public final class ServicoAnaliseExposicaoCredito {
    private final Function<UUID, Optional<PosicaoHistoricaExposicao>> buscarPosicao;
    private final ValidadorPosicaoHistoricaExposicao validador;
    private final AnalisadorExposicaoCredito analisador;

    public ServicoAnaliseExposicaoCredito(Function<UUID, Optional<PosicaoHistoricaExposicao>> buscarPosicao,
            ValidadorPosicaoHistoricaExposicao validador, AnalisadorExposicaoCredito analisador) {
        this.buscarPosicao = Objects.requireNonNull(buscarPosicao, "Fonte de posições obrigatória");
        this.validador = Objects.requireNonNull(validador);
        this.analisador = Objects.requireNonNull(analisador);
    }

    public Optional<AnaliseExposicaoCredito> analisar(UUID idPosicao) {
        Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório");
        return buscarPosicao.apply(idPosicao).map(posicao -> {
            if (!idPosicao.equals(posicao.referencia().escopo().idPosicao())) {
                throw new IllegalStateException("Histórico retornou posição com identificador divergente");
            }
            return analisarPosicao(posicao);
        });
    }

    private AnaliseExposicaoCredito analisarPosicao(PosicaoHistoricaExposicao posicao) {
        var referencia = posicao.referencia();
        var validacao = validador.validar(posicao);
        if (validacao.estado() != Estado.COMPLETA) {
            return new Indeterminada(referencia, validacao.completudeDeclarada(), validacao.estado(),
                    validacao.coberturaReconciliada(), validacao.motivos());
        }
        var conjunto = validacao.conjuntoValidado().orElseThrow();
        int quantidadeOperacoes = conjunto.operacoes().size();
        if (quantidadeOperacoes == 0) {
            return new SemBase(referencia, MotivoSemBase.SEM_OPERACOES);
        }
        var exposicao = analisador.analisar(conjunto);
        return exposicao.exposicaoTotal().signum() == 0
                ? new SemBase(referencia, MotivoSemBase.SEM_SALDO_DE_PRINCIPAL)
                : new Calculada(referencia, exposicao, quantidadeOperacoes);
    }
}
