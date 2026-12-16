package br.com.duplicataescritural.signataria.registro.optin.api;

import java.io.IOException;
import java.time.temporal.ChronoUnit;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.Filtros;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.signataria.registro.optin.dominio.VigenciaCivilOptIn;
import br.com.duplicataescritural.signataria.seguranca.ParticipanteAutenticado;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static br.com.duplicataescritural.signataria.registro.optin.api.ContratoOptIn.*;
import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.*;

@RestController
@Conditional(PapelOperacional.ComApi.class)
@Profile("local")
@SecurityRequirement(name = "BearerLocal")
@Tag(name = "Opt-in RDE local", description = "Subconjunto da Signatária simulada. Envelopes, erros e temporalidade seguem hipóteses locais.")
@ApiResponse(responseCode = "400", ref = "#/components/responses/RequisicaoRde")
@ApiResponse(responseCode = "401", ref = "#/components/responses/NaoAutenticado")
@ApiResponse(responseCode = "403", ref = "#/components/responses/PapelNegado")
@ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
@ApiResponse(responseCode = "406", ref = "#/components/responses/RepresentacaoRde")
@ApiResponse(responseCode = "500", ref = "#/components/responses/FalhaRde")
@ApiResponse(responseCode = "503", ref = "#/components/responses/IndisponibilidadeRde")
public class OptInController {
    private final ServicoProcessamentoOptIn comandos;
    private final ServicoConsultaOptIn consultas;
    private final FonteTempoOperacional tempo;

    public OptInController(ServicoProcessamentoOptIn comandos, ServicoConsultaOptIn consultas, FonteTempoOperacional tempo) {
        this.comandos = comandos;
        this.consultas = consultas;
        this.tempo = tempo;
    }

    @PostMapping(RotasOptIn.INFORME)
    @Operation(summary = "Informar Opt-in", description = "Financiador provisionado. Recebimento durável e efeito assíncrono.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Informe.class),
                    examples = @ExampleObject(value = """
                        {"data":{"dadosInteressado":{"tipoDocumento":"CNPJ","numeroDocumento":"11222333000181"},
                            "codigoAutorizacao":"OPTIN-DEMO-001","dataAutorizacao":"2026-12-07","parametrosOptIn":{
                            "dadosSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"12ABC34501DE35","indicadorCnpjBase":"N"},
                            "abrangenciaAgenda":"ATIVA","frequenciaAgenda":"SEM_RECORRENCIA",
                            "vigenciaOptin":{"dataInicioVigencia":"2026-12-08","dataFimVigencia":"2026-12-10"}}}}
                        """)))
    @ApiResponse(responseCode = "202", ref = "#/components/responses/ReciboRde")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/MidiaRde")
    public ResponseEntity<Recibo> informar(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        var dados = corpo(pedido, Informe.class).data();
        query(pedido);
        exigir(dados != null && dados.dadosInteressado() != null && dados.parametrosOptIn() != null);
        var interessado = dados.dadosInteressado();
        var parametros = dados.parametrosOptIn();
        var sacador = parametros.dadosSacador();
        var vigencia = parametros.vigenciaOptin();
        exigir(sacador != null && vigencia != null && "CNPJ".equals(interessado.tipoDocumento())
                && "CNPJ".equals(sacador.tipoDocumento()) && "N".equals(sacador.indicadorCnpjBase())
                && "ATIVA".equals(parametros.abrangenciaAgenda()) && "SEM_RECORRENCIA".equals(parametros.frequenciaAgenda()));
        var inicio = data(vigencia.dataInicioVigencia());
        var fim = data(vigencia.dataFimVigencia());
        exigir(!fim.isBefore(inicio));
        var dominio = new ParametrosOptIn(Abrangencia.AGENDA_ATIVA,
                VigenciaCivilOptIn.inicioDoDia(inicio), VigenciaCivilOptIn.fimExclusivo(fim));
        return MapeamentoOptIn.recebido(comandos.receberInforme(ator, cnpj(interessado.numeroDocumento()),
                cnpj(sacador.numeroDocumento()), codigo(dados.codigoAutorizacao()), data(dados.dataAutorizacao()), dominio));
    }

    @GetMapping(RotasOptIn.LISTA)
    @Operation(summary = "Listar Opt-ins por documento próprio",
            description = "Financiador ou Sacador. Página e contagem compartilham o snapshot da resposta.")
    @Parameters({
        @Parameter(name = "pagina", schema = @Schema(type = "integer", minimum = "1", defaultValue = "1")),
        @Parameter(name = "tamanhoPagina", schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
        @Parameter(name = "idProcessamento", schema = @Schema(pattern = PROCESSAMENTO)),
        @Parameter(name = "frequencia", schema = @Schema(allowableValues = "SEM_RECORRENCIA")),
        @Parameter(name = "abrangencia", schema = @Schema(allowableValues = "ATIVA")),
        @Parameter(name = "dataFinal", schema = @Schema(type = "string", format = "date")),
        @Parameter(name = "cnpjSacador", schema = @Schema(pattern = CNPJ)),
        @Parameter(name = "codigoAutorizacao", schema = @Schema(maxLength = 40)),
        @Parameter(name = "razaoSocialSacador", schema = @Schema(maxLength = 150))})
    @ApiResponse(responseCode = "200", description = "Página de Opt-ins",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Lista.class)))
    public ResponseEntity<Lista> listar(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            @Parameter(schema = @Schema(pattern = CNPJ)) @PathVariable String numeroDocumento,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        var query = query(pedido, "pagina", "tamanhoPagina", "idProcessamento", "frequencia", "abrangencia", "dataFinal",
                "cnpjSacador", "codigoAutorizacao", "razaoSocialSacador");
        var frequencia = valor(query, "frequencia");
        var abrangencia = valor(query, "abrangencia");
        exigir((frequencia == null || frequencia.equals("SEM_RECORRENCIA")) && (abrangencia == null || abrangencia.equals("ATIVA")));
        var processamento = valor(query, "idProcessamento");
        var dataFinal = valor(query, "dataFinal");
        var sacador = valor(query, "cnpjSacador");
        var codigo = valor(query, "codigoAutorizacao");
        var razao = valor(query, "razaoSocialSacador");
        if (razao != null) {
            razao = razao.strip();
            exigir(!razao.isEmpty() && razao.codePointCount(0, razao.length()) <= 150 && razao.indexOf(0) < 0);
        }
        var filtros = new Filtros(positivo(valor(query, "pagina"), 1, Integer.MAX_VALUE),
                positivo(valor(query, "tamanhoPagina"), 20, 100),
                processamento == null ? null : referenciaProcessamento(processamento),
                dataFinal == null ? null : data(dataFinal), sacador == null ? null : cnpj(sacador),
                codigo == null ? null : codigo(codigo), razao);
        var pagina = consultas.listar(ator, cnpj(numeroDocumento), filtros);
        var agora = tempo.agora().truncatedTo(ChronoUnit.MICROS);
        var itens = pagina.optIns().stream().map(optIn -> new Item(optIn.dados().financiador().documento().valor(),
                MapeamentoOptIn.referenciaPublicavel(optIn.identificadorExterno().orElseThrow()),
                MapeamentoOptIn.parametros(optIn, agora))).toList();
        var resultado = new Lista(itens, new MetaLista(MapeamentoOptIn.utc(agora), Math.ceilDiv(pagina.total(), filtros.tamanho()),
                filtros.tamanho(), filtros.pagina(), pagina.total()));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(resultado);
    }

    @GetMapping(RotasOptIn.DETALHE)
    @Operation(summary = "Detalhar Opt-in", description = "Somente o Sacador titular.")
    @ApiResponse(responseCode = "200", description = "Detalhe do Opt-in",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Detalhe.class)))
    public ResponseEntity<Detalhe> detalhar(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            @Parameter(schema = @Schema(pattern = OPT_IN)) @PathVariable String idOptIn,
            HttpServletRequest pedido) throws IOException {
        validarConsultaSemCorpo(pedido);
        var optIn = consultas.detalhar(ator, referenciaOptIn(idOptIn));
        var resultado = new Detalhe(new DadosDetalhe(optIn.dados().financiador().documento().valor(),
                MapeamentoOptIn.referenciaPublicavel(optIn.identificadorExterno().orElseThrow()),
                MapeamentoOptIn.parametros(optIn, tempo.agora().truncatedTo(ChronoUnit.MICROS))),
                new MetaDetalhe(MapeamentoOptIn.utc(optIn.informadoEm())));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(resultado);
    }

    @PatchMapping(RotasOptIn.ACEITE)
    @Operation(summary = "Aceitar ou recusar Opt-in", description = "Sacador titular. A decisão é processada de forma assíncrona.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Aceite.class),
                    examples = {
                        @ExampleObject(name = "Confirmação", value = "{\"data\":{\"aceiteRecusaOptin\":\"ACEITAR\"}}"),
                        @ExampleObject(name = "Recusa", value = """
                            {"data":{"aceiteRecusaOptin":"RECUSAR","motivoRecusaOptin":"PARAMETROS_INCORRETOS"}}
                            """)
                    }))
    @ApiResponse(responseCode = "202", ref = "#/components/responses/ReciboRde")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/MidiaRde")
    public ResponseEntity<Recibo> manifestar(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            @Parameter(schema = @Schema(pattern = OPT_IN)) @PathVariable String idOptIn,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        var referencia = referenciaOptIn(idOptIn);
        var dados = corpo(pedido, Aceite.class).data();
        query(pedido);
        exigir(dados != null);
        if ("ACEITAR".equals(dados.aceiteRecusaOptin())) {
            exigir(dados.motivoRecusaOptin() == null);
            return MapeamentoOptIn.recebido(comandos.receberAlteracao(ator, referencia, Tipo.CONFIRMACAO, null));
        }
        var motivo = dados.motivoRecusaOptin();
        exigir("RECUSAR".equals(dados.aceiteRecusaOptin())
                && ("NAO_AUTORIZADO".equals(motivo) || "PARAMETROS_INCORRETOS".equals(motivo)));
        return MapeamentoOptIn.recebido(comandos.receberAlteracao(ator, referencia, Tipo.RECUSA, MotivoRecusa.valueOf(motivo)));
    }

    @PatchMapping(RotasOptIn.OPT_OUT_SACADOR)
    @Operation(summary = "Solicitar Opt-out pelo Sacador", description = "Sacador titular. A evidência de impedimento é avaliada pelo worker.")
    @ApiResponse(responseCode = "202", ref = "#/components/responses/ReciboRde")
    public ResponseEntity<Recibo> optOutSacador(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            @Parameter(schema = @Schema(pattern = OPT_IN)) @PathVariable String idOptIn,
            HttpServletRequest pedido) throws IOException {
        validarConsultaSemCorpo(pedido);
        return MapeamentoOptIn.recebido(comandos.receberAlteracao(ator, referenciaOptIn(idOptIn), Tipo.OPT_OUT_SACADOR, null));
    }

    @PatchMapping(RotasOptIn.OPT_OUT_FINANCIADOR)
    @Operation(summary = "Solicitar Opt-out pelo Financiador", description = "Financiador beneficiário. Efeito assíncrono.")
    @ApiResponse(responseCode = "202", ref = "#/components/responses/ReciboRde")
    public ResponseEntity<Recibo> optOutFinanciador(@Parameter(hidden = true) @AuthenticationPrincipal ParticipanteAutenticado ator,
            @Parameter(schema = @Schema(pattern = OPT_IN)) @PathVariable String idOptIn,
            HttpServletRequest pedido) throws IOException {
        validarConsultaSemCorpo(pedido);
        return MapeamentoOptIn.recebido(comandos.receberAlteracao(ator, referenciaOptIn(idOptIn), Tipo.OPT_OUT_FINANCIADOR, null));
    }

    private static void validarConsultaSemCorpo(HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        query(pedido);
    }
}
