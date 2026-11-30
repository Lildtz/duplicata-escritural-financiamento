package br.com.duplicataescritural.financiamento.concentracao.aplicacao;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Calculada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ImpedimentoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Indeterminada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.MotivoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.ConjuntoNominalValidado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.DuplicataNominal;
import br.com.duplicataescritural.financiamento.concentracao.dominio.EscopoConcentracao;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.Comprometimento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.DuplicataNaPosicao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoPagamento;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.SituacaoRegistro;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica;

public class ServicoAnaliseConcentracao {
    private final Function<UUID, Optional<PosicaoHistoricaAgendas>> buscarPosicao;
    private final ValidadorPosicaoHistorica validador;
    private final MotorElegibilidade elegibilidade;
    private final AnalisadorConcentracaoSacado analisador;

    public ServicoAnaliseConcentracao(Function<UUID, Optional<PosicaoHistoricaAgendas>> buscarPosicao,
            ValidadorPosicaoHistorica validador, MotorElegibilidade elegibilidade, AnalisadorConcentracaoSacado analisador) {
        this.buscarPosicao = Objects.requireNonNull(buscarPosicao);
        this.validador = Objects.requireNonNull(validador);
        this.elegibilidade = Objects.requireNonNull(elegibilidade);
        this.analisador = Objects.requireNonNull(analisador);
    }

    public Optional<AnaliseConcentracaoPosicao> analisar(UUID idPosicao) {
        Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório");
        return buscarPosicao.apply(idPosicao).map(posicao -> {
            if (!idPosicao.equals(posicao.idPosicao())) {
                throw new IllegalStateException("Histórico retornou posição com identificador divergente");
            }
            var referencia = new ReferenciaPosicao(posicao.idPosicao(), posicao.origem(), posicao.universo(),
                    posicao.referenciaEm());
            var validacao = validador.validar(posicao);
            return validacao.posicaoValidada()
                    .map(validada -> analisarPosicaoValidada(validada, referencia, validacao.estado()))
                    .orElseGet(() -> new Indeterminada(referencia, validacao.estado(), validacao.motivos(), List.of()));
        });
    }

    private AnaliseConcentracaoPosicao analisarPosicaoValidada(PosicaoHistoricaAgendas posicao,
            ReferenciaPosicao referencia, ValidadorPosicaoHistorica.Estado estado) {
        var dataComercial = posicao.dataComercial();
        var candidatas = new ArrayList<DuplicataNominal>();
        var impedimentos = new ArrayList<ImpedimentoDuplicata>();
        for (var agenda : posicao.agendasRecebidas()) {
            for (var duplicata : agenda.duplicatas()) {
                classificar(duplicata, dataComercial, candidatas, impedimentos);
            }
        }
        if (!impedimentos.isEmpty()) {
            impedimentos.sort(Comparator.comparing(ImpedimentoDuplicata::idDuplicata));
            return new Indeterminada(referencia, estado, List.of(), impedimentos);
        }

        var escopo = new EscopoConcentracao(posicao.idPosicao(), posicao.origem() + "/" + posicao.idPosicao(),
                posicao.referenciaEm());
        var conjunto = new ConjuntoNominalValidado(escopo, candidatas);
        return new Calculada(referencia, dataComercial, analisador.analisar(conjunto));
    }

    private void classificar(DuplicataNaPosicao duplicata, LocalDate dataComercial, List<DuplicataNominal> candidatas,
            List<ImpedimentoDuplicata> impedimentos) {
        var dados = duplicata.dados();
        var motivos = EnumSet.noneOf(MotivoDuplicata.class);
        boolean cancelada = duplicata.registro() == SituacaoRegistro.CANCELADA;
        boolean liquidada = duplicata.pagamento() == SituacaoPagamento.LIQUIDADA;
        boolean comprometida = duplicata.comprometimento() == Comprometimento.COMPROMETIDA;

        // Por política conservadora desta análise, a combinação exige esclarecimento.
        if (comprometida && (cancelada || liquidada)) {
            motivos.add(MotivoDuplicata.COMPROMETIMENTO_CONTRADITORIO);
        }

        AvaliacaoElegibilidade avaliacao;
        try {
            avaliacao = elegibilidade.avaliar(dados, dataComercial);
        } catch (ArithmeticException falha) {
            motivos.add(MotivoDuplicata.VALOR_NOMINAL_IRREPRESENTAVEL);
            impedimentos.add(new ImpedimentoDuplicata(dados.idDuplicata(), List.copyOf(motivos), List.of()));
            return;
        }
        var motivosElegibilidade = List.<AvaliacaoElegibilidade.Motivo>of();
        if (avaliacao.resultado() == Resultado.INDETERMINADO) {
            motivos.add(MotivoDuplicata.ELEGIBILIDADE_INDETERMINADA);
            motivosElegibilidade = avaliacao.motivos();
        }

        boolean excluida = cancelada || liquidada || comprometida
                || duplicata.pagamento() == SituacaoPagamento.PARCIALMENTE_LIQUIDADA
                || avaliacao.resultado() == Resultado.INELEGIVEL;
        if (motivos.isEmpty() && !excluida) {
            registrarSituacoesDesconhecidas(duplicata, motivos);
        }
        if (!motivos.isEmpty()) {
            impedimentos.add(new ImpedimentoDuplicata(dados.idDuplicata(), List.copyOf(motivos), motivosElegibilidade));
        } else if (!excluida) {
            try {
                candidatas.add(new DuplicataNominal(dados.idDuplicata(), duplicata.cnpjSacador(), dados.cnpjSacado(),
                        dados.valorNominal()));
            } catch (IllegalArgumentException falha) {
                if (!(falha.getCause() instanceof ArithmeticException)) {
                    throw falha;
                }
                impedimentos.add(new ImpedimentoDuplicata(dados.idDuplicata(),
                        List.of(MotivoDuplicata.VALOR_NOMINAL_IRREPRESENTAVEL), List.of()));
            }
        }
    }

    private static void registrarSituacoesDesconhecidas(DuplicataNaPosicao duplicata, EnumSet<MotivoDuplicata> motivos) {
        if (duplicata.registro() == SituacaoRegistro.DESCONHECIDA) {
            motivos.add(MotivoDuplicata.REGISTRO_DESCONHECIDO);
        }
        if (duplicata.pagamento() == SituacaoPagamento.DESCONHECIDA) {
            motivos.add(MotivoDuplicata.PAGAMENTO_DESCONHECIDO);
        }
        if (duplicata.comprometimento() == Comprometimento.DESCONHECIDO) {
            motivos.add(MotivoDuplicata.COMPROMETIMENTO_DESCONHECIDO);
        }
    }
}
