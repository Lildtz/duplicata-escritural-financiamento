package br.com.duplicataescritural.financiamento.concentracao.aplicacao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ConcentracaoNominal;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica;

/** Concentração nominal das candidatas a financiamento no universo declarado da posição histórica. */
public sealed interface AnaliseConcentracaoPosicao
        permits AnaliseConcentracaoPosicao.Calculada, AnaliseConcentracaoPosicao.Indeterminada {
    ReferenciaPosicao referencia();

    record ReferenciaPosicao(UUID idPosicao, String origem, UniversoAgendas universo, Instant referenciaEm) { }

    record Calculada(ReferenciaPosicao referencia, LocalDate dataComercial, ConcentracaoNominal concentracao)
            implements AnaliseConcentracaoPosicao { }

    record Indeterminada(ReferenciaPosicao referencia, ValidadorPosicaoHistorica.Estado estadoPosicao,
            List<ValidadorPosicaoHistorica.Motivo> motivosPosicao, List<ImpedimentoDuplicata> impedimentos)
            implements AnaliseConcentracaoPosicao {
        public Indeterminada {
            motivosPosicao = List.copyOf(motivosPosicao);
            impedimentos = List.copyOf(impedimentos);
        }
    }

    record ImpedimentoDuplicata(UUID idDuplicata, List<MotivoDuplicata> motivos,
            List<AvaliacaoElegibilidade.Motivo> motivosElegibilidade) {
        public ImpedimentoDuplicata {
            motivos = List.copyOf(motivos);
            motivosElegibilidade = List.copyOf(motivosElegibilidade);
        }
    }

    enum MotivoDuplicata {
        COMPROMETIMENTO_CONTRADITORIO,
        ELEGIBILIDADE_INDETERMINADA,
        VALOR_NOMINAL_IRREPRESENTAVEL,
        REGISTRO_DESCONHECIDO,
        PAGAMENTO_DESCONHECIDO,
        COMPROMETIMENTO_DESCONHECIDO
    }
}
