package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoConsultaRecebiveis.ConsultaDuplicatas;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;

public class ServicoElegibilidade {
    private static final ZoneId ZONA_COMERCIAL = ZoneId.of("America/Sao_Paulo");
    private final ServicoConsultaRecebiveis consultas;
    private final MotorElegibilidade motor;
    private final Clock relogio;

    public ServicoElegibilidade(ServicoConsultaRecebiveis consultas, MotorElegibilidade motor, Clock relogio) {
        this.consultas = Objects.requireNonNull(consultas);
        this.motor = Objects.requireNonNull(motor);
        this.relogio = Objects.requireNonNull(relogio);
    }

    public PaginaAvaliada avaliar(UUID idAutorizacao, int pagina, int tamanho) {
        var consulta = consultas.consultarDuplicatas(idAutorizacao, pagina, tamanho);
        Instant avaliadaEm = relogio.instant();
        LocalDate dataReferencia = avaliadaEm.atZone(ZONA_COMERCIAL).toLocalDate();
        var avaliacoes = consulta.resultado().itens().stream()
                .map(duplicata -> motor.avaliar(duplicata, dataReferencia)).toList();
        return new PaginaAvaliada(idAutorizacao, consulta, avaliadaEm, dataReferencia, avaliacoes);
    }

    public record PaginaAvaliada(UUID idAutorizacao, ConsultaDuplicatas consulta, Instant avaliadaEm,
            LocalDate dataReferencia, List<AvaliacaoElegibilidade> avaliacoes) {
        public PaginaAvaliada {
            avaliacoes = List.copyOf(avaliacoes);
        }
    }
}
