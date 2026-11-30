package br.com.duplicataescritural.financiamento.concentracao.integracao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Calculada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ImpedimentoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.Indeterminada;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.MotivoDuplicata;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.AnaliseConcentracaoPosicao.ReferenciaPosicao;
import br.com.duplicataescritural.financiamento.concentracao.aplicacao.ServicoAnaliseConcentracao;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.EscopoConcentracao;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.ChaveAgenda;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.PosicaoHistoricaAgendas.UniversoAgendas;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Estado;
import br.com.duplicataescritural.financiamento.historicoagendas.dominio.ValidadorPosicaoHistorica.Motivo;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_CALCULAVEL;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_COMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCOMPLETA;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_INCONSISTENTE;
import static br.com.duplicataescritural.financiamento.historicoagendas.infraestrutura.HistoricoAgendasSimulado.POSICAO_VAZIA;
import static org.assertj.core.api.Assertions.assertThat;

class FluxoAnaliseConcentracaoVerticalTests {
    private static ConfigurableApplicationContext contexto;
    private static ServicoAnaliseConcentracao servico;

    @BeforeAll
    static void iniciarBancoDup() {
        String credencialDeTeste = UUID.randomUUID().toString() + UUID.randomUUID();
        contexto = iniciar("local", Map.of("financiamento.signataria.token", credencialDeTeste,
                "financiamento.signataria.url-base", "http://127.0.0.1:1"));
        servico = contexto.getBean(ServicoAnaliseConcentracao.class);
    }

    @AfterAll
    static void encerrarBancoDup() {
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void calculaPeloHistoricoRealDoSimuladorComExclusoesDataComercialEUniverso() {
        var analise = servico.analisar(POSICAO_CALCULAVEL).orElseThrow();

        assertThat(analise).isInstanceOfSatisfying(Calculada.class, calculada -> {
            var referencia = Instant.parse("2030-01-14T02:30:00Z");
            var agendaA = new ChaveAgenda("cliente-a", "agenda-a", "11222333000181");
            var agendaB = new ChaveAgenda("cliente-b", "agenda-b", "11222333000262");
            var universo = new UniversoAgendas(Set.of("cliente-a", "cliente-b"), Set.of(),
                    Map.of(agendaA, 4, agendaB, 4));

            assertThat(calculada.referencia()).isEqualTo(
                    new ReferenciaPosicao(POSICAO_CALCULAVEL, "SIGNATARIA_SIMULADA", universo, referencia));
            assertThat(calculada.dataComercial()).isEqualTo(LocalDate.of(2030, 1, 13));
            assertThat(calculada.concentracao().escopo()).isEqualTo(new EscopoConcentracao(
                    POSICAO_CALCULAVEL, "SIGNATARIA_SIMULADA/" + POSICAO_CALCULAVEL, referencia));
            assertThat(calculada.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("300.00"));
            assertThat(calculada.concentracao().grupos()).containsExactly(
                    new ConcentracaoSacado("12ABC34501DE35", new BigDecimal("200.00"), 2, new BigDecimal("66.67")),
                    new ConcentracaoSacado("00990011000166", new BigDecimal("100.00"), 1, new BigDecimal("33.33")));
        });

        // A outra posição tem duplicatas que reaparecem na calculável.
        assertThat(servico.analisar(POSICAO_COMPLETA)).get().isInstanceOf(Indeterminada.class);
        assertThat(servico.analisar(POSICAO_CALCULAVEL)).contains(analise);
    }

    @Test
    void calculaTotalZeroQuandoAPosicaoValidaNaoTemCandidatas() {
        assertThat(servico.analisar(POSICAO_VAZIA).orElseThrow()).isInstanceOfSatisfying(Calculada.class, calculada -> {
            assertThat(calculada.concentracao().totalNominalConsiderado()).isEqualTo(new BigDecimal("0.00"));
            assertThat(calculada.concentracao().grupos()).isEmpty();
        });
    }

    @Test
    void bloqueiaResultadosFinanceirosDaPosicaoIncompleta() {
        assertPosicaoIndeterminada(POSICAO_INCOMPLETA, Estado.INCOMPLETA, Motivo.AGENDA_ESPERADA_AUSENTE);
    }

    @Test
    void bloqueiaResultadosFinanceirosDaPosicaoInconsistenteComDuplicataRepetida() {
        assertPosicaoIndeterminada(POSICAO_INCONSISTENTE, Estado.INCONSISTENTE,
                Motivo.QUANTIDADE_EXCEDENTE, Motivo.DUPLICATA_REPETIDA);
    }

    @Test
    void bloqueiaResultadosFinanceirosSePossivelCandidataTemSituacoesDesconhecidas() {
        assertThat(servico.analisar(POSICAO_COMPLETA).orElseThrow())
                .isInstanceOfSatisfying(Indeterminada.class, indeterminada -> {
                    assertThat(indeterminada.estadoPosicao()).isEqualTo(Estado.VALIDA);
                    assertThat(indeterminada.motivosPosicao()).isEmpty();
                    assertThat(indeterminada.impedimentos()).containsExactly(new ImpedimentoDuplicata(new UUID(0, 8),
                            List.of(MotivoDuplicata.REGISTRO_DESCONHECIDO, MotivoDuplicata.PAGAMENTO_DESCONHECIDO,
                                    MotivoDuplicata.COMPROMETIMENTO_DESCONHECIDO), List.of()));
                });
    }

    @Test
    void naoDisponibilizaServicoForaDoPerfilLocal() {
        try (var semPerfilLocal = iniciar("teste-sem-integracao", Map.of())) {
            assertThat(semPerfilLocal.getBeansOfType(ServicoAnaliseConcentracao.class)).isEmpty();
        }
    }

    private static void assertPosicaoIndeterminada(UUID id, Estado estado, Motivo... motivos) {
        assertThat(servico.analisar(id).orElseThrow()).isInstanceOfSatisfying(Indeterminada.class, indeterminada -> {
            assertThat(indeterminada.referencia().idPosicao()).isEqualTo(id);
            assertThat(indeterminada.estadoPosicao()).isEqualTo(estado);
            assertThat(indeterminada.motivosPosicao()).containsExactly(motivos);
            assertThat(indeterminada.impedimentos()).isEmpty();
        });
    }

    private static ConfigurableApplicationContext iniciar(String perfil, Map<String, Object> propriedades) {
        return new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE).profiles(perfil)
                .initializers(ctx -> ctx.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("vertical-concentracao", propriedades)))
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR",
                        "management.tracing.sampling.probability=0.0")
                .run();
    }
}
