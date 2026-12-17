package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Busca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.FotografiaConsultada;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServicoElegibilidadeRdeTests {
    private static final Recibo RECIBO = new Recibo("processamento");
    private static final String SACADOR = "12ABC34501DE35";
    private static final String IUD = "00000000000000000001";
    private static final LocalDate VENCIMENTO = LocalDate.of(2030, 1, 11);
    private static final Instant CONSULTADA_EM = Instant.parse("2030-02-01T10:00:00Z");
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(3), Duration.ofMillis(10), 6, 20);
    private static final Medida ZERO = new Medida(EstadoMedida.COMPROVADO, new BigDecimal("0.00"));
    private static final Medida DESCONHECIDA = new Medida(EstadoMedida.DESCONHECIDO, null);
    private static final Medida CONTRADITORIA = new Medida(EstadoMedida.CONTRADITORIO, null);
    private static final MedidasFinanceiras MEDIDAS = new MedidasFinanceiras(DESCONHECIDA, ZERO, CONTRADITORIA, DESCONHECIDA);

    private final ServicoJornadaRde jornada = mock(ServicoJornadaRde.class);
    private final ServicoElegibilidadeRde servico = new ServicoElegibilidadeRde(jornada, new MotorElegibilidade());

    @ParameterizedTest
    @CsvSource({"2030-01-11T02:59:59Z,2030-01-10,ELEGIVEL", "2030-01-11T03:00:00Z,2030-01-11,INELEGIVEL"})
    void usaDataComercialDaFotografiaEPreservaEvidencias(String referencia, LocalDate dataComercial, Resultado esperado) {
        var duplicata = duplicata("100.01");
        var fotografia = fotografia(Instant.parse(referencia), List.of(duplicata));
        when(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES))
                .thenReturn(new Busca<>(EstadoBusca.ENCONTRADO, fotografia));

        var resultado = servico.avaliar(RECIBO, SACADOR, IUD, null, LIMITES);

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor().fotografia()).isSameAs(fotografia);
        var avaliacao = resultado.valor().avaliacaoNominal().orElseThrow();
        assertThat(avaliacao.dataReferencia()).isEqualTo(dataComercial);
        assertThat(avaliacao.resultado()).isEqualTo(esperado);
        assertThat(avaliacao.motivos()).containsExactlyElementsOf(
                esperado == Resultado.INELEGIVEL ? List.of(VENCIMENTO_NA_DATA_REFERENCIA) : List.of());
    }

    @Test
    void preservaPrecedenciaDeNominalInvalidoSobreVencimentoNaData() {
        var fotografia = fotografia(Instant.parse("2030-01-11T03:00:00Z"), List.of(duplicata("0.00")));
        when(jornada.consultarFotografia(RECIBO, SACADOR, IUD, VENCIMENTO, LIMITES))
                .thenReturn(new Busca<>(EstadoBusca.ENCONTRADO, fotografia));

        var avaliacao = servico.avaliar(RECIBO, SACADOR, IUD, VENCIMENTO, LIMITES)
                .valor().avaliacaoNominal().orElseThrow();

        assertThat(avaliacao.resultado()).isEqualTo(Resultado.INDETERMINADO);
        assertThat(avaliacao.motivos()).containsExactly(VALOR_NOMINAL_NAO_POSITIVO, VENCIMENTO_NA_DATA_REFERENCIA);
    }

    @Test
    void conservaFotografiaAutorizadaComBuscaVaziaSemAvaliacao() {
        var fotografia = fotografia(Instant.parse("2030-01-11T03:00:00Z"), List.of());
        when(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES))
                .thenReturn(new Busca<>(EstadoBusca.ENCONTRADO, fotografia));

        var resultado = servico.avaliar(RECIBO, SACADOR, IUD, null, LIMITES);

        assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(resultado.valor().fotografia()).isSameAs(fotografia);
        assertThat(resultado.valor().avaliacaoNominal()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = EstadoBusca.class, names = "ENCONTRADO", mode = EnumSource.Mode.EXCLUDE)
    void preservaEstadoDaBuscaSemFotografiaOuAvaliacao(EstadoBusca estado) {
        when(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES))
                .thenReturn(new Busca<>(estado, null));

        assertThat(servico.avaliar(RECIBO, SACADOR, IUD, null, LIMITES)).isEqualTo(new Busca<>(estado, null));
    }

    @ParameterizedTest
    @EnumSource(FalhaRegistradora.Motivo.class)
    void propagaFalhaTipadaSemRepetirJornada(FalhaRegistradora.Motivo motivo) {
        var falha = new FalhaRegistradora(motivo);
        when(jornada.consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES)).thenThrow(falha);

        assertThatThrownBy(() -> servico.avaliar(RECIBO, SACADOR, IUD, null, LIMITES)).isSameAs(falha);
        verify(jornada).consultarFotografia(RECIBO, SACADOR, IUD, null, LIMITES);
        verifyNoMoreInteractions(jornada);
    }

    private static Duplicata duplicata(String valorFace) {
        var unidade = new Unidade(VENCIMENTO, 2, new BigDecimal("300.03"), MEDIDAS);
        return new Duplicata(IUD, "11222333000181", new BigDecimal(valorFace), unidade, MEDIDAS);
    }

    private static FotografiaConsultada fotografia(Instant referencia, List<Duplicata> itens) {
        var fotografia = new Fotografia(referencia, CONSULTADA_EM, VersaoFotografia.VERSIONADA);
        var resumo = new ResumoCarteira("agenda", "carteira", SACADOR, 2, 1, new BigDecimal("300.03"), MEDIDAS, fotografia);
        var pagina = new Pagina<>(itens, new Paginacao(1, 20), itens.size(), itens.size(), CONSULTADA_EM.plusSeconds(1));
        var fotografiaBusca = new Fotografia(referencia, pagina.consultadaEm(), VersaoFotografia.VERSIONADA);
        return new FotografiaConsultada(resumo, new BuscaDuplicata(pagina, fotografiaBusca));
    }
}
