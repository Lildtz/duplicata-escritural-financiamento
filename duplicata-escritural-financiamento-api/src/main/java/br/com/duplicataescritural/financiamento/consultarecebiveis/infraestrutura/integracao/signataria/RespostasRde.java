package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;

import tools.jackson.databind.JsonNode;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;

final class RespostasRde {
    private RespostasRde() { }

    static Pagina<OptIn> optIns(JsonNode resposta, String financiador, Paginacao pagina) {
        var meta = resposta.path("meta");
        var itens = mapearLista(resposta.path("data"), item -> {
            exigirResposta(texto(item, "numeroDocumentoFinanciador").equalsIgnoreCase(financiador));
            var optIn = item.path("parametrosOptIn");
            var vigencia = optIn.path("vigenciaOptIn");
            exigirResposta(texto(optIn, "indicadorCnpjBase").equals("N"));
            return new OptIn(referenciaOptIn(item, "idOptIn"), texto(optIn, "codigoAutorizacao"),
                    data(optIn, "dataAutorizacao"), EstadoOptIn.valueOf(texto(optIn, "statusOptIn")),
                    data(vigencia, "dataInicialVigencia"), data(vigencia, "dataFinalVigencia"));
        });
        return pagina(itens, meta, pagina, instante(meta, "requestDateTime"), false);
    }

    static Optional<ProcessamentoOptIn> processamentoOptIn(JsonNode resposta, String id) {
        var itens = resposta.path("data");
        exigirResposta(itens.isArray() && itens.size() <= 1);
        if (itens.isEmpty()) return Optional.empty();
        var item = itens.get(0);
        exigirResposta(referencia(item, "idProcessamento").equals(id));
        var tipo = TipoComandoOptIn.valueOf(texto(item, "tipoSolicitacao"));
        var recebido = instante(item, "dataHoraCriacao");
        var resultado = item.path("resultado");
        var status = texto(item, "status");
        if (status.equals("1")) {
            exigirResposta(!item.has("idUnicosolicitacao") && !item.has("dataHoraConclusao") && resultado.isMissingNode());
            return Optional.of(new ProcessamentoOptIn(id, tipo, EstadoComandoOptIn.EM_PROCESSAMENTO, recebido, null, null, null));
        }
        var concluido = instante(item, "dataHoraConclusao");
        exigirResposta(!concluido.isBefore(recebido));
        if (status.equals("4")) {
            exigirResposta(resultado.isMissingNode());
            return Optional.of(new ProcessamentoOptIn(id, tipo, EstadoComandoOptIn.CONCLUIDO, recebido, concluido,
                    referenciaOptIn(item, "idUnicosolicitacao"), null));
        }
        exigirResposta(status.equals("2") && !item.has("idUnicosolicitacao"));
        var estado = switch (texto(resultado, "tipo")) {
            case "REJEICAO_NEGOCIO" -> EstadoComandoOptIn.REJEITADO;
            case "FALHA_TECNICA" -> EstadoComandoOptIn.FALHA_TECNICA;
            default -> throw new IllegalArgumentException("Resultado de Opt-in inválido");
        };
        var motivo = MotivoComandoOptIn.valueOf(texto(resultado, "motivo"));
        return Optional.of(new ProcessamentoOptIn(id, tipo, estado, recebido, concluido, null, motivo));
    }

    static ProcessamentoAgenda processamentoAgenda(JsonNode resposta, String id) {
        var dados = resposta.path("data");
        exigirResposta(referencia(dados, "idProcessamento").equals(id));
        return new ProcessamentoAgenda(id, EstadoProcessamentoAgenda.valueOf(texto(dados, "status")),
                instante(dados, "dataHoraSolicitacao"), instante(resposta.path("meta"), "dataHoraConsulta"));
    }

    static Pagina<Agenda> agendas(JsonNode resposta, Paginacao pagina) {
        var itens = mapearLista(resposta.path("data"), item -> new Agenda(referencia(item, "idAgenda"),
                referencia(item, "idProcessamento"), texto(item, "nomeAgenda"),
                EstadoAgenda.valueOf(texto(item, "status")), instante(item, "dataUltimaAtualizacao")));
        var meta = resposta.path("meta");
        return pagina(itens, meta, pagina, instante(meta, "dataHoraConsulta"), false);
    }

    static DetalheAgenda detalhe(JsonNode resposta, String idAgenda, Paginacao pagina) {
        var dados = resposta.path("data");
        var carteiras = mapearLista(dados.path("carteiraRecebiveis"), item -> new Carteira(referencia(item, "idCarteira"),
                cnpj(item.path("documentoSacador")), inteiroTextual(item, "qtdDuplicatas"),
                mapearLista(item.path("documentosSacado"), RespostasRde::cnpj)));
        var meta = resposta.path("meta");
        return new DetalheAgenda(idAgenda, referencia(dados, "idProcessamento"), texto(dados, "nomeAgenda"),
                pagina(carteiras, meta, pagina, instante(meta, "dataHoraConsulta"), true));
    }

    static ResumoCarteira carteira(JsonNode resposta, String idAgenda, String idCarteira) {
        var dados = resposta.path("data");
        exigirResposta(referencia(dados, "idAgenda").equals(idAgenda) && referencia(dados, "idCarteira").equals(idCarteira));
        var carteira = dados.path("carteiraRecebiveis");
        var detalhes = carteira.path("detalhesCarteiraRecebiveis");
        var fotografia = fotografia(resposta.path("meta"));
        return new ResumoCarteira(idAgenda, idCarteira, cnpj(carteira.path("identificacaoSacador")),
                inteiro(detalhes, "quantidadeDuplicatas"), inteiro(detalhes, "quantidadeUnidadesRepresentadas"),
                valor(detalhes, "valorNominalTotal"), medidas(detalhes, fotografia.versao()), fotografia);
    }

    static BuscaDuplicata duplicata(JsonNode resposta, String iud, LocalDate filtro, Paginacao pagina) {
        var meta = resposta.path("meta");
        var fotografia = fotografia(meta);
        var itens = mapearLista(resposta.path("data"), item -> {
            var unidade = item.path("unidadeDuplicata");
            var duplicata = item.path("duplicatas");
            var emissao = duplicata.path("informacoesEmissao");
            var vencimento = data(unidade, "dataVencimento");
            exigirResposta(texto(emissao, "identificadorUnicoDuplicata").equals(iud)
                    && vencimento.equals(data(emissao, "dataVencimento")) && (filtro == null || vencimento.equals(filtro)));
            return new Duplicata(iud, cnpj(item.path("identificacaoSacado")), valor(emissao, "valorFace"),
                    new Unidade(vencimento, inteiro(unidade, "quantidadeDuplicatas"),
                            valor(unidade, "valorNominalTotal"), medidas(unidade, fotografia.versao())),
                    medidas(duplicata, fotografia.versao()));
        });
        var selecao = pagina(itens, meta, pagina, fotografia.consultadaEm(), false);
        exigirResposta(selecao.totalRegistros() <= 1);
        return new BuscaDuplicata(selecao, fotografia);
    }

    private static Fotografia fotografia(JsonNode meta) {
        return new Fotografia(instante(meta, "referenciaRecebiveisEm"), instante(meta, "dataHoraConsulta"),
                VersaoFotografia.valueOf(texto(meta, "fotografiaFinanceira")));
    }

    private static MedidasFinanceiras medidas(JsonNode dados, VersaoFotografia versao) {
        var medidas = dados.path("medidasFinanceiras");
        return new MedidasFinanceiras(medida(medidas, "saldoRemanescente", versao), medida(medidas, "principalPago", versao),
                medida(medidas, "principalComprometido", versao), medida(medidas, "principalSobEfeitos", versao));
    }

    private static Medida medida(JsonNode medidas, String campo, VersaoFotografia versao) {
        var medida = medidas.path(campo);
        var estado = texto(medida, "estado");
        exigirResposta(versao != VersaoFotografia.LEGADA || estado.equals("DESCONHECIDO"));
        return switch (estado) {
            case "COMPROVADO" -> {
                exigirResposta(medida.size() == 2);
                yield new Medida(EstadoMedida.COMPROVADO, valor(medida, "valor"));
            }
            case "DESCONHECIDO" -> semValor(medida, EstadoMedida.DESCONHECIDO);
            case "CONTRADITÓRIO" -> semValor(medida, EstadoMedida.CONTRADITORIO);
            default -> throw new IllegalArgumentException("Estado de medida inválido");
        };
    }

    private static Medida semValor(JsonNode medida, EstadoMedida estado) {
        exigirResposta(medida.size() == 1);
        return new Medida(estado, null);
    }

    private static BigDecimal valor(JsonNode objeto, String campo) {
        var valor = objeto.path(campo);
        exigirResposta(valor.isNumber());
        var decimal = valor.decimalValue();
        exigirResposta(decimal.signum() >= 0 && decimal.stripTrailingZeros().scale() <= 2);
        return decimal;
    }

    private static <T> List<T> mapearLista(JsonNode itens, Function<JsonNode, T> converter) {
        exigirResposta(itens.isArray());
        return IntStream.range(0, itens.size()).mapToObj(indice -> converter.apply(itens.get(indice))).toList();
    }

    private static <T> Pagina<T> pagina(List<T> itens, JsonNode meta, Paginacao solicitada, Instant consultadaEm, boolean textual) {
        Function<String, Long> numero = campo -> textual ? inteiroTextual(meta, campo) : inteiro(meta, campo);
        exigirResposta(numero.apply("pagina") == solicitada.pagina() && numero.apply("tamanhoPagina") == solicitada.tamanho());
        long total = numero.apply("totalRegistros");
        long paginas = numero.apply("totalPaginas");
        long tamanho = solicitada.tamanho();
        long deslocamento = (solicitada.pagina() - 1L) * tamanho;
        exigirResposta(paginas == Math.ceilDiv(total, tamanho)
                && itens.size() == Math.max(0L, Math.min(tamanho, total - deslocamento)));
        return new Pagina<>(itens, solicitada, total, paginas, consultadaEm);
    }

    private static Instant instante(JsonNode objeto, String campo) {
        return Instant.parse(texto(objeto, campo));
    }

    private static LocalDate data(JsonNode objeto, String campo) {
        return LocalDate.parse(texto(objeto, campo));
    }

    private static String cnpj(JsonNode documento) {
        exigirResposta(texto(documento, "tipoDocumento").equals("CNPJ"));
        var valor = texto(documento, "numeroDocumento");
        exigirResposta(valor.matches("[A-Z0-9]{12}[0-9]{2}"));
        return valor;
    }

    static String referencia(JsonNode objeto, String campo) {
        var valor = texto(objeto, campo);
        exigirResposta(valor.matches("[A-Za-z0-9_-]{20}"));
        return valor;
    }

    static boolean referenciaOptInValida(String valor) {
        return valor != null && valor.matches("[A-Za-z0-9._~-]{1,37}") && !valor.equals(".") && !valor.equals("..");
    }

    private static String referenciaOptIn(JsonNode objeto, String campo) {
        var valor = texto(objeto, campo);
        exigirResposta(referenciaOptInValida(valor));
        return valor;
    }

    private static long inteiroTextual(JsonNode objeto, String campo) {
        var valor = texto(objeto, campo);
        exigirResposta(valor.matches("[0-9]+"));
        return Long.parseLong(valor);
    }

    private static long inteiro(JsonNode objeto, String campo) {
        var valor = objeto.path(campo);
        exigirResposta(valor.isIntegralNumber() && valor.canConvertToLong() && valor.longValue() >= 0);
        return valor.longValue();
    }

    private static String texto(JsonNode objeto, String campo) {
        var valor = objeto.path(campo);
        exigirResposta(valor.isString() && !valor.stringValue().isBlank());
        return valor.stringValue();
    }

    static void exigirResposta(boolean valida) {
        if (!valida) throw new IllegalArgumentException("Resposta RDE incompatível");
    }
}
