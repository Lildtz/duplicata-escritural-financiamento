package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;

public record CarteiraNominal(String idAgenda, String idCarteira, Cnpj sacador, Instant referenciaRecebiveisEm,
        long quantidadeDuplicatas, BigDecimal valorNominalTotal, List<Unidade> unidades) {

    public CarteiraNominal {
        unidades = List.copyOf(unidades);
    }

    public int quantidadeUnidadesRepresentadas() {
        return unidades.size();
    }

    public record ChaveUnidade(Cnpj sacador, Cnpj sacado, LocalDate vencimento) { }

    public record Unidade(ChaveUnidade chave, long quantidadeDuplicatas, BigDecimal valorNominalTotal) { }

    public record DuplicataMaterializada(String iud, ChaveUnidade unidade, BigDecimal valorNominal) { }

    public record SelecaoDuplicata(CarteiraNominal carteira, DuplicataMaterializada duplicata) { }
}
