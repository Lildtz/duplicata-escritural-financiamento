package br.com.duplicataescritural.signataria.registro.disponibilidade.dominio;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Motivo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Resultado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio.CONFIRMADO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio.SEM_BLOQUEIO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento.*;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.ATIVA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.CANCELADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.LIQUIDADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.PARCIALMENTE_LIQUIDADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Motivo.*;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Resultado.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class MotorDisponibilidadeTests {
    private static final String ORIGEM = "ESCRITURACAO_LOCAL";
    private static final UUID DUPLICATA_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SACADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID OUTRO_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Cnpj MATRIZ = new Cnpj("11222333000181");
    private static final ReferenciaDuplicata DUPLICATA = new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, SACADOR_ID, MATRIZ);
    private static final Fonte FONTE = new Fonte("CATALOGO_SIMULADO", "2", ORIGEM);
    private static final Instant ESCRITURADA_EM = Instant.parse("2030-01-10T00:00:00Z");
    private static final Instant REFERENCIA = ESCRITURADA_EM.plusSeconds(60);
    private static final Instant LIMITE = REFERENCIA.plusSeconds(60);

    private final MotorDisponibilidade motor = new MotorDisponibilidade();

    @ParameterizedTest
    @MethodSource("dimensoes")
    void classificaEmOrdemDePrecedencia(SituacaoDuplicata situacao, SituacaoPagamento pagamento,
            Comprometimento comprometimento, Resultado esperado, List<Motivo> motivos) {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                situacao, pagamento, comprometimento, SEM_BLOQUEIO, SEM_BLOQUEIO);

        var avaliacao = motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.of(evidencia));

        assertThat(avaliacao.resultado()).isEqualTo(esperado);
        assertThat(avaliacao.motivos()).containsExactlyElementsOf(motivos);
    }

    static Stream<Arguments> dimensoes() {
        return Stream.of(
                arguments(ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, LIVRE, List.of()),
                arguments(CANCELADA, EM_ABERTO, SEM_COMPROMETIMENTO, INDISPONIVEL, List.of(DUPLICATA_CANCELADA)),
                arguments(ATIVA, LIQUIDADA, SEM_COMPROMETIMENTO, INDISPONIVEL, List.of(PAGAMENTO_LIQUIDADO)),
                arguments(ATIVA, PARCIALMENTE_LIQUIDADA, SEM_COMPROMETIMENTO, INDISPONIVEL,
                        List.of(PAGAMENTO_PARCIALMENTE_LIQUIDADO)),
                arguments(ATIVA, EM_ABERTO, COMPROMETIDA, INDISPONIVEL, List.of(DUPLICATA_COMPROMETIDA)),
                arguments(SituacaoDuplicata.DESCONHECIDA, EM_ABERTO, SEM_COMPROMETIMENTO, INDETERMINADA,
                        List.of(SITUACAO_DESCONHECIDA)),
                arguments(ATIVA, SituacaoPagamento.DESCONHECIDA, SEM_COMPROMETIMENTO, INDETERMINADA,
                        List.of(PAGAMENTO_DESCONHECIDO)),
                arguments(ATIVA, EM_ABERTO, DESCONHECIDO, INDETERMINADA, List.of(COMPROMETIMENTO_DESCONHECIDO)),
                arguments(SituacaoDuplicata.DESCONHECIDA, SituacaoPagamento.DESCONHECIDA, DESCONHECIDO,
                        INDETERMINADA, List.of(SITUACAO_DESCONHECIDA, PAGAMENTO_DESCONHECIDO, COMPROMETIMENTO_DESCONHECIDO)),
                arguments(CANCELADA, SituacaoPagamento.DESCONHECIDA, DESCONHECIDO, INDISPONIVEL,
                        List.of(DUPLICATA_CANCELADA)),
                arguments(SituacaoDuplicata.DESCONHECIDA, LIQUIDADA, DESCONHECIDO, INDISPONIVEL,
                        List.of(PAGAMENTO_LIQUIDADO)),
                arguments(SituacaoDuplicata.DESCONHECIDA, PARCIALMENTE_LIQUIDADA, COMPROMETIDA, INDISPONIVEL,
                        List.of(PAGAMENTO_PARCIALMENTE_LIQUIDADO, DUPLICATA_COMPROMETIDA)),
                arguments(CANCELADA, SituacaoPagamento.DESCONHECIDA, COMPROMETIDA, INDETERMINADA,
                        List.of(DADOS_CONTRADITORIOS)),
                arguments(SituacaoDuplicata.DESCONHECIDA, LIQUIDADA, COMPROMETIDA, INDETERMINADA,
                        List.of(DADOS_CONTRADITORIOS)),
                arguments(CANCELADA, LIQUIDADA, SEM_COMPROMETIMENTO, INDISPONIVEL,
                        List.of(DUPLICATA_CANCELADA, PAGAMENTO_LIQUIDADO)));
    }

    @ParameterizedTest
    @MethodSource("bloqueios")
    void classificaBloqueiosComMotivosNaOrdemDeterministica(Bloqueio sacador, Bloqueio judicial,
            Comprometimento comprometimento, Resultado esperado, List<Motivo> motivos) {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                ATIVA, EM_ABERTO, comprometimento, sacador, judicial);

        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(esperado, motivos));
    }

    static Stream<Arguments> bloqueios() {
        return Stream.of(
                arguments(CONFIRMADO, SEM_BLOQUEIO, SEM_COMPROMETIMENTO, INDISPONIVEL, List.of(BLOQUEIO_PELO_SACADOR)),
                arguments(SEM_BLOQUEIO, CONFIRMADO, SEM_COMPROMETIMENTO, INDISPONIVEL,
                        List.of(BLOQUEIO_POR_CONSTRICAO_JUDICIAL)),
                arguments(CONFIRMADO, CONFIRMADO, SEM_COMPROMETIMENTO, INDISPONIVEL,
                        List.of(BLOQUEIO_PELO_SACADOR, BLOQUEIO_POR_CONSTRICAO_JUDICIAL)),
                arguments(Bloqueio.DESCONHECIDO, SEM_BLOQUEIO, SEM_COMPROMETIMENTO, INDETERMINADA,
                        List.of(BLOQUEIO_SACADOR_DESCONHECIDO)),
                arguments(SEM_BLOQUEIO, Bloqueio.DESCONHECIDO, SEM_COMPROMETIMENTO, INDETERMINADA,
                        List.of(BLOQUEIO_JUDICIAL_DESCONHECIDO)),
                arguments(Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO, SEM_COMPROMETIMENTO, INDETERMINADA,
                        List.of(BLOQUEIO_SACADOR_DESCONHECIDO, BLOQUEIO_JUDICIAL_DESCONHECIDO)),
                arguments(CONFIRMADO, Bloqueio.DESCONHECIDO, DESCONHECIDO, INDISPONIVEL, List.of(BLOQUEIO_PELO_SACADOR)),
                arguments(Bloqueio.DESCONHECIDO, CONFIRMADO, DESCONHECIDO, INDISPONIVEL,
                        List.of(BLOQUEIO_POR_CONSTRICAO_JUDICIAL)),
                arguments(Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO, COMPROMETIDA, INDISPONIVEL,
                        List.of(DUPLICATA_COMPROMETIDA)));
    }

    @Test
    void contradicaoPrevaleceSobreAmbosOsBloqueiosConfirmados() {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                CANCELADA, EM_ABERTO, COMPROMETIDA, CONFIRMADO, CONFIRMADO);

        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(DADOS_CONTRADITORIOS)));
    }

    @Test
    void expiracaoPrevaleceSobreAmbosOsBloqueiosConfirmados() {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, CONFIRMADO, CONFIRMADO);

        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, LIMITE, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(EVIDENCIA_EXPIRADA)));
    }

    @Test
    void ausenciaDeEvidenciaIndeterminaDisponibilidade() {
        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.empty()))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(EVIDENCIA_AUSENTE)));
    }

    @ParameterizedTest
    @MethodSource("identidades")
    void exigeIdentidadeCompletaMesmoComBloqueioDeclarado(ReferenciaDuplicata referencia, Motivo motivo) {
        var evidencia = new EvidenciaDisponibilidade(referencia, FONTE, REFERENCIA, LIMITE,
                CANCELADA, EM_ABERTO, SEM_COMPROMETIMENTO, SEM_BLOQUEIO, SEM_BLOQUEIO);

        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(motivo)));
    }

    static Stream<Arguments> identidades() {
        return Stream.of(
                arguments(new ReferenciaDuplicata("OUTRA_ESCRITURACAO", DUPLICATA_ID, SACADOR_ID, MATRIZ), ORIGEM_INCOMPATIVEL),
                arguments(new ReferenciaDuplicata(ORIGEM, OUTRO_ID, SACADOR_ID, MATRIZ), IDENTIDADE_DIVERGENTE),
                arguments(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, OUTRO_ID, MATRIZ), IDENTIDADE_DIVERGENTE),
                arguments(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, SACADOR_ID, new Cnpj("12ABC34501DE35")),
                        IDENTIDADE_DIVERGENTE),
                arguments(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, SACADOR_ID, new Cnpj("11222333000262")),
                        IDENTIDADE_DIVERGENTE));
    }

    @Test
    void rejeitaFonteQueDeclaraOutraOrigemDeEscrituracao() {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, new Fonte("CATALOGO_SIMULADO", "2", "OUTRA_ESCRITURACAO"),
                REFERENCIA, LIMITE, ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, SEM_BLOQUEIO, SEM_BLOQUEIO);

        assertThat(motor.avaliar(DUPLICATA, ESCRITURADA_EM, REFERENCIA, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(ORIGEM_INCOMPATIVEL)));
    }

    @ParameterizedTest
    @MethodSource("instantesInvalidos")
    void invalidaEvidenciaAntesDeClassificarBloqueio(Instant escrituradaEm, Instant avaliadaEm, Motivo motivo) {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                ATIVA, PARCIALMENTE_LIQUIDADA, SEM_COMPROMETIMENTO, SEM_BLOQUEIO, SEM_BLOQUEIO);

        assertThat(motor.avaliar(DUPLICATA, escrituradaEm, avaliadaEm, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(motivo)));
    }

    static Stream<Arguments> instantesInvalidos() {
        return Stream.of(
                arguments(REFERENCIA.plusNanos(1), REFERENCIA.plusSeconds(1), REFERENCIA_ANTERIOR_A_ESCRITURACAO),
                arguments(ESCRITURADA_EM, REFERENCIA.minusNanos(1), REFERENCIA_POSTERIOR_A_AVALIACAO),
                arguments(ESCRITURADA_EM, LIMITE, EVIDENCIA_EXPIRADA),
                arguments(ESCRITURADA_EM, LIMITE.plusSeconds(1), EVIDENCIA_EXPIRADA));
    }

    @ParameterizedTest
    @MethodSource("limitesInclusivos")
    void aceitaIgualdadeComEscrituracaoEJanelaAteImediatamenteAntesDoFim(Instant avaliadaEm) {
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, FONTE, REFERENCIA, LIMITE,
                ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, SEM_BLOQUEIO, SEM_BLOQUEIO);

        assertThat(motor.avaliar(DUPLICATA, REFERENCIA, avaliadaEm, Optional.of(evidencia)))
                .isEqualTo(new MotorDisponibilidade.Avaliacao(LIVRE, List.of()));
    }

    static Stream<Instant> limitesInclusivos() {
        return Stream.of(REFERENCIA, LIMITE.minusNanos(1));
    }
}
