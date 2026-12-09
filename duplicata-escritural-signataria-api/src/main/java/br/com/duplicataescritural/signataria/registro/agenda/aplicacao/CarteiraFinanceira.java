package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.ChaveUnidade;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Motivo;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;

public record CarteiraFinanceira(String idAgenda, String idCarteira, Instant referenciaRecebiveisEm,
        boolean legada, Totais totais, List<Unidade> unidadesRepresentadas) {
    public CarteiraFinanceira {
        unidadesRepresentadas = List.copyOf(unidadesRepresentadas);
    }

    static CarteiraFinanceira projetar(ProcessamentoAgenda agenda, Recorte recorte) {
        var agrupadas = new LinkedHashMap<ChaveUnidade, List<Item>>();
        for (var item : recorte.itens()) {
            agrupadas.computeIfAbsent(item.chave(), ignorada -> new ArrayList<>()).add(item);
        }
        var unidades = agrupadas.entrySet().stream()
                .map(unidade -> new Unidade(unidade.getKey(), Totais.de(unidade.getValue(), recorte.legada()),
                        unidade.getValue()))
                .toList();
        return new CarteiraFinanceira(agenda.referencias().agenda(), agenda.referencias().carteira(),
                agenda.referenciaRecebiveisEm(), recorte.legada(), Totais.de(recorte.itens(), recorte.legada()), unidades);
    }

    public record Recorte(boolean legada, List<Item> itens) {
        public Recorte {
            itens = List.copyOf(itens);
        }
    }

    public record Item(String iud, ChaveUnidade chave, FotografiaFinanceira evidencia) { }

    public record Unidade(ChaveUnidade chave, Totais totais, List<Item> itens) {
        public Unidade {
            itens = List.copyOf(itens);
        }
    }

    public record Totais(Total saldoRemanescente, Total pagoAcumulado, Total comprometimento, Total conjuntoEfeitos) {
        private static Totais de(List<Item> itens, boolean legada) {
            return new Totais(total(itens, legada, FotografiaFinanceira::saldoRemanescente),
                    total(itens, legada, FotografiaFinanceira::pagoAcumulado),
                    total(itens, legada, FotografiaFinanceira::comprometimento),
                    total(itens, legada, FotografiaFinanceira::conjuntoEfeitos));
        }

        private static Total total(List<Item> itens, boolean legada, Function<FotografiaFinanceira, MedidaFinanceira> medida) {
            if (legada) {
                return new Total(MedidaFinanceira.desconhecido(Motivo.FOTOGRAFIA_LEGADA), 0, itens.size(), 0);
            }
            var soma = MedidaFinanceira.ZERO;
            int comprovados = 0;
            int desconhecidos = 0;
            int contraditorios = 0;
            for (var item : itens) {
                var valor = medida.apply(item.evidencia());
                switch (valor.estado()) {
                    case COMPROVADO -> {
                        soma = soma.add(valor.valor());
                        comprovados++;
                    }
                    case DESCONHECIDO -> desconhecidos++;
                    case CONTRADITÓRIO -> contraditorios++;
                }
            }
            var total = contraditorios > 0 ? MedidaFinanceira.contraditorio(Motivo.FATOS_INCOMPATIVEIS)
                    : desconhecidos > 0 ? MedidaFinanceira.desconhecido(Motivo.ITENS_INSUFICIENTES)
                    : MedidaFinanceira.comprovado(soma);
            return new Total(total, comprovados, desconhecidos, contraditorios);
        }
    }

    public record Total(MedidaFinanceira medida, int itensComprovados, int itensDesconhecidos, int itensContraditorios) { }
}
