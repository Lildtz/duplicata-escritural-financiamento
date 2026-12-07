package br.com.duplicataescritural.financiamento.exposicaocredito.infraestrutura;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.AlocacaoPrincipal.ReferenciaDuplicata;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.ConjuntoAlocacoesValidado.Escopo;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.CompletudeDeclarada;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ManifestoCobertura;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.OperacaoRecebida;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.exposicaocredito.dominio.PosicaoHistoricaExposicao.VinculoAlocacao;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public final class HistoricoExposicaoCreditoSimulado {
    public static final UUID POSICAO_COMPLETA = new UUID(0, 301);
    public static final UUID POSICAO_SEM_OPERACOES = new UUID(0, 302);
    public static final UUID POSICAO_AMORTIZADA = new UUID(0, 303);
    public static final UUID POSICAO_OPERACAO_AUSENTE = new UUID(0, 304);
    public static final UUID POSICAO_ALOCACAO_AUSENTE = new UUID(0, 305);
    public static final UUID POSICAO_INCONSISTENTE = new UUID(0, 306);
    public static final UUID POSICAO_COBERTURA_DESCONHECIDA = new UUID(0, 307);

    private static final Instant REFERENCIA = Instant.parse("2030-01-15T12:00:00Z");
    private static final UUID OPERACAO_A = new UUID(0, 311);
    private static final UUID OPERACAO_B = new UUID(0, 312);
    private static final UUID ALOCACAO_A = new UUID(0, 321);
    private static final UUID ALOCACAO_B = new UUID(0, 322);
    private static final String ORIGEM_DUPLICATA = "ESCRITURADOR_FICTICIO";
    private static final String SACADO_A = "12ABC34501DE35";
    private static final String SACADO_B = "12ABC34502DE06";
    private static final ReferenciaDuplicata DUPLICATA_A =
            new ReferenciaDuplicata(ORIGEM_DUPLICATA, new UUID(0, 331), "11222333000181");
    private static final ReferenciaDuplicata DUPLICATA_B =
            new ReferenciaDuplicata(ORIGEM_DUPLICATA, new UUID(0, 332), "11222333000262");

    private final Map<UUID, PosicaoHistoricaExposicao> posicoes;

    public HistoricoExposicaoCreditoSimulado() {
        var vinculoA = new VinculoAlocacao(DUPLICATA_A, SACADO_A);
        var vinculoB = new VinculoAlocacao(DUPLICATA_B, SACADO_B);
        var operacaoEsperadaA = Map.of(ALOCACAO_A, vinculoA, ALOCACAO_B, vinculoB);
        var operacaoEsperadaB = Map.of(ALOCACAO_A, vinculoB);
        var universoComDuasOperacoes = Map.of(OPERACAO_A, operacaoEsperadaA, OPERACAO_B, operacaoEsperadaB);

        var alocacaoA = new AlocacaoPrincipal(ALOCACAO_A, DUPLICATA_A, SACADO_A,
                new BigDecimal("40"), new BigDecimal("25"));
        var alocacaoB = new AlocacaoPrincipal(ALOCACAO_B, DUPLICATA_B, SACADO_B,
                new BigDecimal("60"), new BigDecimal("35"));
        var alocacaoDeB = new AlocacaoPrincipal(ALOCACAO_A, DUPLICATA_B, SACADO_B,
                new BigDecimal("20"), BigDecimal.ZERO);
        var operacaoA = new OperacaoRecebida(OPERACAO_A, new BigDecimal("100"), new BigDecimal("60"),
                List.of(alocacaoA, alocacaoB));
        var operacaoB = new OperacaoRecebida(OPERACAO_B, new BigDecimal("20"), BigDecimal.ZERO, List.of(alocacaoDeB));
        var operacaoComOmissao = new OperacaoRecebida(OPERACAO_A, new BigDecimal("100"), new BigDecimal("60"),
                List.of(alocacaoA));

        posicoes = Map.of(
                POSICAO_COMPLETA, posicao(POSICAO_COMPLETA, universoComDuasOperacoes, operacaoA, operacaoB),
                POSICAO_SEM_OPERACOES, posicao(POSICAO_SEM_OPERACOES, Map.of()),
                POSICAO_AMORTIZADA, posicao(POSICAO_AMORTIZADA, Map.of(OPERACAO_B, operacaoEsperadaB), operacaoB),
                POSICAO_OPERACAO_AUSENTE, posicao(POSICAO_OPERACAO_AUSENTE, universoComDuasOperacoes, operacaoA),
                POSICAO_ALOCACAO_AUSENTE, posicao(POSICAO_ALOCACAO_AUSENTE, universoComDuasOperacoes,
                        operacaoComOmissao, operacaoB),
                POSICAO_INCONSISTENTE, posicao(POSICAO_INCONSISTENTE, universoComDuasOperacoes,
                        operacaoA, operacaoB, operacaoA),
                POSICAO_COBERTURA_DESCONHECIDA, new PosicaoHistoricaExposicao(
                        referencia(POSICAO_COBERTURA_DESCONHECIDA), CompletudeDeclarada.COMPLETA,
                        Optional.empty(), List.of(operacaoA, operacaoB)));
    }

    public Optional<PosicaoHistoricaExposicao> buscar(UUID idPosicao) {
        return Optional.ofNullable(posicoes.get(Objects.requireNonNull(idPosicao, "Identificador da posição obrigatório")));
    }

    private static PosicaoHistoricaExposicao posicao(UUID id, Map<UUID, Map<UUID, VinculoAlocacao>> esperadas,
            OperacaoRecebida... operacoes) {
        var referencia = referencia(id);
        return new PosicaoHistoricaExposicao(referencia, CompletudeDeclarada.COMPLETA,
                Optional.of(new ManifestoCobertura(referencia, esperadas)), List.of(operacoes));
    }

    private static ReferenciaPosicao referencia(UUID id) {
        return new ReferenciaPosicao(new Escopo(id, "CARTEIRA_SIMULADA", REFERENCIA), "BANCO_DUP_SIMULADO", "1");
    }
}
