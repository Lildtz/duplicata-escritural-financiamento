package br.com.duplicataescritural.financiamento.elegibilidade.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.DuplicataConsultada;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MotorElegibilidadeTests {
    private static final LocalDate REFERENCIA = LocalDate.of(2030, 1, 10);
    private final MotorElegibilidade motor = new MotorElegibilidade();

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "100", "100.0", "100.000", "999999999999.99", "1E+2"})
    void consideraElegivelValorConsistenteComVencimentoAmanhaSemAlterarPrecisao(String valor) {
        var duplicata = duplicata(valor, REFERENCIA.plusDays(1));
        var avaliacao = motor.avaliar(duplicata, REFERENCIA);

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.ELEGIVEL);
        assertThat(avaliacao.motivos()).isEmpty();
        assertThat(avaliacao.duplicata()).isSameAs(duplicata);
        assertThat(avaliacao.duplicata().valorNominal()).isEqualTo(new BigDecimal(valor));
        assertThat(avaliacao.dataReferencia()).isEqualTo(REFERENCIA);
    }

    @ParameterizedTest
    @CsvSource({"-1,VENCIMENTO_ANTERIOR_A_REFERENCIA", "0,VENCIMENTO_NA_DATA_REFERENCIA"})
    void consideraInelegivelVencimentoOntemOuHojeComMotivoEspecifico(int dias, Motivo motivo) {
        var avaliacao = motor.avaliar(duplicata("100.00", REFERENCIA.plusDays(dias)), REFERENCIA);

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.INELEGIVEL);
        assertThat(avaliacao.motivos()).containsExactly(motivo);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.000", "-0.01", "-100"})
    void consideraIndeterminadoValorZeroOuNegativo(String valor) {
        var avaliacao = motor.avaliar(duplicata(valor, REFERENCIA.plusDays(1)), REFERENCIA);

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.INDETERMINADO);
        assertThat(avaliacao.motivos()).containsExactly(Motivo.VALOR_NOMINAL_NAO_POSITIVO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"100.001", "0.001", "100.0010"})
    void consideraIndeterminadaFracaoEfetivaDeCentavoSemArredondar(String valor) {
        var duplicata = duplicata(valor, REFERENCIA.plusDays(1));
        var avaliacao = motor.avaliar(duplicata, REFERENCIA);

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.INDETERMINADO);
        assertThat(avaliacao.motivos()).containsExactly(Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO);
        assertThat(duplicata.valorNominal()).isEqualTo(new BigDecimal(valor));
    }

    @ParameterizedTest
    @CsvSource({"-1,VENCIMENTO_ANTERIOR_A_REFERENCIA", "0,VENCIMENTO_NA_DATA_REFERENCIA"})
    void priorizaInconsistenciaMonetariaEPreservaTodosOsMotivosEmOrdem(int dias, Motivo motivoVencimento) {
        var avaliacao = motor.avaliar(duplicata("-100.001", REFERENCIA.plusDays(dias)), REFERENCIA);

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.INDETERMINADO);
        assertThat(avaliacao.motivos()).containsExactly(Motivo.VALOR_NOMINAL_NAO_POSITIVO,
                Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO, motivoVencimento);
    }

    @Test
    void reproduzResultadoSemInterferenciaEntreDuplicatas() {
        var duplicata = duplicata("100.001", REFERENCIA);
        var primeira = motor.avaliar(duplicata, REFERENCIA);
        assertThat(motor.avaliar(duplicata("100", REFERENCIA.plusDays(1)), REFERENCIA).resultado())
                .isEqualTo(Resultado.ELEGIVEL);

        assertThat(motor.avaliar(duplicata, REFERENCIA)).isEqualTo(primeira);
        assertThat(primeira.motivos()).containsExactly(Motivo.VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO,
                Motivo.VENCIMENTO_NA_DATA_REFERENCIA);
    }

    @Test
    void preservaMotivosImutaveisSemCompartilharListaMutavel() {
        var motivos = new ArrayList<>(List.of(Motivo.VENCIMENTO_NA_DATA_REFERENCIA));
        var avaliacao = new AvaliacaoElegibilidade(duplicata("100", REFERENCIA), REFERENCIA,
                Resultado.INELEGIVEL, motivos);
        motivos.clear();

        assertThat(avaliacao.motivos()).containsExactly(Motivo.VENCIMENTO_NA_DATA_REFERENCIA);
        assertThatThrownBy(() -> avaliacao.motivos().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejeitaDuplicataOuDataDeReferenciaAusentes() {
        assertThatThrownBy(() -> motor.avaliar(null, REFERENCIA)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> motor.avaliar(duplicata("100", REFERENCIA), null))
                .isInstanceOf(NullPointerException.class);
    }

    private static DuplicataConsultada duplicata(String valor, LocalDate vencimento) {
        return new DuplicataConsultada(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "DUP-1", "12ABC34501DE35", vencimento, new BigDecimal(valor),
                Instant.parse("2030-01-01T00:00:00Z"));
    }
}
