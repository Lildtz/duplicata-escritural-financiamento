package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import java.math.BigDecimal;
import java.time.LocalDate;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GatewayRdeHttpTests {
    private static final String ORIGEM = "http://localhost:8081";
    private static final String FINANCIADOR = "11222333000181";
    private static final String SACADOR = "12ABC34501DE35";
    private static final String PROCESSO = "q7K2fN4mX6DdA9sY3wQp";
    private static final String AGENDA = "c8L3gP5nY7EeB0tZ4xRr";
    private static final String CARTEIRA = "d8L3gP5nY7EeB0tZ4xRr";
    private static final String OPT_IN = "4d7bb724-7098-463f-9cb2-2959be3b481e";
    private static final String IUD = "00000000000000000001";
    private static final String AGENDAS = "/agnd/v1/agenda";
    private static final String ROTA_CARTEIRA = AGENDAS + "/" + AGENDA + "/carteira/" + CARTEIRA;
    private static final String INFORME = "/opt/v2/opt-in/sacador";
    private static final String OPT_OUT = "/opt/v1/financiador/opt-in/" + OPT_IN + "/opt-out";
    private static final String PAGINA = "pagina=1&tamanhoPagina=20";
    private static final String BUSCA_IUD = ROTA_CARTEIRA + "/duplicatas?IdentificadorUnicoDuplicata=" + IUD + "&" + PAGINA;
    private static final String PROCESSAMENTOS = "/solicitacao/v1/processamentos?idProcessamento=" + PROCESSO;
    private static final String RECIBO = """
            {"data":{"idProcessamento":"%s"}}
            """.formatted(PROCESSO);
    private static final String INSTANTE = "2026-12-09T12:00:00Z";
    private static final LocalDate DATA = LocalDate.parse("2026-12-09");
    private static final Paginacao PRIMEIRA = new Paginacao(1, 20);
    private static final String MEDIDAS = """
            {"saldoRemanescente":{"estado":"COMPROVADO","valor":100000000000012.34},
             "principalPago":{"estado":"COMPROVADO","valor":0},
             "principalComprometido":{"estado":"DESCONHECIDO"},
             "principalSobEfeitos":{"estado":"CONTRADITÓRIO"}}
            """;
    private static final String MEDIDAS_LEGADAS = """
            {"saldoRemanescente":{"estado":"DESCONHECIDO"},
             "principalPago":{"estado":"DESCONHECIDO"},
             "principalComprometido":{"estado":"DESCONHECIDO"},
             "principalSobEfeitos":{"estado":"DESCONHECIDO"}}
            """;
    private final RestClient.Builder builder = RestClient.builder().baseUrl(ORIGEM);
    private final MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
    private final GatewayRdeHttp gateway = new GatewayRdeHttp(builder.build());

    @AfterEach
    void verificaChamadas() {
        servidor.verify();
    }

    @Test
    void informaOptInEConsultaReciboSemConfundirProcessamentoComAutorizacao() {
        servidor.expect(requestTo(ORIGEM + "/opt/v2/opt-in/sacador")).andExpect(method(HttpMethod.POST))
                .andExpect(headerDoesNotExist("Idempotency-Key"))
                .andExpect(content().json("""
                        {"data":{"dadosInteressado":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},
                        "codigoAutorizacao":"TESTE","dataAutorizacao":"2026-12-09","parametrosOptIn":{
                        "dadosSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s","indicadorCnpjBase":"N"},
                        "abrangenciaAgenda":"ATIVA","frequenciaAgenda":"SEM_RECORRENCIA",
                        "vigenciaOptin":{"dataInicioVigencia":"2026-12-09","dataFimVigencia":"2026-12-10"}}}}
                        """.formatted(FINANCIADOR, SACADOR)))
                .andRespond(withAccepted().header("Location", PROCESSAMENTOS).contentType(APPLICATION_JSON).body(RECIBO));
        servidor.expect(requestTo(ORIGEM + PROCESSAMENTOS)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"data":[{"idProcessamento":"%s","tipoSolicitacao":"OPT_IN","status":"4",
                        "dataHoraCriacao":"%s","dataHoraConclusao":"%s","idUnicosolicitacao":"%s"}]}
                        """.formatted(PROCESSO, INSTANTE, INSTANTE, OPT_IN), APPLICATION_JSON));

        var recibo = gateway.informarOptIn(new InformeOptIn(FINANCIADOR, SACADOR, "TESTE", DATA, DATA, DATA.plusDays(1)));
        assertThat(recibo.idProcessamento()).isEqualTo(PROCESSO);
        var processamento = gateway.consultarProcessamentoOptIn(recibo.idProcessamento()).orElseThrow();
        assertThat(processamento.estado()).isEqualTo(EstadoComandoOptIn.CONCLUIDO);
        assertThat(processamento.idOptIn()).isEqualTo(OPT_IN);
    }

    @Test
    void consultaOptInsComCnpjCompletoEPreservaMultiplasAutorizacoes() {
        var item = """
                {"idOptIn":"%s","numeroDocumentoFinanciador":"%s","parametrosOptIn":{
                "indicadorCnpjBase":"N","codigoAutorizacao":"TESTE","dataAutorizacao":"2026-12-09",
                "statusOptIn":"APROVADO_SACADOR","vigenciaOptIn":{"dataInicialVigencia":"2026-12-09","dataFinalVigencia":"2026-12-10"}}}
                """;
        servidor.expect(requestTo(ORIGEM + "/opt/v1/opt-in/consulta/" + FINANCIADOR + "?cnpjSacador=" + SACADOR + "&" + PAGINA))
                .andRespond(withSuccess("""
                        {"data":[%s,%s],"meta":{"requestDateTime":"%s","pagina":1,"tamanhoPagina":20,"totalRegistros":2,"totalPaginas":1}}
                        """.formatted(item.formatted(OPT_IN, FINANCIADOR), item.formatted("opt-in-anterior", FINANCIADOR), INSTANTE),
                        APPLICATION_JSON));

        var pagina = gateway.consultarOptIns(FINANCIADOR, SACADOR, PRIMEIRA);
        assertThat(pagina.itens()).extracting(OptIn::idOptIn).containsExactly(OPT_IN, "opt-in-anterior");
        assertThat(pagina.totalRegistros()).isEqualTo(2);
    }

    @Test
    void optOutEnviaPatchSemCorpoEPreservaRejeicaoAssincrona() {
        servidor.expect(requestTo(ORIGEM + "/opt/v1/financiador/opt-in/" + OPT_IN + "/opt-out"))
                .andExpect(method(HttpMethod.PATCH)).andExpect(content().string(""))
                .andRespond(withAccepted().header("Location", PROCESSAMENTOS).contentType(APPLICATION_JSON).body(RECIBO));
        servidor.expect(requestTo(ORIGEM + PROCESSAMENTOS))
                .andRespond(withSuccess("""
                        {"data":[{"idProcessamento":"%s","tipoSolicitacao":"OPT_OUT_FINANCIADOR","status":"2",
                        "dataHoraCriacao":"%s","dataHoraConclusao":"%s",
                        "resultado":{"tipo":"REJEICAO_NEGOCIO","motivo":"VIGENCIA_ENCERRADA"}}]}
                        """.formatted(PROCESSO, INSTANTE, INSTANTE), APPLICATION_JSON));

        var comando = gateway.consultarProcessamentoOptIn(gateway.solicitarOptOut(OPT_IN).idProcessamento()).orElseThrow();
        assertThat(comando.estado()).isEqualTo(EstadoComandoOptIn.REJEITADO);
        assertThat(comando.motivo()).isEqualTo(MotivoComandoOptIn.VIGENCIA_ENCERRADA);
        assertThat(comando.idOptIn()).isNull();
    }

    @Test
    void solicitaEAcompanhaAgendaECorrelacionaReferenciasDaListagemEDoDetalhe() {
        var acompanhamento = AGENDAS + "/processamento/" + PROCESSO;
        servidor.expect(requestTo(ORIGEM + AGENDAS)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"data":{"idOptin":"%s","aceiteTermosCondicoes":"S","nomeAgenda":"Teste",
                        "abrangenciaAgenda":"DUPLICATAS_ATIVAS","identificacaoSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},
                        "parametrosConsulta":{"periodoVencimentoDuplicatas":{"dataInicialVencimento":"2026-12-09"},
                        "faixaValorDuplicatas":{"valorMaximoDuplicata":500.25}}}}
                        """.formatted(OPT_IN, SACADOR), org.springframework.test.json.JsonCompareMode.STRICT))
                .andRespond(withAccepted().header("Location", acompanhamento).contentType(APPLICATION_JSON).body(RECIBO));
        servidor.expect(requestTo(ORIGEM + acompanhamento)).andRespond(withSuccess("""
                {"data":{"idProcessamento":"%s","status":"CONCLUIDO","dataHoraSolicitacao":"%s"},
                "meta":{"dataHoraConsulta":"%s"}}
                """.formatted(PROCESSO, INSTANTE, INSTANTE), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + AGENDAS + "?" + PAGINA)).andRespond(withSuccess("""
                {"data":[{"idAgenda":"%s","idProcessamento":"%s","nomeAgenda":"Teste","status":"DISPONIVEL",
                "dataUltimaAtualizacao":"%s"}],"meta":{"pagina":1,"tamanhoPagina":20,"totalPaginas":1,
                "totalRegistros":1,"dataHoraConsulta":"%s"}}
                """.formatted(AGENDA, PROCESSO, INSTANTE, INSTANTE), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + AGENDAS + "/" + AGENDA + "?" + PAGINA)).andRespond(withSuccess("""
                {"data":{"idProcessamento":"%s","nomeAgenda":"Teste","carteiraRecebiveis":[{"idCarteira":"%s",
                "qtdDuplicatas":"0","documentoSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},"documentosSacado":[]}]},
                "meta":{"pagina":"1","tamanhoPagina":"20","totalPaginas":"1","totalRegistros":"1","dataHoraConsulta":"%s"}}
                """.formatted(PROCESSO, CARTEIRA, SACADOR, INSTANTE), APPLICATION_JSON));

        var recibo = gateway.solicitarAgenda(new SolicitacaoAgenda(OPT_IN, SACADOR, "Teste", true, DATA, null,
                null, new BigDecimal("500.25")));
        assertThat(gateway.consultarProcessamentoAgenda(recibo.idProcessamento()).estado()).isEqualTo(EstadoProcessamentoAgenda.CONCLUIDO);
        var agenda = gateway.listarAgendas(PRIMEIRA).itens().getFirst();
        assertThat(agenda.idProcessamento()).isEqualTo(recibo.idProcessamento());
        var carteira = gateway.consultarAgenda(agenda.idAgenda(), PRIMEIRA).carteiras().itens().getFirst();
        assertThat(carteira.idCarteira()).isEqualTo(CARTEIRA);
        assertThat(carteira.cnpjSacador()).isEqualTo(SACADOR);
    }

    @Test
    void preservaMedidasEAsBasesDaCarteiraDaUnidadeEDaDuplicata() {
        servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA)).andRespond(withSuccess(resumo(MEDIDAS), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + BUSCA_IUD + "&dataVencimento=2026-12-09"))
                .andRespond(withSuccess(duplicata(MEDIDAS, MEDIDAS, VersaoFotografia.VERSIONADA), APPLICATION_JSON));

        var carteira = gateway.consultarCarteira(AGENDA, CARTEIRA);
        assertThat(carteira.valorNominalTotal()).isEqualByComparingTo("300.12");
        assertThat(carteira.medidas().saldoRemanescente().valor()).isEqualByComparingTo("100000000000012.34");
        assertThat(carteira.medidas().principalPago().valor()).isEqualByComparingTo("0");
        assertThat(carteira.medidas().principalComprometido()).isEqualTo(new Medida(EstadoMedida.DESCONHECIDO, null));
        assertThat(carteira.medidas().principalSobEfeitos()).isEqualTo(new Medida(EstadoMedida.CONTRADITORIO, null));
        var busca = gateway.consultarDuplicata(AGENDA, CARTEIRA, IUD, DATA, PRIMEIRA);
        var duplicata = busca.duplicatas().itens().getFirst();
        assertThat(duplicata.iud()).isEqualTo(IUD);
        assertThat(duplicata.valorFace()).isEqualByComparingTo("100.11");
        assertThat(duplicata.unidade().valorNominalTotal()).isEqualByComparingTo("200.12");
        assertThat(busca.fotografia()).isEqualTo(carteira.fotografia());
    }

    @Test
    void preservaPaginasVaziasDeSelecaoEPolling() {
        servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA + "/duplicatas?IdentificadorUnicoDuplicata=" + IUD
                        + "&pagina=2&tamanhoPagina=20"))
                .andRespond(withSuccess("""
                        {"data":[],"meta":{"pagina":2,"tamanhoPagina":20,"totalRegistros":1,"totalPaginas":1,
                        "referenciaRecebiveisEm":"%s","dataHoraConsulta":"%s","fotografiaFinanceira":"LEGADA"}}
                        """.formatted(INSTANTE, INSTANTE), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + PROCESSAMENTOS)).andRespond(withSuccess("{\"data\":[]}", APPLICATION_JSON));

        var busca = gateway.consultarDuplicata(AGENDA, CARTEIRA, IUD, null, new Paginacao(2, 20));
        assertThat(busca.duplicatas().itens()).isEmpty();
        assertThat(busca.duplicatas().totalRegistros()).isEqualTo(1);
        assertThat(busca.fotografia().versao()).isEqualTo(VersaoFotografia.LEGADA);
        assertThat(gateway.consultarProcessamentoOptIn(PROCESSO)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"401,AUTENTICACAO_REJEITADA", "403,ACESSO_NEGADO", "404,RECURSO_NAO_ENCONTRADO",
            "500,ERRO_REMOTO", "503,INDISPONIVEL"})
    void classificaFalhaHttpSemCorpo(int status, FalhaRegistradora.Motivo motivo) {
        servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA))
                .andRespond(withStatus(HttpStatus.valueOf(status)).body("detalhe remoto"));
        assertThatThrownBy(() -> gateway.consultarCarteira(AGENDA, CARTEIRA))
                .isInstanceOfSatisfying(FalhaRegistradora.class, falha -> {
                    assertThat(falha.motivo()).isEqualTo(motivo);
                    assertThat(falha.resultadoIndeterminado()).isFalse();
                    assertThat(falha.getMessage()).doesNotContain("detalhe remoto");
                });
    }

    @ParameterizedTest
    @CsvSource({"POST,400,PARAMETROS_INVALIDOS,false", "PATCH,401,AUTENTICACAO_REJEITADA,false",
            "POST,403,ACESSO_NEGADO,false", "PATCH,404,RECURSO_NAO_ENCONTRADO,false",
            "PATCH,406,RESPOSTA_INCOMPATIVEL,false", "POST,415,RESPOSTA_INCOMPATIVEL,false",
            "PATCH,415,RESPOSTA_INCOMPATIVEL,true", "POST,408,RESPOSTA_INCOMPATIVEL,true",
            "PATCH,409,CONFLITO,true", "POST,422,PARAMETROS_INVALIDOS,true", "PATCH,429,RESPOSTA_INCOMPATIVEL,true"})
    void aplicaCertezaDeRejeicaoSomenteAosCodigosPrevistosParaOComando(
            String metodo, int status, FalhaRegistradora.Motivo motivo, boolean indeterminado) {
        boolean informe = metodo.equals("POST");
        servidor.expect(requestTo(ORIGEM + (informe ? INFORME : OPT_OUT))).andExpect(method(HttpMethod.valueOf(metodo)))
                .andRespond(withStatus(HttpStatus.valueOf(status)));
        assertThatThrownBy(() -> {
            if (informe) {
                gateway.informarOptIn(new InformeOptIn(FINANCIADOR, SACADOR, "TESTE", DATA, DATA, DATA));
            } else {
                gateway.solicitarOptOut(OPT_IN);
            }
        }).isInstanceOfSatisfying(FalhaRegistradora.class, falha -> {
            assertThat(falha.motivo()).isEqualTo(motivo);
            assertThat(falha.resultadoIndeterminado()).isEqualTo(indeterminado);
        });
    }

    @Test
    void reciboComLocationDeOutraOrigemDeixaComandoIndeterminado() {
        servidor.expect(requestTo(ORIGEM + "/opt/v1/financiador/opt-in/" + OPT_IN + "/opt-out"))
                .andRespond(withAccepted().header("Location", "http://localhost:8082" + PROCESSAMENTOS)
                        .contentType(APPLICATION_JSON).body(RECIBO));
        assertThatThrownBy(() -> gateway.solicitarOptOut(OPT_IN))
                .isInstanceOfSatisfying(FalhaRegistradora.class, falha -> {
                    assertThat(falha.motivo()).isEqualTo(RESPOSTA_INCOMPATIVEL);
                    assertThat(falha.resultadoIndeterminado()).isTrue();
                });
    }

    @Test
    void recusaMedidaAusenteComValorEValorComprovadoTextual() {
        for (String medidas : new String[]{MEDIDAS.replace("\"DESCONHECIDO\"", "\"DESCONHECIDO\",\"valor\":0"),
                MEDIDAS.replace("100000000000012.34", "\"100000000000012.34\"")}) {
            servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA)).andRespond(withSuccess(resumo(medidas), APPLICATION_JSON));
        }
        for (int chamada = 0; chamada < 2; chamada++) {
            assertThatThrownBy(() -> gateway.consultarCarteira(AGENDA, CARTEIRA))
                    .isInstanceOfSatisfying(FalhaRegistradora.class,
                            falha -> assertThat(falha.motivo()).isEqualTo(RESPOSTA_INCOMPATIVEL));
        }
    }

    @Test
    void aceitaFotografiaLegadaComMedidasDesconhecidas() {
        servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA))
                .andRespond(withSuccess(resumo(MEDIDAS_LEGADAS, VersaoFotografia.LEGADA), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + BUSCA_IUD))
                .andRespond(withSuccess(duplicata(MEDIDAS_LEGADAS, MEDIDAS_LEGADAS, VersaoFotografia.LEGADA), APPLICATION_JSON));

        var desconhecida = new Medida(EstadoMedida.DESCONHECIDO, null);
        var medidas = new MedidasFinanceiras(desconhecida, desconhecida, desconhecida, desconhecida);
        assertThat(gateway.consultarCarteira(AGENDA, CARTEIRA).medidas()).isEqualTo(medidas);
        var item = gateway.consultarDuplicata(AGENDA, CARTEIRA, IUD, null, PRIMEIRA).duplicatas().itens().getFirst();
        assertThat(item.unidade().medidas()).isEqualTo(medidas);
        assertThat(item.medidas()).isEqualTo(medidas);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"estado\":\"COMPROVADO\",\"valor\":0}", "{\"estado\":\"CONTRADITÓRIO\"}"})
    void recusaMedidaIncompativelComFotografiaLegadaEmCadaNivel(String medida) {
        var invalidas = MEDIDAS_LEGADAS.replace("\"saldoRemanescente\":{\"estado\":\"DESCONHECIDO\"}", "\"saldoRemanescente\":" + medida);
        servidor.expect(requestTo(ORIGEM + ROTA_CARTEIRA))
                .andRespond(withSuccess(resumo(invalidas, VersaoFotografia.LEGADA), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + BUSCA_IUD))
                .andRespond(withSuccess(duplicata(invalidas, MEDIDAS_LEGADAS, VersaoFotografia.LEGADA), APPLICATION_JSON));
        servidor.expect(requestTo(ORIGEM + BUSCA_IUD))
                .andRespond(withSuccess(duplicata(MEDIDAS_LEGADAS, invalidas, VersaoFotografia.LEGADA), APPLICATION_JSON));

        assertThatThrownBy(() -> gateway.consultarCarteira(AGENDA, CARTEIRA))
                .isInstanceOfSatisfying(FalhaRegistradora.class, falha -> assertThat(falha.motivo()).isEqualTo(RESPOSTA_INCOMPATIVEL));
        for (int chamada = 0; chamada < 2; chamada++) {
            assertThatThrownBy(() -> gateway.consultarDuplicata(AGENDA, CARTEIRA, IUD, null, PRIMEIRA))
                    .isInstanceOfSatisfying(FalhaRegistradora.class, falha -> assertThat(falha.motivo()).isEqualTo(RESPOSTA_INCOMPATIVEL));
        }
    }

    private static String resumo(String medidas) {
        return resumo(medidas, VersaoFotografia.VERSIONADA);
    }

    private static String resumo(String medidas, VersaoFotografia versao) {
        return """
                {"data":{"idAgenda":"%s","idCarteira":"%s","carteiraRecebiveis":{
                "identificacaoSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},"detalhesCarteiraRecebiveis":{
                "quantidadeDuplicatas":3,"quantidadeUnidadesRepresentadas":2,"valorNominalTotal":300.12,"medidasFinanceiras":%s}}},
                "meta":{"referenciaRecebiveisEm":"%s","dataHoraConsulta":"%s","fotografiaFinanceira":"%s"}}
                """.formatted(AGENDA, CARTEIRA, SACADOR, medidas, INSTANTE, INSTANTE, versao);
    }

    private static String duplicata(String medidasUnidade, String medidasDuplicata, VersaoFotografia versao) {
        return """
                {"data":[{"identificacaoSacado":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},
                "unidadeDuplicata":{"dataVencimento":"2026-12-09","quantidadeDuplicatas":2,"valorNominalTotal":200.12,"medidasFinanceiras":%s},
                "duplicatas":{"informacoesEmissao":{"identificadorUnicoDuplicata":"%s","dataVencimento":"2026-12-09","valorFace":100.11},
                "medidasFinanceiras":%s}}],"meta":{"pagina":1,"tamanhoPagina":20,"totalRegistros":1,"totalPaginas":1,
                "referenciaRecebiveisEm":"%s","dataHoraConsulta":"%s","fotografiaFinanceira":"%s"}}
                """.formatted(SACADOR, medidasUnidade, IUD, medidasDuplicata, INSTANTE, INSTANTE, versao);
    }
}
