package br.com.duplicataescritural.signataria.registro.agenda.api;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ServicoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static br.com.duplicataescritural.signataria.registro.agenda.api.ContratoAgenda.*;
import static br.com.duplicataescritural.signataria.registro.agenda.api.ContratoCarteira.*;
import static br.com.duplicataescritural.signataria.registro.agenda.api.RotasAgenda.*;
import static br.com.duplicataescritural.signataria.registro.api.PadroesRde.*;

@RestController
@Conditional(PapelOperacional.ComApi.class)
@Profile("local")
@SecurityRequirement(name = "BearerLocal")
@Tag(name = "Agenda Online RDE local", description = "Subconjunto ativo da Signatária simulada.")
@ApiResponse(responseCode = "400", ref = "#/components/responses/RequisicaoRde")
@ApiResponse(responseCode = "401", ref = "#/components/responses/NaoAutenticado")
@ApiResponse(responseCode = "403", ref = "#/components/responses/PapelNegado")
@ApiResponse(responseCode = "406", ref = "#/components/responses/RepresentacaoRde")
@ApiResponse(responseCode = "500", ref = "#/components/responses/FalhaRde")
@ApiResponse(responseCode = "503", ref = "#/components/responses/IndisponibilidadeRde")
public class AgendaController {
    private final ServicoAgenda agendas;
    private final Clock relogio;

    public AgendaController(ServicoAgenda agendas, Clock relogio) {
        this.agendas = agendas;
        this.relogio = relogio;
    }

    @PostMapping(AGENDAS)
    @Operation(summary = "Solicitar Agenda Online ativa", description = """
            Financiador beneficiário, com Opt-in original vigente e aceite dos termos. O recebimento é durável.
            Uma nova solicitação cria um novo comando. Opt-in próprio sem autorização vigente retorna 403.
            """)
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = SolicitacaoAgenda.class),
                    examples = @ExampleObject(name = "Limite inicial de vencimento e valor máximo", value = """
                        {"data":{"idOptin":"4d7bb724-7098-463f-9cb2-2959be3b481e","aceiteTermosCondicoes":"S",
                            "nomeAgenda":"Agenda de dezembro","abrangenciaAgenda":"DUPLICATAS_ATIVAS",
                            "identificacaoSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"12ABC34501DE35"},
                            "parametrosConsulta":{"periodoVencimentoDuplicatas":{"dataInicialVencimento":"2026-12-18"},
                                "faixaValorDuplicatas":{"valorMaximoDuplicata":500.25}}}}
                        """)))
    @ApiResponse(responseCode = "202", description = "Comando gravado para processamento assíncrono.",
            headers = {
                @Header(name = "Location", description = "Caminho para consultar o próprio processamento.",
                        schema = @Schema(example = "/agnd/v1/agenda/processamento/q7K2fN4mX6DdA9sY3wQp")),
                @Header(name = "Cache-Control", schema = @Schema(example = "no-store"))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReciboAgenda.class)))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
    @ApiResponse(responseCode = "415", ref = "#/components/responses/MidiaRde")
    public ResponseEntity<ReciboAgenda> solicitar(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        query(pedido);
        var entrada = corpoComNumeros(pedido, SolicitacaoAgenda.class).data();
        exigir(entrada != null && entrada.idOptin() != null && entrada.idOptin().matches(UUID_PUBLICO));
        var processo = agendas.solicitar(financiador(ator), referenciaOptIn(entrada.idOptin()), parametros(entrada));
        var referencia = processo.referencias().processamento();
        return ResponseEntity.accepted()
                .header("Location", pedido.getContextPath() + ACOMPANHAMENTO.replace("{idProcessamento}", referencia))
                .contentType(MediaType.APPLICATION_JSON).body(new ReciboAgenda(new IdentificadorProcessamento(referencia)));
    }

    @GetMapping(ACOMPANHAMENTO)
    @Operation(summary = "Consultar processamento próprio", description = """
            Acompanhamento administrativo, inclusive após a perda da concessão. Retorna PROCESSANDO, CONCLUIDO ou ERRO.
            Rejeição e falha definitiva aparecem como ERRO, sem o diagnóstico interno ou identificador da Agenda.
            """)
    @ApiResponse(responseCode = "200", description = "Estado do processamento",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AcompanhamentoAgenda.class)))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
    public ResponseEntity<AcompanhamentoAgenda> acompanhar(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO))
            @PathVariable String idProcessamento, HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        query(pedido);
        var processo = agendas.consultarProcessamento(financiador(ator), referenciaProcessamento(idProcessamento))
                .orElseThrow(AgendaController::naoEncontrado);
        var estado = switch (processo.estado()) {
            case PENDENTE, EM_EXECUCAO -> EstadoProcessamento.PROCESSANDO;
            case CONCLUIDO -> EstadoProcessamento.CONCLUIDO;
            case REJEITADO, FALHA_DEFINITIVA -> EstadoProcessamento.ERRO;
        };
        return json(new AcompanhamentoAgenda(new DadosProcessamentoAgenda(idProcessamento, estado, utc(processo.recebidoEm())),
                new MetaConsultaAgenda(utc(relogio.instant()))));
    }

    @GetMapping(AGENDAS)
    @Operation(summary = "Listar Agendas autorizadas", description = """
            Inclui Agendas em processamento ou disponíveis com concessão original vigente. Revalida o acesso a cada página.
            Ordenação por recebimento decrescente, com desempate estável. Página além do fim retorna data vazio.
            """)
    @Parameters({
        @Parameter(name = "pagina", schema = @Schema(type = "integer", minimum = "1", defaultValue = "1")),
        @Parameter(name = "tamanhoPagina", schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))})
    @ApiResponse(responseCode = "200", description = "Página de Agendas autorizadas",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ListaAgendas.class)))
    public ResponseEntity<ListaAgendas> listar(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            HttpServletRequest pedido) throws IOException {
        var paginacao = paginacao(pedido);
        var resultado = agendas.listar(financiador(ator), paginacao.pagina(), paginacao.tamanho());
        var paginas = Math.ceilDiv(resultado.total(), paginacao.tamanho());
        return json(new ListaAgendas(resultado.agendas().stream().map(AgendaController::item).toList(),
                paginacao.links(urlLocal(pedido, AGENDAS), paginas),
                new MetaListaAgenda(paginacao.tamanho(), paginacao.pagina(), resultado.total(), paginas, utc(relogio.instant()))));
    }

    @GetMapping(DETALHE)
    @Operation(summary = "Consultar detalhe da Agenda disponível", description = """
            Exige autorização vigente pelo Opt-in original. A Carteira lógica pertence ao CNPJ completo da Agenda.
            A quantidade e os documentos dos Sacados provêm da fotografia materializada.
            """)
    @Parameters({
        @Parameter(name = "pagina", schema = @Schema(type = "integer", minimum = "1", defaultValue = "1")),
        @Parameter(name = "tamanhoPagina", schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))})
    @ApiResponse(responseCode = "200", description = "Detalhe da Agenda e página da Carteira lógica",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DetalheAgenda.class)))
    @ApiResponse(responseCode = "404", description = "Agenda inexistente, alheia, indisponível ou sem concessão vigente.",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(ref = "#/components/schemas/ErroSeguranca")))
    public ResponseEntity<DetalheAgenda> detalhar(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO))
            @PathVariable String idAgenda, HttpServletRequest pedido) throws IOException {
        var paginacao = paginacao(pedido);
        var titular = financiador(ator);
        var referencia = referenciaProcessamento(idAgenda);
        ServicoAgenda.Detalhe detalhe;
        try {
            detalhe = agendas.detalhar(titular, referencia).orElseThrow(AgendaController::naoEncontrado);
        } catch (AcessoOptIn expiradoOuRevogado) {
            throw naoEncontrado();
        }
        var processo = detalhe.agenda();
        var parametros = processo.parametros();
        var carteira = new CarteiraAgenda(processo.referencias().carteira(), Long.toString(detalhe.carteira().quantidade()),
                new DocumentoAgenda("CNPJ", processo.sacador().cnpj().valor()),
                detalhe.carteira().sacados().stream().map(cnpj -> new DocumentoAgenda("CNPJ", cnpj.valor())).toList());
        var paginaCarteira = paginacao.pagina() == 1 ? List.of(carteira) : List.<CarteiraAgenda>of();
        var dados = new DadosDetalheAgenda(processo.referencias().processamento(), parametros.termosAceitos(),
                ParametrosDetalheAgenda.de(parametros.vencimentoDe(), parametros.vencimentoAte(),
                        parametros.valorFaceDe(), parametros.valorFaceAte()), parametros.nome(), paginaCarteira);
        return json(new DetalheAgenda(dados, paginacao.links(urlLocal(pedido, AGENDAS + "/" + referencia), 1),
                new MetaDetalheAgenda(Integer.toString(paginacao.tamanho()), Integer.toString(paginacao.pagina()),
                        "1", "1", utc(relogio.instant()))));
    }

    @GetMapping(CARTEIRA)
    @Operation(summary = "Consultar a Carteira materializada", description = """
            Subconjunto local inspirado no § 8.2.4 do Manual B3. Totais da Carteira inteira na fotografia.
            As medidas financeiras têm bases locais e podem estar desconhecidas ou contraditórias.
            """)
    @ApiResponse(responseCode = "200", description = "Carteira autorizada, inclusive com insuficiência financeira legítima.",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ConsultaCarteiraHttp.class)))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
    public ResponseEntity<ConsultaCarteiraHttp> consultarCarteira(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO)) @PathVariable String idAgenda,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO)) @PathVariable String idCarteira,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        query(pedido);
        var consulta = consultarCarteira(ator, idAgenda, idCarteira, Optional.empty());
        var nominal = consulta.nominal();
        var detalhes = new DetalhesCarteira(nominal.quantidadeDuplicatas(), nominal.quantidadeUnidadesRepresentadas(),
                nominal.valorNominalTotal(), MedidasCarteira.de(consulta.financeira().totais()));
        var dados = new DadosCarteira(idAgenda, idCarteira,
                new CarteiraRecebiveis(new DocumentoAgenda("CNPJ", nominal.sacador().valor()), detalhes));
        var links = new LinksAgenda(urlLocal(pedido, caminhoCarteira(CARTEIRA, idAgenda, idCarteira)), null, null, null, null);
        var meta = new MetaCarteira(nominal.referenciaRecebiveisEm().toString(), utc(relogio.instant()),
                VersaoFotografia.de(consulta.financeira()));
        return json(new ConsultaCarteiraHttp(dados, links, meta));
    }

    @GetMapping(DUPLICATAS_CARTEIRA)
    @Operation(summary = "Consultar Duplicata da Carteira por IUD", description = """
            Subconjunto local inspirado no § 8.2.5 do Manual B3. A busca exata retorna até um item.
            Sem correspondência, os totais de paginação são zero e há apenas o link self.
            Página além do fim mantém os totais da seleção. Os montantes da Unidade abrangem todos os seus membros na fotografia.
            """)
    @Parameters({
        @Parameter(name = FILTRO_IUD, required = true, schema = @Schema(type = "string", pattern = IUD)),
        @Parameter(name = "dataVencimento", schema = @Schema(type = "string", format = "date")),
        @Parameter(name = "pagina", schema = @Schema(type = "integer", minimum = "1", defaultValue = "1")),
        @Parameter(name = "tamanhoPagina", schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20"))})
    @ApiResponse(responseCode = "200", description = "Página da seleção autorizada, que pode estar vazia.",
            headers = @Header(name = "Cache-Control", schema = @Schema(example = "no-store")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ConsultaDuplicatasCarteira.class)))
    @ApiResponse(responseCode = "404", ref = "#/components/responses/RecursoRde")
    public ResponseEntity<ConsultaDuplicatasCarteira> consultarDuplicatas(
            @Parameter(hidden = true) @AuthenticationPrincipal FinanciadorAutenticado ator,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO)) @PathVariable String idAgenda,
            @Parameter(schema = @Schema(pattern = PROCESSAMENTO)) @PathVariable String idCarteira,
            HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        var query = query(pedido, FILTRO_IUD, "dataVencimento", "pagina", "tamanhoPagina");
        var iud = valor(query, FILTRO_IUD);
        exigir(iud != null && iud.matches(IUD));
        var vencimento = dataOpcional(valor(query, "dataVencimento"));
        var paginacao = paginacao(query);
        var consulta = consultarCarteira(ator, idAgenda, idCarteira, Optional.of(iud));
        var selecao = consulta.duplicata().filter(item -> vencimento == null || vencimento.equals(item.item().unidade().vencimento()));
        int total = selecao.isPresent() ? 1 : 0;
        var dados = paginacao.pagina() == 1 ? selecao.stream().map(ItemDuplicataCarteira::de).toList()
                : List.<ItemDuplicataCarteira>of();
        var filtros = FILTRO_IUD + "=" + iud + "&" + (vencimento == null ? "" : "dataVencimento=" + vencimento + "&");
        var links = paginacao.links(urlLocal(pedido, caminhoCarteira(DUPLICATAS_CARTEIRA, idAgenda, idCarteira)), total, filtros);
        var meta = new MetaDuplicatasCarteira(paginacao.pagina(), paginacao.tamanho(), total, total,
                consulta.nominal().referenciaRecebiveisEm().toString(), utc(relogio.instant()),
                VersaoFotografia.de(consulta.financeira()));
        return json(new ConsultaDuplicatasCarteira(dados, links, meta));
    }

    private ServicoAgenda.ConsultaCarteira consultarCarteira(FinanciadorAutenticado ator, String idAgenda,
            String idCarteira, Optional<String> iud) {
        var titular = financiador(ator);
        var agenda = referenciaProcessamento(idAgenda);
        var carteira = referenciaProcessamento(idCarteira);
        try {
            return agendas.consultarCarteira(titular, agenda, carteira, iud).orElseThrow(AgendaController::naoEncontrado);
        } catch (AcessoOptIn expiradoOuRevogado) {
            throw naoEncontrado();
        }
    }

    private static String caminhoCarteira(String rota, String idAgenda, String idCarteira) {
        return rota.replace("{idAgenda}", idAgenda).replace("{idCarteira}", idCarteira);
    }

    private static ParametrosAgenda parametros(EntradaAgenda entrada) {
        var sacador = entrada.identificacaoSacador();
        var nome = entrada.nomeAgenda();
        exigir(sacador != null && (sacador.tipoDocumento() == null || "CNPJ".equals(sacador.tipoDocumento()))
                && nome != null && nome.codePointCount(0, nome.length()) <= 100 && nome.indexOf(0) < 0
                && "S".equals(entrada.aceiteTermosCondicoes()) && "DUPLICATAS_ATIVAS".equals(entrada.abrangenciaAgenda()));
        var consulta = entrada.parametrosConsulta();
        var periodo = consulta == null ? null : consulta.periodoVencimentoDuplicatas();
        var faixa = consulta == null ? null : consulta.faixaValorDuplicatas();
        try {
            return new ParametrosAgenda(cnpj(sacador.numeroDocumento()), nome, Abrangencia.AGENDA_ATIVA, true,
                    periodo == null ? null : dataOpcional(periodo.dataInicialVencimento()),
                    periodo == null ? null : dataOpcional(periodo.dataFinalVencimento()),
                    faixa == null ? null : faixa.valorMinimoDuplicata(), faixa == null ? null : faixa.valorMaximoDuplicata());
        } catch (IllegalArgumentException invalido) {
            throw new Rejeicao(HttpStatus.BAD_REQUEST);
        }
    }

    private static LocalDate dataOpcional(String limite) {
        return limite == null ? null : data(limite);
    }

    private static ItemListaAgenda item(ProcessamentoAgenda processo) {
        var concluida = processo.estado() == ProcessamentoAgenda.Estado.CONCLUIDO;
        var criada = utc(processo.recebidoEm());
        var atualizada = concluida ? utc(processo.finalizadoEm()) : criada;
        return new ItemListaAgenda(processo.referencias().agenda(), processo.parametros().nome(),
                concluida ? EstadoAgenda.DISPONIVEL : EstadoAgenda.EM_PROCESSAMENTO, "ONLINE", atualizada, "B3",
                processo.referencias().processamento(), false, criada, atualizada, processo.parametros().termosAceitos(),
                "DUPLICATAS_ATIVAS");
    }

    private static Financiador financiador(FinanciadorAutenticado ator) {
        if (ator == null || ator.documento().isEmpty()) {
            throw new Rejeicao(HttpStatus.FORBIDDEN);
        }
        return new Financiador(ator.id(), ator.documento().orElseThrow());
    }

    private static Paginacao paginacao(HttpServletRequest pedido) throws IOException {
        aceitarJson(pedido);
        semCorpo(pedido);
        return paginacao(query(pedido, "pagina", "tamanhoPagina"));
    }

    private static Paginacao paginacao(Map<String, String[]> query) {
        return new Paginacao(positivo(valor(query, "pagina"), 1, Integer.MAX_VALUE),
                positivo(valor(query, "tamanhoPagina"), 20, 100));
    }

    private static String urlLocal(HttpServletRequest pedido, String caminho) {
        return "http://localhost:" + pedido.getLocalPort() + pedido.getContextPath() + caminho;
    }

    private record Paginacao(int pagina, int tamanho) {
        LinksAgenda links(String caminho, int totalPaginas) {
            return links(caminho, totalPaginas, "");
        }

        LinksAgenda links(String caminho, int totalPaginas, String filtros) {
            var url = caminho + "?" + filtros;
            return new LinksAgenda(link(url, pagina), totalPaginas > 0 ? link(url, 1) : null,
                    pagina > 1 && totalPaginas > 0 ? link(url, Math.min(pagina - 1, totalPaginas)) : null,
                    pagina < totalPaginas ? link(url, pagina + 1) : null,
                    totalPaginas > 0 ? link(url, totalPaginas) : null);
        }

        private String link(String url, int indice) {
            return url + "pagina=" + indice + "&tamanhoPagina=" + tamanho;
        }
    }

    private static String utc(Instant instante) {
        return instante.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static Rejeicao naoEncontrado() {
        return new Rejeicao(HttpStatus.NOT_FOUND);
    }

    private static <T> ResponseEntity<T> json(T resposta) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(resposta);
    }
}
