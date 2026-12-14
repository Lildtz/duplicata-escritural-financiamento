package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.INDISPONIVEL;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.PARAMETROS_INVALIDOS;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.RESPOSTA_INCOMPATIVEL;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria.RespostasRde.*;

final class GatewayRdeHttp implements GatewayRde {
    private static final String INFORME_OPT_IN = "/opt/v2/opt-in/sacador";
    private static final String OPT_INS = "/opt/v1/opt-in/consulta/{financiador}";
    private static final String OPT_OUT = "/opt/v1/financiador/opt-in/{idOptIn}/opt-out";
    private static final String PROCESSAMENTOS_OPT_IN = "/solicitacao/v1/processamentos?idProcessamento=";
    private static final String AGENDAS = "/agnd/v1/agenda";
    private static final String PROCESSAMENTO_AGENDA = AGENDAS + "/processamento/";
    private static final String DETALHE = AGENDAS + "/{idAgenda}";
    private static final String CARTEIRA = DETALHE + "/carteira/{idCarteira}";
    private static final String PAGINACAO = "pagina={pagina}&tamanhoPagina={tamanho}";
    private static final BigDecimal VALOR_MAXIMO_FILTRO = new BigDecimal("999999999999.99");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private final RestClient cliente;

    GatewayRdeHttp(RestClient cliente) {
        this.cliente = cliente;
    }

    @Override
    public Recibo informarOptIn(InformeOptIn informe) {
        exigirEntrada(informe != null);
        validarCnpj(informe.cnpjFinanciador());
        validarCnpj(informe.cnpjSacador());
        var codigo = informe.codigoAutorizacao();
        exigirEntrada(codigo != null && !codigo.isBlank() && codigo.indexOf(0) < 0
                && codigo.codePointCount(0, codigo.length()) <= 40);
        exigirEntrada(dataValida(informe.dataAutorizacao()) && dataValida(informe.inicioVigencia())
                && dataValida(informe.fimVigencia()) && !informe.inicioVigencia().isAfter(informe.fimVigencia()));
        var sacador = new Sacador(informe.cnpjSacador(), "CNPJ", "N");
        var vigencia = new Vigencia(informe.inicioVigencia(), informe.fimVigencia());
        var parametros = new ParametrosOptIn(sacador, "ATIVA", "SEM_RECORRENCIA", vigencia);
        var pedido = new DadosInforme(new Documento(informe.cnpjFinanciador(), "CNPJ"),
                codigo, informe.dataAutorizacao(), parametros);
        return enviar(cliente.post().uri(INFORME_OPT_IN).contentType(MediaType.APPLICATION_JSON).body(new Pedido<>(pedido)),
                PROCESSAMENTOS_OPT_IN);
    }

    @Override
    public Pagina<OptIn> consultarOptIns(String cnpjFinanciador, String cnpjSacador, Paginacao pagina) {
        validarCnpj(cnpjFinanciador);
        validarCnpj(cnpjSacador);
        exigirEntrada(pagina != null);
        return consultar(cliente.get().uri(OPT_INS + "?cnpjSacador={sacador}&" + PAGINACAO,
                cnpjFinanciador, cnpjSacador, pagina.pagina(), pagina.tamanho()),
                resposta -> optIns(resposta, cnpjFinanciador, pagina));
    }

    @Override
    public Optional<ProcessamentoOptIn> consultarProcessamentoOptIn(String idProcessamento) {
        validarReferencia(idProcessamento);
        return consultar(cliente.get().uri(PROCESSAMENTOS_OPT_IN + "{id}", idProcessamento),
                resposta -> processamentoOptIn(resposta, idProcessamento));
    }

    @Override
    public Recibo solicitarOptOut(String idOptIn) {
        exigirEntrada(referenciaOptInValida(idOptIn));
        return enviar(cliente.patch().uri(OPT_OUT, idOptIn), PROCESSAMENTOS_OPT_IN);
    }

    @Override
    public Recibo solicitarAgenda(SolicitacaoAgenda solicitacao) {
        exigirEntrada(solicitacao != null && solicitacao.termosAceitos());
        exigirEntrada(solicitacao.idOptIn() != null && solicitacao.idOptIn().matches(
                "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}"));
        validarCnpj(solicitacao.cnpjSacador());
        var nome = solicitacao.nome();
        exigirEntrada(nome != null && !nome.isBlank() && nome.codePointCount(0, nome.length()) <= 100 && nome.indexOf(0) < 0);
        var inicial = solicitacao.vencimentoInicial();
        var fim = solicitacao.vencimentoFinal();
        var minimo = solicitacao.valorMinimo();
        var maximo = solicitacao.valorMaximo();
        exigirEntrada((inicial == null || dataValida(inicial)) && (fim == null || dataValida(fim))
                && (inicial == null || fim == null || !inicial.isAfter(fim)));
        exigirEntrada(valorFiltroValido(minimo) && valorFiltroValido(maximo)
                && (minimo == null || maximo == null || minimo.compareTo(maximo) <= 0));
        var periodo = inicial == null && fim == null ? null : new Periodo(inicial, fim);
        var faixa = minimo == null && maximo == null ? null : new Faixa(minimo, maximo);
        var parametros = periodo == null && faixa == null ? null : new ParametrosAgenda(periodo, faixa);
        var pedido = new DadosAgenda(solicitacao.idOptIn(), "S", nome, "DUPLICATAS_ATIVAS",
                new Documento(solicitacao.cnpjSacador(), "CNPJ"), parametros);
        return enviar(cliente.post().uri(AGENDAS).contentType(MediaType.APPLICATION_JSON).body(new Pedido<>(pedido)),
                PROCESSAMENTO_AGENDA);
    }

    @Override
    public ProcessamentoAgenda consultarProcessamentoAgenda(String idProcessamento) {
        validarReferencia(idProcessamento);
        return consultar(cliente.get().uri(PROCESSAMENTO_AGENDA + "{id}", idProcessamento),
                resposta -> processamentoAgenda(resposta, idProcessamento));
    }

    @Override
    public Pagina<Agenda> listarAgendas(Paginacao pagina) {
        exigirEntrada(pagina != null);
        return consultar(cliente.get().uri(AGENDAS + "?" + PAGINACAO, pagina.pagina(), pagina.tamanho()),
                resposta -> agendas(resposta, pagina));
    }

    @Override
    public DetalheAgenda consultarAgenda(String idAgenda, Paginacao pagina) {
        validarReferencia(idAgenda);
        exigirEntrada(pagina != null);
        return consultar(cliente.get().uri(DETALHE + "?" + PAGINACAO, idAgenda, pagina.pagina(), pagina.tamanho()),
                resposta -> detalhe(resposta, idAgenda, pagina));
    }

    @Override
    public ResumoCarteira consultarCarteira(String idAgenda, String idCarteira) {
        validarReferencia(idAgenda);
        validarReferencia(idCarteira);
        return consultar(cliente.get().uri(CARTEIRA, idAgenda, idCarteira),
                resposta -> carteira(resposta, idAgenda, idCarteira));
    }

    @Override
    public BuscaDuplicata consultarDuplicata(String idAgenda, String idCarteira, String iud,
            LocalDate vencimento, Paginacao pagina) {
        validarReferencia(idAgenda);
        validarReferencia(idCarteira);
        exigirEntrada(iud != null && iud.matches("[0-9]{20}") && pagina != null
                && (vencimento == null || dataValida(vencimento)));
        var rota = CARTEIRA + "/duplicatas?IdentificadorUnicoDuplicata={iud}&" + PAGINACAO;
        var pedido = vencimento == null
                ? cliente.get().uri(rota, idAgenda, idCarteira, iud, pagina.pagina(), pagina.tamanho())
                : cliente.get().uri(rota + "&dataVencimento={vencimento}", idAgenda, idCarteira, iud,
                        pagina.pagina(), pagina.tamanho(), vencimento);
        return consultar(pedido, resposta -> duplicata(resposta, iud, vencimento, pagina));
    }

    private <T> T consultar(RestClient.RequestHeadersSpec<?> pedido, Function<JsonNode, T> converter) {
        return executar(pedido, HttpStatus.OK, (resposta, location) -> converter.apply(resposta));
    }

    private Recibo enviar(RestClient.RequestHeadersSpec<?> pedido, String caminhoRecibo) {
        return executar(pedido, HttpStatus.ACCEPTED, (resposta, location) -> {
            var id = referencia(resposta.path("data"), "idProcessamento");
            exigirResposta((caminhoRecibo + id).equals(location));
            return new Recibo(id);
        });
    }

    private <T> T executar(RestClient.RequestHeadersSpec<?> pedido, HttpStatus esperado,
            BiFunction<JsonNode, String, T> converter) {
        boolean comando = esperado == HttpStatus.ACCEPTED;
        try {
            var resposta = pedido.retrieve().onStatus(status -> status.value() != esperado.value(),
                    (request, response) -> {
                        int status = response.getStatusCode().value();
                        var motivo = status == 503 ? INDISPONIVEL : FalhasHttpSignataria.status(status);
                        throw new FalhaRegistradora(motivo, comando && !rejeicaoPrevista(status, request.getMethod()));
                    }).toEntity(byte[].class);
            var tipo = resposta.getHeaders().getContentType();
            exigirResposta(tipo != null && MediaType.APPLICATION_JSON.equalsTypeAndSubtype(tipo)
                    && resposta.getBody() != null);
            var raiz = JSON.readTree(resposta.getBody());
            exigirResposta(raiz != null && raiz.isObject());
            var locations = resposta.getHeaders().get("Location");
            var location = locations != null && locations.size() == 1 ? locations.getFirst() : null;
            return converter.apply(raiz, location);
        } catch (RestClientException exception) {
            var motivo = exception instanceof ResourceAccessException || exception.getCause() instanceof IOException
                    ? FalhasHttpSignataria.transporte(exception) : RESPOSTA_INCOMPATIVEL;
            throw new FalhaRegistradora(motivo, comando);
        } catch (JacksonException | IllegalArgumentException | DateTimeException | ArithmeticException exception) {
            throw new FalhaRegistradora(RESPOSTA_INCOMPATIVEL, comando);
        }
    }

    private static boolean rejeicaoPrevista(int status, HttpMethod metodo) {
        return switch (status) {
            case 400, 401, 403, 404, 406 -> true;
            case 415 -> HttpMethod.POST.equals(metodo);
            default -> false;
        };
    }

    private static void validarReferencia(String valor) {
        exigirEntrada(valor != null && valor.matches("[A-Za-z0-9_-]{20}"));
    }

    private static void validarCnpj(String valor) {
        exigirEntrada(valor != null && valor.matches("[A-Za-z0-9]{12}[0-9]{2}"));
    }

    private static boolean dataValida(LocalDate data) {
        return data != null && data.getYear() >= 1 && data.getYear() <= 9999;
    }

    private static boolean valorFiltroValido(BigDecimal valor) {
        return valor == null || valor.signum() >= 0 && valor.stripTrailingZeros().scale() <= 2
                && valor.compareTo(VALOR_MAXIMO_FILTRO) <= 0;
    }

    private static void exigirEntrada(boolean valida) {
        if (!valida) throw new FalhaRegistradora(PARAMETROS_INVALIDOS);
    }

    private record Pedido<T>(T data) { }
    private record Documento(String numeroDocumento, String tipoDocumento) { }
    private record Sacador(String numeroDocumento, String tipoDocumento, String indicadorCnpjBase) { }
    private record Vigencia(LocalDate dataInicioVigencia, LocalDate dataFimVigencia) { }
    private record ParametrosOptIn(Sacador dadosSacador, String abrangenciaAgenda, String frequenciaAgenda, Vigencia vigenciaOptin) { }
    private record DadosInforme(Documento dadosInteressado, String codigoAutorizacao, LocalDate dataAutorizacao,
            ParametrosOptIn parametrosOptIn) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Periodo(LocalDate dataInicialVencimento, LocalDate dataFinalVencimento) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Faixa(BigDecimal valorMinimoDuplicata, BigDecimal valorMaximoDuplicata) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record ParametrosAgenda(Periodo periodoVencimentoDuplicatas, Faixa faixaValorDuplicatas) { }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record DadosAgenda(String idOptin, String aceiteTermosCondicoes, String nomeAgenda,
            String abrangenciaAgenda, Documento identificacaoSacador, ParametrosAgenda parametrosConsulta) { }
}
