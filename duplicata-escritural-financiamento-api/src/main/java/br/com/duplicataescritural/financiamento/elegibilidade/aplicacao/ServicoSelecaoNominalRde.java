package br.com.duplicataescritural.financiamento.elegibilidade.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.DuplicataNominalPorIud;
import br.com.duplicataescritural.financiamento.concentracao.dominio.AnalisadorConcentracaoSacado.ResumoConcentracaoNominal;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Busca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.ConsultaIud;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoBusca;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.FotografiaConsultadaPorIuds;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.Limites;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.VersaoFotografia;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Motivo;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.MotorElegibilidade;

public final class ServicoSelecaoNominalRde {
    private static final ZoneId ZONA_COMERCIAL = ZoneId.of("America/Sao_Paulo");
    private static final Comparator<Selecionada> ORDEM_SELECAO =
            Comparator.comparing(Selecionada::vencimento).thenComparing(Selecionada::iud);

    private final ServicoJornadaRde jornada;
    private final MotorElegibilidade elegibilidade;
    private final AnalisadorConcentracaoSacado concentracao;

    public ServicoSelecaoNominalRde(ServicoJornadaRde jornada, MotorElegibilidade elegibilidade,
            AnalisadorConcentracaoSacado concentracao) {
        this.jornada = jornada;
        this.elegibilidade = elegibilidade;
        this.concentracao = concentracao;
    }

    public Busca<SelecaoNominal> selecionar(Recibo recibo, String cnpjSacador, List<String> iuds, Limites limites) {
        var busca = jornada.consultarFotografiaPorIuds(recibo, cnpjSacador, iuds, limites);
        if (busca.estado() != EstadoBusca.ENCONTRADO) {
            return new Busca<>(busca.estado(), null);
        }

        return new Busca<>(busca.estado(), selecionarNaFotografia(busca.valor()));
    }

    /** Aplica a seleção nominal à fotografia já consultada e correlacionada pela jornada RDE. */
    public SelecaoNominal selecionarNaFotografia(FotografiaConsultadaPorIuds fotografia) {
        var carteira = fotografia.carteira();
        var referencia = carteira.fotografia().referenciaEm();
        var dataComercial = referencia.atZone(ZONA_COMERCIAL).toLocalDate();
        var consultas = fotografia.consultas().stream().sorted(Comparator.comparing(ConsultaIud::iud)).toList();
        var selecionadas = new ArrayList<Selecionada>();
        var exclusoes = new ArrayList<Exclusao>();
        int encontrados = 0;
        for (var consulta : consultas) {
            var itens = consulta.busca().duplicatas().itens();
            if (itens.isEmpty()) {
                exclusoes.add(new Exclusao(consulta.iud(), MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()));
                continue;
            }

            encontrados++;
            var item = itens.getFirst();
            var vencimento = item.unidade().vencimento();
            var avaliacao = elegibilidade.avaliarNominal(item.valorFace(), vencimento, dataComercial);
            switch (avaliacao.resultado()) {
                case ELEGIVEL -> selecionadas.add(new Selecionada(item.iud(), item.cnpjSacado(), vencimento, item.valorFace()));
                case INELEGIVEL -> exclusoes.add(new Exclusao(item.iud(), MotivoExclusao.INELEGIVEL, avaliacao.motivos()));
                case INDETERMINADO -> exclusoes.add(new Exclusao(item.iud(), MotivoExclusao.INDETERMINADO, avaliacao.motivos()));
            }
        }

        var escopo = new EscopoSelecao(carteira.idAgenda(), carteira.idCarteira(), carteira.cnpjSacador(), referencia,
                carteira.fotografia().versao(), dataComercial, consultas.stream().map(ConsultaIud::iud).toList(),
                encontrados, carteira.quantidadeDuplicatas());
        if (exclusoes.stream().anyMatch(exclusao -> exclusao.motivo() == MotivoExclusao.INDETERMINADO)) {
            return new Indeterminada(escopo, exclusoes);
        }

        selecionadas.sort(ORDEM_SELECAO);
        var nominais = selecionadas.stream()
                .map(item -> new DuplicataNominalPorIud(item.iud(), item.cnpjSacado(), item.valorNominal()))
                .toList();
        return new Calculada(escopo, selecionadas, exclusoes, concentracao.analisarPorIud(nominais));
    }

    public sealed interface SelecaoNominal permits Calculada, Indeterminada {
        EscopoSelecao escopo();
        List<Exclusao> exclusoes();
    }

    public record EscopoSelecao(String idAgenda, String idCarteira, String cnpjSacador, Instant referenciaEm,
            VersaoFotografia versao, LocalDate dataComercial, List<String> iudsSolicitados,
            int quantidadeEncontrada, long quantidadeNaCarteira) {
        public EscopoSelecao { iudsSolicitados = List.copyOf(iudsSolicitados); }
    }

    public record Calculada(EscopoSelecao escopo, List<Selecionada> selecionadas, List<Exclusao> exclusoes,
            ResumoConcentracaoNominal concentracao) implements SelecaoNominal {
        public Calculada {
            selecionadas = List.copyOf(selecionadas);
            exclusoes = List.copyOf(exclusoes);
        }
    }

    public record Indeterminada(EscopoSelecao escopo, List<Exclusao> exclusoes) implements SelecaoNominal {
        public Indeterminada { exclusoes = List.copyOf(exclusoes); }
    }

    public record Selecionada(String iud, String cnpjSacado, LocalDate vencimento, BigDecimal valorNominal) { }

    public record Exclusao(String iud, MotivoExclusao motivo, List<Motivo> motivosElegibilidade) {
        public Exclusao { motivosElegibilidade = List.copyOf(motivosElegibilidade); }
    }

    public enum MotivoExclusao { AUSENTE_NA_FOTOGRAFIA, INELEGIVEL, INDETERMINADO }
}
