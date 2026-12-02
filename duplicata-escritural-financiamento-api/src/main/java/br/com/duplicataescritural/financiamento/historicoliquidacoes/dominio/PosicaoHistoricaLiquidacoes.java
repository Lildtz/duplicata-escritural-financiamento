package br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Estorno;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Liquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;

public record PosicaoHistoricaLiquidacoes(UUID idPosicao, String origem, String versao, Cortes cortes,
        CompletudeDeclarada completudeDeclarada, ManifestoCobertura manifesto,
        List<ObrigacaoLiquidacao> obrigacoesRecebidas, List<EventoLiquidacao> eventosRecebidos) {

    public PosicaoHistoricaLiquidacoes {
        if (idPosicao == null || idPosicao.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException("UUID da posição inválido");
        }
        ObrigacaoLiquidacao.validarIdentificador(origem, "Origem da posição");
        ObrigacaoLiquidacao.validarIdentificador(versao, "Versão da posição");
        Objects.requireNonNull(cortes, "Cortes obrigatórios");
        Objects.requireNonNull(completudeDeclarada, "Declaração de completude obrigatória");
        Objects.requireNonNull(manifesto, "Manifesto obrigatório");
        obrigacoesRecebidas = List.copyOf(obrigacoesRecebidas);
        eventosRecebidos = List.copyOf(eventosRecebidos);
        if (eventosRecebidos.stream().anyMatch(evento -> !(evento instanceof Liquidacao || evento instanceof Estorno))) {
            throw new IllegalArgumentException("Tipo de evento de liquidação não suportado na posição");
        }
    }

    public enum CompletudeDeclarada { COMPLETA, PARCIAL, DESCONHECIDA }

    /** Uma obrigação com mapa vazio declara explicitamente ausência de eventos no escopo coberto. */
    public record ManifestoCobertura(Map<Referencia, Map<Chave, EventoEsperado>> obrigacoes,
            Optional<CoberturaTemporal> coberturaTemporal) {
        public ManifestoCobertura {
            var copia = new HashMap<Referencia, Map<Chave, EventoEsperado>>();
            obrigacoes.forEach((referencia, eventos) -> copia.put(referencia, Map.copyOf(eventos)));
            obrigacoes = Map.copyOf(copia);
            Objects.requireNonNull(coberturaTemporal, "Presença da evidência temporal deve ser informada");
        }
    }

    public record EventoEsperado(LocalDate dataEfetiva, Instant registradoNaOrigemEm) {
        public EventoEsperado {
            Objects.requireNonNull(dataEfetiva, "Data efetiva esperada obrigatória");
            Objects.requireNonNull(registradoNaOrigemEm, "Instante de registro esperado obrigatório");
        }

        boolean dentroDosCortes(Cortes cortes) {
            return !dataEfetiva.isAfter(cortes.efetividade())
                    && !registradoNaOrigemEm.isAfter(cortes.conhecimento());
        }
    }

    public record CoberturaTemporal(LocalDate desdeEfetividade, LocalDate ateEfetividade,
            Instant conhecimentoConsolidadoAte) {
        public CoberturaTemporal {
            Objects.requireNonNull(desdeEfetividade, "Início da cobertura efetiva obrigatório");
            Objects.requireNonNull(ateEfetividade, "Fim da cobertura efetiva obrigatório");
            Objects.requireNonNull(conhecimentoConsolidadoAte, "Limite de conhecimento consolidado obrigatório");
            if (ateEfetividade.isBefore(desdeEfetividade)) {
                throw new IllegalArgumentException("Intervalo de cobertura efetiva invertido");
            }
        }
    }
}
