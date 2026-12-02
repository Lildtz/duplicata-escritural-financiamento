package br.com.duplicataescritural.financiamento.historicoliquidacoes.infraestrutura;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Chave;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Liquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.EventoLiquidacao.Movimento;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.MotorReconstrucaoLiquidacao.Cortes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.ObrigacaoLiquidacao.Referencia;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.CoberturaTemporal;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.EventoEsperado;
import br.com.duplicataescritural.financiamento.historicoliquidacoes.dominio.PosicaoHistoricaLiquidacoes.ManifestoCobertura;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public final class HistoricoLiquidacoesSimulado {
    public static final UUID POSICAO_COMPLETA = new UUID(0, 201);
    public static final UUID POSICAO_SEM_MOVIMENTOS = new UUID(0, 202);
    public static final UUID POSICAO_INCOMPLETA = new UUID(0, 203);
    public static final UUID POSICAO_INCONSISTENTE = new UUID(0, 204);
    public static final UUID POSICAO_COBERTURA_DESCONHECIDA = new UUID(0, 205);

    private static final String ORIGEM = "SIGNATARIA_SIMULADA";
    private static final LocalDate INICIO = LocalDate.of(2030, 1, 1);

    private final Map<UUID, PosicaoHistoricaLiquidacoes> posicoes;

    public HistoricoLiquidacoesSimulado() {
        var vencimento = LocalDate.of(2030, 1, 10);
        var obrA = new ObrigacaoLiquidacao(new Referencia(ORIGEM, new UUID(0, 211), "11222333000181"),
                "12ABC34501DE35", INICIO, vencimento, new BigDecimal("100"));
        var obrB = new ObrigacaoLiquidacao(new Referencia(ORIGEM, new UUID(0, 212), "11222333000262"),
                "12ABC34501DE35", INICIO, vencimento, new BigDecimal("200"));

        var chaveParcial = new Chave(ORIGEM, "LIQ-1");
        var chaveTotal = new Chave(ORIGEM, "LIQ-2");
        var dataParcial = LocalDate.of(2030, 1, 6);
        var registroParcial = Instant.parse("2030-01-07T12:00:00Z");
        var registroTotal = Instant.parse("2030-01-12T12:00:00Z");
        var cortes = new Cortes(vencimento, registroTotal);
        var escopo = Map.of(obrA.referencia(), Map.of(chaveParcial, new EventoEsperado(dataParcial, registroParcial)),
                obrB.referencia(), Map.of(chaveTotal, new EventoEsperado(vencimento, registroTotal)));
        var manifesto = new ManifestoCobertura(escopo, Optional.of(cobertura(cortes)));

        var parcial = new Liquidacao(new Movimento(chaveParcial, obrA.referencia(), new BigDecimal("40"),
                dataParcial, registroParcial, null));
        var total = new Liquidacao(new Movimento(chaveTotal, obrB.referencia(), new BigDecimal("200"),
                vencimento, registroTotal, null));
        var divergente = new Liquidacao(new Movimento(chaveParcial, obrA.referencia(), new BigDecimal("50"),
                dataParcial, registroParcial, null));
        var obrigacoes = List.of(obrA, obrB);

        var cortesAnteriores = new Cortes(INICIO.plusDays(1), Instant.parse("2030-01-03T12:00:00Z"));
        var manifestoSemMovimentos = new ManifestoCobertura(Map.of(obrA.referencia(), Map.of()),
                Optional.of(cobertura(cortesAnteriores)));

        posicoes = Map.of(
                POSICAO_COMPLETA, posicao(POSICAO_COMPLETA, cortes, CompletudeDeclarada.COMPLETA, manifesto,
                        obrigacoes, parcial, total),
                POSICAO_SEM_MOVIMENTOS, posicao(POSICAO_SEM_MOVIMENTOS, cortesAnteriores, CompletudeDeclarada.COMPLETA,
                        manifestoSemMovimentos, List.of(obrA)),
                POSICAO_INCOMPLETA, posicao(POSICAO_INCOMPLETA, cortes, CompletudeDeclarada.COMPLETA, manifesto,
                        obrigacoes, parcial),
                POSICAO_INCONSISTENTE, posicao(POSICAO_INCONSISTENTE, cortes, CompletudeDeclarada.COMPLETA,
                        manifesto, obrigacoes, parcial, total, divergente),
                POSICAO_COBERTURA_DESCONHECIDA, posicao(POSICAO_COBERTURA_DESCONHECIDA, cortes,
                        CompletudeDeclarada.DESCONHECIDA, new ManifestoCobertura(escopo, Optional.empty()),
                        obrigacoes, parcial, total));
    }

    public Optional<PosicaoHistoricaLiquidacoes> buscar(UUID idPosicao) {
        return Optional.ofNullable(posicoes.get(Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório")));
    }

    private static CoberturaTemporal cobertura(Cortes cortes) {
        return new CoberturaTemporal(INICIO, cortes.efetividade(), cortes.conhecimento());
    }

    private static PosicaoHistoricaLiquidacoes posicao(UUID id, Cortes cortes, CompletudeDeclarada declaracao,
            ManifestoCobertura manifesto, List<ObrigacaoLiquidacao> obrigacoes, EventoLiquidacao... eventos) {
        return new PosicaoHistoricaLiquidacoes(id, ORIGEM, "1", cortes, declaracao, manifesto, obrigacoes, List.of(eventos));
    }
}
