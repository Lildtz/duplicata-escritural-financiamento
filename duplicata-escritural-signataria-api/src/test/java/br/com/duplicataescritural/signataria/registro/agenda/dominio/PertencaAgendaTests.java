package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PertencaAgendaTests {
    private static final Instant REFERENCIA = Instant.parse("2026-11-12T09:00:00.123456Z");
    private static final Instant ESCRITURADA = REFERENCIA.minusSeconds(20);
    private static final Fonte FONTE = new Fonte("catalogo", "1", "SIGNATARIA_LOCAL");
    private static final ReferenciaDuplicata ESPERADA = new ReferenciaDuplicata(FONTE.origemEscrituracao(),
            UUID.randomUUID(), UUID.randomUUID(), new Cnpj("11222333000181"));

    @ParameterizedTest
    @CsvSource({
        "ATIVA,EM_ABERTO,SEM_COMPROMETIMENTO,SEM_BLOQUEIO,SEM_BLOQUEIO,PERTENCE",
        "ATIVA,PARCIALMENTE_LIQUIDADA,SEM_COMPROMETIMENTO,SEM_BLOQUEIO,SEM_BLOQUEIO,PERTENCE",
        "ATIVA,EM_ABERTO,COMPROMETIDA,SEM_BLOQUEIO,SEM_BLOQUEIO,PERTENCE",
        "ATIVA,EM_ABERTO,SEM_COMPROMETIMENTO,CONFIRMADO,SEM_BLOQUEIO,PERTENCE",
        "ATIVA,EM_ABERTO,SEM_COMPROMETIMENTO,SEM_BLOQUEIO,CONFIRMADO,PERTENCE",
        "ATIVA,EM_ABERTO,DESCONHECIDO,SEM_BLOQUEIO,SEM_BLOQUEIO,PERTENCE",
        "ATIVA,EM_ABERTO,SEM_COMPROMETIMENTO,DESCONHECIDO,DESCONHECIDO,PERTENCE",
        "CANCELADA,DESCONHECIDA,DESCONHECIDO,DESCONHECIDO,DESCONHECIDO,NAO_PERTENCE",
        "DESCONHECIDA,LIQUIDADA,DESCONHECIDO,DESCONHECIDO,DESCONHECIDO,NAO_PERTENCE",
        "DESCONHECIDA,EM_ABERTO,SEM_COMPROMETIMENTO,SEM_BLOQUEIO,SEM_BLOQUEIO,INDETERMINADA",
        "ATIVA,DESCONHECIDA,SEM_COMPROMETIMENTO,SEM_BLOQUEIO,SEM_BLOQUEIO,INDETERMINADA",
        "CANCELADA,EM_ABERTO,COMPROMETIDA,SEM_BLOQUEIO,SEM_BLOQUEIO,INDETERMINADA",
        "ATIVA,LIQUIDADA,COMPROMETIDA,SEM_BLOQUEIO,SEM_BLOQUEIO,INDETERMINADA"
    })
    void classificaFatos(SituacaoDuplicata situacao, SituacaoPagamento pagamento, Comprometimento comprometimento,
            Bloqueio sacador, Bloqueio judicial, PertencaAgenda resultado) {
        var evidencia = new EvidenciaDisponibilidade(ESPERADA, FONTE, REFERENCIA, REFERENCIA.plusSeconds(1),
                situacao, pagamento, comprometimento, sacador, judicial);
        assertThat(PertencaAgenda.avaliar(ESPERADA, FONTE, ESCRITURADA, REFERENCIA, Optional.of(evidencia))).isEqualTo(resultado);
    }

    @Test
    void evidenciaAusenteNaoDemonstraExclusao() {
        assertThat(PertencaAgenda.avaliar(ESPERADA, FONTE, ESCRITURADA, REFERENCIA, Optional.empty()))
                .isEqualTo(PertencaAgenda.EVIDENCIA_AUSENTE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORIGEM", "PROVENIENCIA", "DUPLICATA", "SACADOR", "CNPJ", "ANTERIOR", "POSTERIOR", "EXPIRADA", "PRECISAO"})
    void validaEvidenciaAntesDeAdmitirExclusao(String caso) {
        var origem = caso.equals("ORIGEM") ? "OUTRA" : ESPERADA.origemEscrituracao();
        var identidade = new ReferenciaDuplicata(origem, caso.equals("DUPLICATA") ? UUID.randomUUID() : ESPERADA.duplicataId(),
                caso.equals("SACADOR") ? UUID.randomUUID() : ESPERADA.sacadorId(),
                caso.equals("CNPJ") ? new Cnpj("11222333000262") : ESPERADA.cnpjSacador());
        var fonte = new Fonte(FONTE.origem(), caso.equals("PROVENIENCIA") ? "2" : FONTE.versao(), origem);
        var fato = switch (caso) {
            case "ANTERIOR" -> ESCRITURADA.minusNanos(1_000);
            case "POSTERIOR" -> REFERENCIA.plusNanos(1_000);
            default -> ESCRITURADA;
        };
        var validade = switch (caso) {
            case "EXPIRADA" -> REFERENCIA;
            case "PRECISAO" -> REFERENCIA.plusNanos(1);
            default -> REFERENCIA.plusSeconds(1);
        };
        var evidencia = new EvidenciaDisponibilidade(identidade, fonte, fato, validade, SituacaoDuplicata.CANCELADA,
                SituacaoPagamento.LIQUIDADA, Comprometimento.SEM_COMPROMETIMENTO, Bloqueio.SEM_BLOQUEIO, Bloqueio.SEM_BLOQUEIO);
        assertThat(PertencaAgenda.avaliar(ESPERADA, FONTE, ESCRITURADA, REFERENCIA, Optional.of(evidencia)))
                .isEqualTo(PertencaAgenda.EVIDENCIA_INVALIDA);
    }
}
