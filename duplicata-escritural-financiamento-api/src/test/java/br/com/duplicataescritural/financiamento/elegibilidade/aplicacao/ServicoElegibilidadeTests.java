package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis.ConsultaDuplicatas;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.PaginaDuplicatas;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ServicoElegibilidadeTests {
    private static final UUID AUTORIZACAO = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant AVALIADA_EM = Instant.parse("2030-01-11T02:59:59Z");
    private static final LocalDate REFERENCIA = LocalDate.of(2030, 1, 10);
    private final ServicoConsultaRecebiveis consultas = mock(ServicoConsultaRecebiveis.class);
    private final MotorElegibilidade motor = spy(new MotorElegibilidade());
    private final Clock relogio = mock(Clock.class);
    private final ServicoElegibilidade servico = new ServicoElegibilidade(consultas, motor, relogio);

    @Test
    void avaliaSomenteUmaPaginaEmOrdemComInstanteUnicoEPreservaConsultaOriginal() {
        var duplicatas = List.of(duplicata(3, "100.0", REFERENCIA.plusDays(1)),
                duplicata(1, "100.00", REFERENCIA), duplicata(2, "100.001", REFERENCIA.minusDays(1)));
        var pagina = new PaginaDuplicatas("12ABC34501DE35", PaginaDuplicatas.Escopo.LOCAL_SIMULADO,
                duplicatas, 2, 3, true);
        var consulta = new ConsultaDuplicatas(AVALIADA_EM.minusSeconds(10), pagina);
        when(consultas.consultarDuplicatas(AUTORIZACAO, 2, 3)).thenReturn(consulta);
        when(relogio.instant()).thenReturn(AVALIADA_EM, AVALIADA_EM.plusSeconds(1));

        var resultado = servico.avaliar(AUTORIZACAO, 2, 3);

        assertThat(resultado.idAutorizacao()).isEqualTo(AUTORIZACAO);
        assertThat(resultado.consulta()).isSameAs(consulta);
        assertThat(resultado.avaliadaEm()).isEqualTo(AVALIADA_EM);
        assertThat(resultado.dataReferencia()).isEqualTo(REFERENCIA);
        assertThat(resultado.avaliacoes()).extracting(AvaliacaoElegibilidade::duplicata)
                .containsExactlyElementsOf(duplicatas);
        assertThat(resultado.avaliacoes()).extracting(AvaliacaoElegibilidade::resultado)
                .containsExactly(Resultado.ELEGIVEL, Resultado.INELEGIVEL, Resultado.INDETERMINADO);
        assertThat(resultado.avaliacoes()).extracting(AvaliacaoElegibilidade::dataReferencia)
                .containsOnly(REFERENCIA);
        assertThatThrownBy(() -> resultado.avaliacoes().clear()).isInstanceOf(UnsupportedOperationException.class);
        verify(consultas).consultarDuplicatas(AUTORIZACAO, 2, 3);
        verify(relogio).instant();
        var ordem = inOrder(motor);
        for (var duplicata : duplicatas) {
            ordem.verify(motor).avaliar(duplicata, REFERENCIA);
        }
        verifyNoMoreInteractions(consultas, relogio, motor);
    }

    @ParameterizedTest
    @CsvSource({"2030-01-11T02:59:59Z,2030-01-10,ELEGIVEL", "2030-01-11T03:00:00Z,2030-01-11,INELEGIVEL"})
    void determinaDataComercialEmSaoPauloPeloInstanteDeAvaliacao(String instante, LocalDate data, Resultado esperado) {
        var duplicata = duplicata(1, "100.00", LocalDate.of(2030, 1, 11));
        var pagina = new PaginaDuplicatas("12ABC34501DE35", PaginaDuplicatas.Escopo.LOCAL_SIMULADO,
                List.of(duplicata), 0, 50, false);
        var consulta = new ConsultaDuplicatas(Instant.parse("2030-01-10T02:00:00Z"), pagina);
        when(consultas.consultarDuplicatas(AUTORIZACAO, 0, 50)).thenReturn(consulta);
        when(relogio.instant()).thenReturn(Instant.parse(instante));

        var resultado = servico.avaliar(AUTORIZACAO, 0, 50);

        assertThat(resultado.avaliadaEm()).isEqualTo(Instant.parse(instante));
        assertThat(resultado.dataReferencia()).isEqualTo(data);
        assertThat(resultado.avaliacoes().getFirst().resultado()).isEqualTo(esperado);
        verify(relogio).instant();
        verifyNoMoreInteractions(relogio);
    }

    @Test
    void preservaPaginaVaziaAutorizadaSemAcionarMotor() {
        var pagina = new PaginaDuplicatas("12ABC34501DE35", PaginaDuplicatas.Escopo.LOCAL_SIMULADO,
                List.of(), 5, 50, false);
        var consulta = new ConsultaDuplicatas(AVALIADA_EM.minusSeconds(1), pagina);
        when(consultas.consultarDuplicatas(AUTORIZACAO, 5, 50)).thenReturn(consulta);
        when(relogio.instant()).thenReturn(AVALIADA_EM);

        var resultado = servico.avaliar(AUTORIZACAO, 5, 50);

        assertThat(resultado.consulta()).isSameAs(consulta);
        assertThat(resultado.avaliacoes()).isEmpty();
        assertThat(resultado.avaliadaEm()).isEqualTo(AVALIADA_EM);
        assertThat(resultado.dataReferencia()).isEqualTo(REFERENCIA);
        verify(consultas).consultarDuplicatas(AUTORIZACAO, 5, 50);
        verify(relogio).instant();
        verifyNoMoreInteractions(consultas, relogio);
        verifyNoInteractions(motor);
    }

    @ParameterizedTest
    @EnumSource(FalhaRegistradora.Motivo.class)
    void propagaFalhaDaConsultaSemAvaliarOuExecutarRetry(FalhaRegistradora.Motivo motivo) {
        var falha = new FalhaRegistradora(motivo);
        when(consultas.consultarDuplicatas(AUTORIZACAO, 1, 50)).thenThrow(falha);

        assertThatThrownBy(() -> servico.avaliar(AUTORIZACAO, 1, 50)).isSameAs(falha);

        verify(consultas).consultarDuplicatas(AUTORIZACAO, 1, 50);
        verifyNoMoreInteractions(consultas);
        verifyNoInteractions(motor, relogio);
    }

    private static DuplicataConsultada duplicata(int id, String valor, LocalDate vencimento) {
        return new DuplicataConsultada(new UUID(0, id), "DUP-" + id, "11222333000181", vencimento,
                new BigDecimal(valor), Instant.parse("2030-01-01T00:00:00Z"));
    }
}
