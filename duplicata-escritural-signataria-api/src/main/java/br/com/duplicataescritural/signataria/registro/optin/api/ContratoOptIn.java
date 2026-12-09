package br.com.duplicataescritural.signataria.registro.optin.api;

import br.com.duplicataescritural.signataria.registro.api.PadroesRde;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

final class ContratoOptIn {
    private ContratoOptIn() { }

    record Informe(@Schema(requiredMode = REQUIRED) DadosInforme data) { }
    record DadosInforme(
            @Schema(requiredMode = REQUIRED) Interessado dadosInteressado,
            @Schema(requiredMode = REQUIRED, minLength = 1, maxLength = 40, example = "OPTIN-DEMO-001") String codigoAutorizacao,
            @Schema(requiredMode = REQUIRED, format = "date", example = "2026-12-07") String dataAutorizacao,
            @Schema(requiredMode = REQUIRED) ParametrosInforme parametrosOptIn) { }
    record Interessado(
            @Schema(requiredMode = REQUIRED, allowableValues = "CNPJ") String tipoDocumento,
            @Schema(requiredMode = REQUIRED, pattern = PadroesRde.CNPJ, example = "11222333000181") String numeroDocumento) { }
    record SacadorInforme(
            @Schema(requiredMode = REQUIRED, allowableValues = "CNPJ") String tipoDocumento,
            @Schema(requiredMode = REQUIRED, pattern = PadroesRde.CNPJ, example = "12ABC34501DE35") String numeroDocumento,
            @Schema(requiredMode = REQUIRED, allowableValues = "N") String indicadorCnpjBase) { }
    record ParametrosInforme(
            @Schema(requiredMode = REQUIRED) SacadorInforme dadosSacador,
            @Schema(requiredMode = REQUIRED, allowableValues = "ATIVA") String abrangenciaAgenda,
            @Schema(requiredMode = REQUIRED, allowableValues = "SEM_RECORRENCIA") String frequenciaAgenda,
            @Schema(requiredMode = REQUIRED) VigenciaInforme vigenciaOptin) { }
    record VigenciaInforme(
            @Schema(requiredMode = REQUIRED, format = "date", example = "2026-12-08") String dataInicioVigencia,
            @Schema(requiredMode = REQUIRED, format = "date", example = "2026-12-10") String dataFimVigencia) { }
    record Aceite(@Schema(requiredMode = REQUIRED) DadosAceite data) { }
    record DadosAceite(
            @Schema(requiredMode = REQUIRED, allowableValues = {"ACEITAR", "RECUSAR"}) String aceiteRecusaOptin,
            @Schema(allowableValues = {"NAO_AUTORIZADO", "PARAMETROS_INCORRETOS"},
                    description = "Obrigatório em RECUSAR e ausente em ACEITAR.") String motivoRecusaOptin) { }

    record Recibo(DadosRecibo data, MetaRecibo meta) { }
    record DadosRecibo(
            @Schema(pattern = PadroesRde.PROCESSAMENTO, example = "q7K2fN4mX6DdA9sY3wQp") String idProcessamento,
            @Schema(format = "date-time", example = "2026-12-08T15:00:00Z") String dataHoraProcessamento) { }
    record MetaRecibo(@Schema(format = "date-time") String requestDateTime) { }

    record Lista(List<Item> data, MetaLista meta) { }
    record Item(String numeroDocumentoFinanciador, String idOptIn, ParametrosConsulta parametrosOptIn) { }
    record MetaLista(@Schema(format = "date-time") String requestDateTime,
            long totalPaginas, int tamanhoPagina, int pagina, long totalRegistros) { }
    record Detalhe(DadosDetalhe data, MetaDetalhe meta) { }
    record DadosDetalhe(String numeroDocumentoFinan, String idOptIn, ParametrosConsulta parametrosOptIn) { }
    record MetaDetalhe(@Schema(format = "date-time") String dataHoraProcessamento) { }
    enum EstadoOptIn { PENDENTE_APROVACAO, APROVADO_SACADOR, RECUSADO_SACADOR, CANCELADO_SACADOR, CANCELADO_FINANCIADOR, VENCIDO }
    record ParametrosConsulta(@Schema(format = "date") String dataAutorizacao, String codigoAutorizacao,
            EstadoOptIn statusOptIn, String descricaoStatus,
            @Schema(allowableValues = "N") String indicadorCnpjBase, VigenciaConsulta vigenciaOptIn,
            @Schema(allowableValues = "ATIVAS") String abrangenciaAgenda,
            @Schema(allowableValues = "SEM_RECORRENCIA") String frequenciaAgenda) { }
    record VigenciaConsulta(@Schema(format = "date") String dataInicialVigencia,
            @Schema(format = "date") String dataFinalVigencia) { }

    enum TipoSolicitacao { OPT_IN, CONFIRMACAO_OPT_IN, RECUSA_OPT_IN, OPT_OUT_SACADOR, OPT_OUT_FINANCIADOR }
    enum TipoResultado { REJEICAO_NEGOCIO, FALHA_TECNICA }
    enum MotivoResultado { ANUENCIA_NAO_VALIDADA, PARTICIPANTE_INDISPONIVEL, DADOS_NAO_VALIDOS, OPERACAO_NAO_PERMITIDA,
        PRAZO_DE_MANIFESTACAO_ENCERRADO, VIGENCIA_ENCERRADA, CANCELAMENTO_NAO_PERMITIDO, PROCESSAMENTO_INDISPONIVEL }
    record Acompanhamento(List<Processamento> data) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Processamento(String idProcessamento, TipoSolicitacao tipoSolicitacao,
            @Schema(allowableValues = {"1", "2", "4"}) String status,
            @Schema(format = "date-time") String dataHoraCriacao,
            @Schema(format = "date-time") String dataHoraConclusao,
            @Schema(description = "No sucesso, referência pública do Opt-in criado ou afetado.") String idUnicosolicitacao,
            Resultado resultado) { }
    record Resultado(TipoResultado tipo, MotivoResultado motivo) { }
}
