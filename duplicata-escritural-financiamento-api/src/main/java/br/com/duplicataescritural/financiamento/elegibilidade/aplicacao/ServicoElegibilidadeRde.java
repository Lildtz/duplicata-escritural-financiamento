package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;

import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Busca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.FotografiaConsultada;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade.AvaliacaoNominal;

public final class ServicoElegibilidadeRde {
    private static final ZoneId ZONA_COMERCIAL = ZoneId.of("America/Sao_Paulo");
    private final ServicoJornadaRde jornada;
    private final MotorElegibilidade motor;

    public ServicoElegibilidadeRde(ServicoJornadaRde jornada, MotorElegibilidade motor) {
        this.jornada = Objects.requireNonNull(jornada);
        this.motor = Objects.requireNonNull(motor);
    }

    public Busca<FotografiaAvaliada> avaliar(Recibo recibo, String cnpjSacador, String iud,
            LocalDate vencimento, Limites limites) {
        var busca = jornada.consultarFotografia(recibo, cnpjSacador, iud, vencimento, limites);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }

        var fotografia = busca.valor();
        var dataComercial = fotografia.carteira().fotografia().referenciaEm().atZone(ZONA_COMERCIAL).toLocalDate();
        var avaliacao = fotografia.duplicata().duplicatas().itens().stream().findFirst()
                .map(duplicata -> motor.avaliarNominal(duplicata.valorFace(), duplicata.unidade().vencimento(), dataComercial));
        return new Busca<>(busca.estado(), new FotografiaAvaliada(fotografia, avaliacao));
    }

    public record FotografiaAvaliada(FotografiaConsultada fotografia, Optional<AvaliacaoNominal> avaliacaoNominal) { }
}
