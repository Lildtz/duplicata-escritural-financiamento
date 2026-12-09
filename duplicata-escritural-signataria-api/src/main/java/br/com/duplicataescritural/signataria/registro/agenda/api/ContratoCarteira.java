package br.com.duplicataescritural.signataria.registro.agenda.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import br.com.duplicataescritural.signataria.registro.agenda.api.ContratoAgenda.DocumentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.api.ContratoAgenda.LinksAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ServicoAgenda.DuplicataDaCarteira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.FotografiaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.PROCESSAMENTO;
import static io.swagger.v3.oas.annotations.media.Schema.AdditionalPropertiesValue.FALSE;

final class ContratoCarteira {
    static final String IUD = "[0-9]{20}";
    static final String FILTRO_IUD = "IdentificadorUnicoDuplicata";

    private ContratoCarteira() { }

    @Schema(requiredProperties = {"data", "links", "meta"})
    record ConsultaCarteiraHttp(DadosCarteira data, LinksAgenda links, MetaCarteira meta) { }

    @Schema(requiredProperties = {"idAgenda", "idCarteira", "carteiraRecebiveis"})
    record DadosCarteira(@Schema(pattern = PROCESSAMENTO) String idAgenda,
            @Schema(pattern = PROCESSAMENTO) String idCarteira, CarteiraRecebiveis carteiraRecebiveis) { }

    @Schema(requiredProperties = {"identificacaoSacador", "detalhesCarteiraRecebiveis"})
    record CarteiraRecebiveis(DocumentoAgenda identificacaoSacador, DetalhesCarteira detalhesCarteiraRecebiveis) { }

    @Schema(requiredProperties = {"quantidadeDuplicatas", "quantidadeUnidadesRepresentadas", "valorNominalTotal", "medidasFinanceiras"})
    record DetalhesCarteira(long quantidadeDuplicatas, int quantidadeUnidadesRepresentadas,
            @Schema(description = "Soma do valor de face dos itens materializados, em BRL.", multipleOf = 0.01)
            BigDecimal valorNominalTotal, MedidasCarteira medidasFinanceiras) { }

    @Schema(requiredProperties = {"referenciaRecebiveisEm", "dataHoraConsulta", "fotografiaFinanceira"})
    record MetaCarteira(@Schema(format = "date-time") String referenciaRecebiveisEm,
            @Schema(format = "date-time") String dataHoraConsulta, VersaoFotografia fotografiaFinanceira) { }

    @Schema(requiredProperties = {"data", "links", "meta"})
    record ConsultaDuplicatasCarteira(
            @ArraySchema(maxItems = 1, schema = @Schema(implementation = ItemDuplicataCarteira.class))
            List<ItemDuplicataCarteira> data, LinksAgenda links, MetaDuplicatasCarteira meta) { }

    @Schema(requiredProperties = {"identificacaoSacado", "unidadeDuplicata", "duplicatas"})
    record ItemDuplicataCarteira(DocumentoAgenda identificacaoSacado, UnidadeDuplicata unidadeDuplicata,
            DuplicataCarteira duplicatas) {
        static ItemDuplicataCarteira de(DuplicataDaCarteira selecao) {
            var item = selecao.item();
            var chave = item.unidade();
            var unidade = selecao.unidade();
            return new ItemDuplicataCarteira(new DocumentoAgenda("CNPJ", chave.sacado().valor()),
                    new UnidadeDuplicata(chave.vencimento(), unidade.quantidadeDuplicatas(),
                            unidade.valorNominalTotal(), MedidasCarteira.de(selecao.totaisUnidade())),
                    new DuplicataCarteira(new EmissaoNaCarteira(item.iud(), chave.vencimento(), item.valorNominal()),
                            MedidasCarteira.de(selecao.evidencia())));
        }
    }

    @Schema(requiredProperties = {"dataVencimento", "quantidadeDuplicatas", "valorNominalTotal", "medidasFinanceiras"})
    record UnidadeDuplicata(@Schema(format = "date") LocalDate dataVencimento, long quantidadeDuplicatas,
            @Schema(multipleOf = 0.01) BigDecimal valorNominalTotal, MedidasCarteira medidasFinanceiras) { }

    @Schema(requiredProperties = {"informacoesEmissao", "medidasFinanceiras"})
    record DuplicataCarteira(EmissaoNaCarteira informacoesEmissao, MedidasCarteira medidasFinanceiras) { }

    @Schema(requiredProperties = {"identificadorUnicoDuplicata", "dataVencimento", "valorFace"})
    record EmissaoNaCarteira(@Schema(pattern = IUD) String identificadorUnicoDuplicata,
            @Schema(format = "date") LocalDate dataVencimento, @Schema(multipleOf = 0.01) BigDecimal valorFace) { }

    @Schema(requiredProperties = {"pagina", "tamanhoPagina", "totalRegistros", "totalPaginas",
            "referenciaRecebiveisEm", "dataHoraConsulta", "fotografiaFinanceira"})
    record MetaDuplicatasCarteira(int pagina, int tamanhoPagina, int totalRegistros, int totalPaginas,
            @Schema(format = "date-time") String referenciaRecebiveisEm,
            @Schema(format = "date-time") String dataHoraConsulta, VersaoFotografia fotografiaFinanceira) { }

    enum VersaoFotografia {
        LEGADA, VERSIONADA;

        static VersaoFotografia de(CarteiraFinanceira fotografia) {
            return fotografia.legada() ? LEGADA : VERSIONADA;
        }
    }

    @Schema(requiredProperties = {"saldoRemanescente", "principalPago", "principalComprometido", "principalSobEfeitos"})
    record MedidasCarteira(MedidaCarteira saldoRemanescente, MedidaCarteira principalPago,
            MedidaCarteira principalComprometido, MedidaCarteira principalSobEfeitos) {
        static MedidasCarteira de(CarteiraFinanceira.Totais totais) {
            return new MedidasCarteira(MedidaCarteira.de(totais.saldoRemanescente().medida()),
                    MedidaCarteira.de(totais.pagoAcumulado().medida()), MedidaCarteira.de(totais.comprometimento().medida()),
                    MedidaCarteira.de(totais.conjuntoEfeitos().medida()));
        }

        static MedidasCarteira de(FotografiaFinanceira evidencia) {
            if (evidencia == null) {
                var ausente = new MedidaDesconhecida("DESCONHECIDO");
                return new MedidasCarteira(ausente, ausente, ausente, ausente);
            }
            return new MedidasCarteira(MedidaCarteira.de(evidencia.saldoRemanescente()),
                    MedidaCarteira.de(evidencia.pagoAcumulado()), MedidaCarteira.de(evidencia.comprometimento()),
                    MedidaCarteira.de(evidencia.conjuntoEfeitos()));
        }
    }

    @Schema(oneOf = {MedidaComprovada.class, MedidaDesconhecida.class, MedidaContraditoria.class},
            description = "Medida local em BRL. Somente a variante comprovada contém valor.")
    sealed interface MedidaCarteira permits MedidaComprovada, MedidaDesconhecida, MedidaContraditoria {
        static MedidaCarteira de(MedidaFinanceira medida) {
            return switch (medida.estado()) {
                case COMPROVADO -> new MedidaComprovada("COMPROVADO", medida.valor());
                case DESCONHECIDO -> new MedidaDesconhecida("DESCONHECIDO");
                case CONTRADITÓRIO -> new MedidaContraditoria("CONTRADITÓRIO");
            };
        }
    }

    @Schema(requiredProperties = {"estado", "valor"}, additionalProperties = FALSE)
    record MedidaComprovada(@Schema(allowableValues = "COMPROVADO") String estado,
            @Schema(minimum = "0", multipleOf = 0.01) BigDecimal valor) implements MedidaCarteira { }

    @Schema(requiredProperties = "estado", additionalProperties = FALSE)
    record MedidaDesconhecida(@Schema(allowableValues = "DESCONHECIDO") String estado) implements MedidaCarteira { }

    @Schema(requiredProperties = "estado", additionalProperties = FALSE)
    record MedidaContraditoria(@Schema(allowableValues = "CONTRADITÓRIO") String estado) implements MedidaCarteira { }
}
