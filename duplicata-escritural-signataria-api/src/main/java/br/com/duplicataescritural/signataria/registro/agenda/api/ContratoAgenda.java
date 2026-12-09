package br.com.duplicataescritural.signataria.registro.agenda.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.*;
import static io.swagger.v3.oas.annotations.media.Schema.AdditionalPropertiesValue.FALSE;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

final class ContratoAgenda {
    private ContratoAgenda() { }

    @Schema(additionalProperties = FALSE)
    record SolicitacaoAgenda(@Schema(requiredMode = REQUIRED) EntradaAgenda data) { }

    @Schema(additionalProperties = FALSE)
    record EntradaAgenda(
            @Schema(requiredMode = REQUIRED, format = "uuid", minLength = 36, maxLength = 36, pattern = UUID_PUBLICO)
            String idOptin,
            @Schema(requiredMode = REQUIRED, allowableValues = "S") String aceiteTermosCondicoes,
            @Schema(requiredMode = REQUIRED, maxLength = 100) String nomeAgenda,
            @Schema(requiredMode = REQUIRED, allowableValues = "DUPLICATAS_ATIVAS") String abrangenciaAgenda,
            @Schema(requiredMode = REQUIRED) IdentificacaoSacador identificacaoSacador,
            ParametrosConsultaAgenda parametrosConsulta) { }

    @Schema(additionalProperties = FALSE)
    record IdentificacaoSacador(@Schema(allowableValues = "CNPJ") String tipoDocumento,
            @Schema(requiredMode = REQUIRED, pattern = CNPJ) String numeroDocumento) { }

    @Schema(additionalProperties = FALSE)
    record ParametrosConsultaAgenda(PeriodoVencimentoAgenda periodoVencimentoDuplicatas,
            FaixaValorAgenda faixaValorDuplicatas) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(additionalProperties = FALSE, description = "Limites independentes e inclusivos. Limite omitido não restringe o filtro.")
    record PeriodoVencimentoAgenda(
            @Schema(format = "date", example = "2026-12-18") String dataInicialVencimento,
            @Schema(format = "date", example = "2026-12-31") String dataFinalVencimento) { }

    @Schema(additionalProperties = FALSE, description = "Valor de face em reais, com precisão de centavos. Limites independentes e inclusivos. Limite omitido não restringe o filtro.")
    record FaixaValorAgenda(@Schema(minimum = "0", maximum = "999999999999.99", multipleOf = 0.01) BigDecimal valorMinimoDuplicata,
            @Schema(minimum = "0", maximum = "999999999999.99", multipleOf = 0.01) BigDecimal valorMaximoDuplicata) { }

    record ReciboAgenda(@Schema(requiredMode = REQUIRED) IdentificadorProcessamento data) { }
    record IdentificadorProcessamento(@Schema(requiredMode = REQUIRED, pattern = PROCESSAMENTO) String idProcessamento) { }

    enum EstadoProcessamento { PROCESSANDO, CONCLUIDO, ERRO }
    enum EstadoAgenda { DISPONIVEL, EM_PROCESSAMENTO }

    @Schema(requiredProperties = {"data", "meta"})
    record AcompanhamentoAgenda(DadosProcessamentoAgenda data, MetaConsultaAgenda meta) { }
    @Schema(requiredProperties = {"idProcessamento", "status", "dataHoraSolicitacao"})
    record DadosProcessamentoAgenda(@Schema(pattern = PROCESSAMENTO) String idProcessamento,
            EstadoProcessamento status, @Schema(format = "date-time") String dataHoraSolicitacao) { }
    record MetaConsultaAgenda(@Schema(requiredMode = REQUIRED, format = "date-time") String dataHoraConsulta) { }

    @Schema(requiredProperties = {"data", "links", "meta"})
    record ListaAgendas(List<ItemListaAgenda> data, LinksAgenda links, MetaListaAgenda meta) { }
    @Schema(requiredProperties = {"idAgenda", "nomeAgenda", "status", "tipoAgenda", "dataUltimaAtualizacao",
            "registradoraOrigem", "idProcessamento", "filtrosSacados", "dataCriacaoAgenda", "dataAtualizacaoAgenda",
            "aceiteTermosCondicoes", "abrangenciaAgenda"})
    record ItemListaAgenda(@Schema(pattern = PROCESSAMENTO) String idAgenda, String nomeAgenda, EstadoAgenda status,
            @Schema(allowableValues = "ONLINE") String tipoAgenda,
            @Schema(format = "date-time") String dataUltimaAtualizacao,
            @Schema(allowableValues = "B3", description = "Valor de referência do cenário simulado") String registradoraOrigem,
            @Schema(pattern = PROCESSAMENTO) String idProcessamento, boolean filtrosSacados,
            @Schema(format = "date-time") String dataCriacaoAgenda,
            @Schema(format = "date-time") String dataAtualizacaoAgenda,
            boolean aceiteTermosCondicoes, @Schema(allowableValues = "DUPLICATAS_ATIVAS") String abrangenciaAgenda) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record LinksAgenda(String self, String first, String prev, String next, String last) { }
    @Schema(requiredProperties = {"tamanhoPagina", "pagina", "totalRegistros", "totalPaginas", "dataHoraConsulta"})
    record MetaListaAgenda(int tamanhoPagina, int pagina, int totalRegistros, int totalPaginas,
            @Schema(format = "date-time") String dataHoraConsulta) { }

    @Schema(requiredProperties = {"data", "links", "meta"})
    record DetalheAgenda(DadosDetalheAgenda data, LinksAgenda links, MetaDetalheAgenda meta) { }
    @Schema(requiredProperties = {"idProcessamento", "aceiteTermosCondicoes", "parametrosAgenda", "nomeAgenda", "carteiraRecebiveis"})
    record DadosDetalheAgenda(@Schema(pattern = PROCESSAMENTO) String idProcessamento, boolean aceiteTermosCondicoes,
            ParametrosDetalheAgenda parametrosAgenda, String nomeAgenda, List<CarteiraAgenda> carteiraRecebiveis) { }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ParametrosDetalheAgenda(PeriodoVencimentoAgenda periodoVencimento, BigDecimal valorMinimoDuplicata,
            BigDecimal valorMaximoDuplicata) {
        static ParametrosDetalheAgenda de(LocalDate inicio, LocalDate fim, BigDecimal minimo, BigDecimal maximo) {
            var periodo = inicio == null && fim == null ? null : new PeriodoVencimentoAgenda(
                    inicio == null ? null : inicio.toString(), fim == null ? null : fim.toString());
            return new ParametrosDetalheAgenda(periodo, minimo, maximo);
        }
    }
    @Schema(requiredProperties = {"idCarteira", "qtdDuplicatas", "documentoSacador", "documentosSacado"})
    record CarteiraAgenda(@Schema(pattern = PROCESSAMENTO) String idCarteira, String qtdDuplicatas,
            DocumentoAgenda documentoSacador, List<DocumentoAgenda> documentosSacado) { }
    @Schema(requiredProperties = {"tipoDocumento", "numeroDocumento"})
    record DocumentoAgenda(@Schema(allowableValues = "CNPJ") String tipoDocumento,
            @Schema(pattern = CNPJ) String numeroDocumento) { }
    @Schema(requiredProperties = {"tamanhoPagina", "pagina", "totalRegistros", "totalPaginas", "dataHoraConsulta"})
    record MetaDetalheAgenda(String tamanhoPagina, String pagina, String totalRegistros, String totalPaginas,
            @Schema(format = "date-time") String dataHoraConsulta) { }
}
