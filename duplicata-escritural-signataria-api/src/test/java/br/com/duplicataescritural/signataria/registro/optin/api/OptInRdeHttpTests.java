package br.com.duplicataescritural.signataria.registro.optin.api;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.signataria.registro.optin.api.RotasOptIn.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(OptInRdeHttpTests.ConfiguracaoRelogio.class)
class OptInRdeHttpTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

    record Ator(String token, UUID id, String cnpj) { }
    static final Ator FIN = new Ator("F".repeat(48), UUID.randomUUID(), "11222333000181");
    private static final Ator OUTRO = new Ator("O".repeat(48), UUID.randomUUID(), "11444777000161");
    private static final Ator LEGADO = new Ator("L".repeat(48), FIN.id(), null);
    static final Ator SAC = new Ator("S".repeat(48), UUID.randomUUID(), "12ABC34501DE35");
    static final Ator FILIAL = new Ator("B".repeat(48), UUID.randomUUID(), "12ABC34501DF16");
    private static final Ator NUMERICO = new Ator("N".repeat(48), UUID.randomUUID(), "12345678000195");
    static final Instant AGORA = Instant.parse("2026-12-08T15:00:00.123456Z");
    private static final AtomicReference<Instant> RELOGIO = new AtomicReference<>(AGORA);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final JsonMapper JSON = new JsonMapper();
    static final String ACEITAR = """
            {"data":{"aceiteRecusaOptin":"ACEITAR"}}
            """;
    private static final String PREFERIR_PROBLEMA = "application/problem+json, application/json;q=0.5";

    @LocalServerPort int porta;
    @Autowired JdbcClient jdbc;
    @Autowired SacadorRepository sacadores;
    @Autowired ServicoProcessamentoOptIn worker;
    private boolean registrarRecibo;

    @DynamicPropertySource
    static void provisionar(DynamicPropertyRegistry r) {
        provisionarParticipantesECatalogos(r);
        r.add("signataria.opt-in.processamento.habilitado", () -> false);
    }

    static void provisionarParticipantesECatalogos(DynamicPropertyRegistry r) {
        token(r, 0, FIN, "financiador");
        token(r, 1, OUTRO, "financiador");
        token(r, 2, LEGADO, "financiador");
        token(r, 3, SAC, "sacador");
        token(r, 4, FILIAL, "sacador");
        token(r, 5, NUMERICO, "sacador");
        anuencia(r, 0, FIN, SAC, "ANUENCIA", "2026-12-08", "2026-12-10");
        anuencia(r, 1, FIN, SAC, "FUTURA", "2026-12-09", "2026-12-10");
        anuencia(r, 2, FIN, NUMERICO, "DIA", "2026-12-08", "2026-12-08");
        anuencia(r, 3, OUTRO, SAC, "ANUENCIA", "2026-12-08", "2026-12-10");
        anuencia(r, 4, FIN, FILIAL, "ANUENCIA", "2026-12-08", "2026-12-10");
        anuencia(r, 5, FIN, NUMERICO, "BISSEXTO", "2028-02-29", "2028-02-29");
        anuencia(r, 6, FIN, NUMERICO, "ANO", "2026-12-31", "2026-12-31");
        impedimento(r, 0, FIN, "AUSENCIA_COMPROVADA");
        impedimento(r, 1, OUTRO, "IMPEDIMENTO_COMPROVADO");
    }

    @BeforeEach
    void preparar() {
        jdbc.sql("DELETE FROM escrituradora.processamento_opt_in").update();
        jdbc.sql("DELETE FROM escrituradora.opt_in_rde").update();
        sacadores.deleteAllInBatch();
        sacadores.saveAllAndFlush(List.of(sacador(SAC, "Empresa Sacadora"), sacador(FILIAL, "Filial"), sacador(NUMERICO, "Empresa Numérica")));
        RELOGIO.set(AGORA);
    }

    @Test
    void cicloVerticalDoInformeAoOptOutDoSacador() throws Exception {
        registrarRecibo = true;
        var recibo = aceitar("POST", INFORME, FIN, informe());
        var pendente = acompanhar(recibo, FIN);
        assertThat(pendente.get("status").asString()).isEqualTo("1");
        assertThat(pendente.has("dataHoraConclusao")).isFalse();
        assertThat(pendente.has("idUnicosolicitacao")).isFalse();
        assertThat(pendente.has("resultado")).isFalse();
        assertThat(get(lista(SAC), SAC, 200).get("data").size()).isZero();
        var id = concluir(recibo, FIN);
        // Amostra de contrato com participantes fictícios para o relatório da entrega.
        System.out.println("RDE_EXEMPLO_INFORME " + JSON.readTree(informe()));
        System.out.println("RDE_EXEMPLO_PENDENTE " + pendente);
        System.out.println("RDE_EXEMPLO_CONCLUIDO " + acompanhar(recibo, FIN));
        var descoberta = get(lista(SAC), SAC, 200).at("/data/0");
        assertThat(descoberta.get("idOptIn").asString()).isEqualTo(id);
        assertThat(descoberta.get("numeroDocumentoFinanciador").asString()).isEqualTo(FIN.cnpj());
        assertThat(descoberta.has("numeroDocumentoSacador")).isFalse();
        var detalhe = get(rota(DETALHE, id), SAC, 200);
        assertThat(detalhe.at("/data/numeroDocumentoFinan").asString()).isEqualTo(FIN.cnpj());
        assertThat(detalhe.at("/meta/dataHoraProcessamento").asString()).isEqualTo("2026-12-08T15:00:00Z");
        estado(id, SAC, "PENDENTE_APROVACAO");
        var aceite = aceitar("PATCH", rota(ACEITE, id), SAC, ACEITAR);
        get(aceite, FIN, 404);
        get(aceite, FILIAL, 404);
        assertThat(acompanhar(aceite, SAC).has("idUnicosolicitacao")).isFalse();
        assertThat(concluir(aceite, SAC)).isEqualTo(id);
        estado(id, SAC, "APROVADO_SACADOR");
        var item = get(lista(FIN) + "?cnpjSacador=" + SAC.cnpj(), FIN, 200).at("/data/0");
        assertThat(item.at("/parametrosOptIn/statusOptIn").asString()).isEqualTo("APROVADO_SACADOR");
        assertThat(item.at("/parametrosOptIn/vigenciaOptIn/dataInicialVigencia").asString()).isEqualTo("2026-12-08");
        assertThat(item.at("/parametrosOptIn/vigenciaOptIn/dataFinalVigencia").asString()).isEqualTo("2026-12-10");
        assertThat(concluir(aceitar("PATCH", rota(OPT_OUT_SACADOR, id), SAC, null), SAC)).isEqualTo(id);
        estado(id, SAC, "CANCELADO_SACADOR");
        System.out.println("RDE_EXEMPLO_CANCELADO " + get(rota(DETALHE, id), SAC, 200));
        assertThat(get(recibo + "&status=3", FIN, 200).get("data").size()).isZero();
    }

    @Test
    void recusaConcluiEConfirmacaoPosteriorEhRejeitadaPeloWorker() throws Exception {
        var id = criarPendente(FIN, informe());
        var recusa = aceitar("PATCH", rota(ACEITE, id), SAC,
                """
                {"data":{"aceiteRecusaOptin":"RECUSAR","motivoRecusaOptin":"PARAMETROS_INCORRETOS"}}
                """);
        assertThat(concluir(recusa, SAC)).isEqualTo(id);
        rejeitado(aceitar("PATCH", rota(ACEITE, id), SAC, ACEITAR), SAC, "OPERACAO_NAO_PERMITIDA");
        RELOGIO.set(Instant.parse("2027-01-01T00:00:00Z"));
        estado(id, SAC, "RECUSADO_SACADOR");
    }

    @Test
    void bloqueioNaRaizImpedeSacadorMasBeneficiarioPodeCancelar() throws Exception {
        var id = criarPendente(OUTRO, informe(OUTRO, SAC, "ANUENCIA", "2026-12-08", "2026-12-10"));
        concluir(aceitar("PATCH", rota(ACEITE, id), SAC, ACEITAR), SAC);
        rejeitado(aceitar("PATCH", rota(OPT_OUT_SACADOR, id), SAC, null), SAC, "CANCELAMENTO_NAO_PERMITIDO");
        estado(id, SAC, "APROVADO_SACADOR");
        enviar("PATCH", rota(OPT_OUT_FINANCIADOR, id), FIN, null, 404);
        var cancelamento = aceitar("PATCH", rota(OPT_OUT_FINANCIADOR, id), OUTRO, null);
        assertThat(concluir(cancelamento, OUTRO)).isEqualTo(id);
        estado(id, SAC, "CANCELADO_FINANCIADOR");
        get(cancelamento, SAC, 404);
    }

    @Test
    void rejeicaoDeAnuenciaEFalhaTecnicaSaoDistintas() throws Exception {
        rejeitado(aceitar("POST", INFORME, FIN, informe().replace("ANUENCIA", "SEM-EVIDENCIA")), FIN, "ANUENCIA_NAO_VALIDADA");
        var recibo = aceitar("POST", INFORME, FIN, informe());
        jdbc.sql("""
                CREATE FUNCTION escrituradora.rde_falha_teste() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION USING ERRCODE = '23514', MESSAGE = 'detalhe técnico do teste';
                END;
                $$
                """).update();
        jdbc.sql("""
                CREATE TRIGGER rde_falha_teste BEFORE INSERT ON escrituradora.opt_in_rde
                FOR EACH ROW EXECUTE FUNCTION escrituradora.rde_falha_teste()
                """).update();
        try {
            worker.processarProximo();
            var resultado = acompanhar(recibo, FIN);
            assertThat(resultado.at("/resultado/tipo").asString()).isEqualTo("FALHA_TECNICA");
            assertThat(resultado.at("/resultado/motivo").asString()).isEqualTo("PROCESSAMENTO_INDISPONIVEL");
            assertThat(resultado.toString()).doesNotContain("23514", "detalhe técnico");
            assertThat(get(lista(FIN), FIN, 200).get("data").size()).isZero();
        } finally {
            jdbc.sql("DROP TRIGGER rde_falha_teste ON escrituradora.opt_in_rde").update();
            jdbc.sql("DROP FUNCTION escrituradora.rde_falha_teste()").update();
        }
    }

    private String criarPendente(Ator ator, String corpo) throws Exception {
        return concluir(aceitar("POST", INFORME, ator, corpo), ator);
    }

    @Test
    void filtraEstabelecimentoAntesDaPaginacaoEIsolaRecibos() throws Exception {
        var primeiro = aceitar("POST", INFORME, FIN, informe());
        var primeiroId = concluir(primeiro, FIN);
        RELOGIO.set(AGORA.plusSeconds(1));
        var segundoId = criarPendente(FIN, informe());
        var filialId = criarPendente(FIN, informe(FIN, FILIAL, "ANUENCIA", "2026-12-08", "2026-12-10"));
        var terceiro = aceitar("POST", INFORME, OUTRO, informe(OUTRO, SAC, "ANUENCIA", "2026-12-08", "2026-12-10"));
        concluir(terceiro, OUTRO);
        criarPendente(FIN, informe(FIN, NUMERICO, "DIA", "2026-12-08", "2026-12-08"));

        var caminho = lista(FIN);
        var filtrada = get(caminho + "?cnpjSacador=" + SAC.cnpj() + "&tamanhoPagina=1", FIN, 200);
        assertThat(filtrada.at("/data/0/idOptIn").asString()).isEqualTo(segundoId);
        assertThat(filtrada.at("/meta/totalRegistros").asLong()).isEqualTo(2);
        assertThat(filtrada.at("/meta/totalPaginas").asLong()).isEqualTo(2);
        assertThat(get(caminho + "?cnpjSacador=" + SAC.cnpj() + "&tamanhoPagina=1&pagina=2", FIN, 200)
                .at("/data/0/idOptIn").asString()).isEqualTo(primeiroId);
        assertThat(get(caminho + "?pagina=2147483647&tamanhoPagina=100", FIN, 200).get("data").size()).isZero();
        assertThat(get(caminho + primeiro.substring(primeiro.indexOf('?')), FIN, 200).at("/data/0/idOptIn").asString())
                .isEqualTo(primeiroId);
        assertThat(get(caminho + terceiro.substring(terceiro.indexOf('?')), FIN, 200).get("data").size()).isZero();
        assertThat(get(lista(SAC) + primeiro.substring(primeiro.indexOf('?')), SAC, 200).get("data").size()).isZero();
        assertThat(get(caminho + "?cnpjSacador=" + NUMERICO.cnpj(), FIN, 200).get("data").size()).isEqualTo(1);
        assertThat(get(caminho + "?razaoSocialSacador=empresa%20sacadora", FIN, 200).get("data").size()).isEqualTo(2);
        assertThat(get(caminho + "?codigoAutorizacao=ANUENCIA", FIN, 200).get("data").size()).isEqualTo(3);
        assertThat(get(caminho + "?dataFinal=2026-12-10", FIN, 200).get("data").size()).isEqualTo(3);
        assertThat(get(caminho + "?frequencia=SEM_RECORRENCIA", FIN, 200).get("data").size()).isEqualTo(4);
        assertThat(get(caminho + "?abrangencia=ATIVA", FIN, 200).get("data").size()).isEqualTo(4);
        assertThat(get(caminho + "?razaoSocialSacador=Filial&cnpjSacador=" + SAC.cnpj(), FIN, 200).get("data").size()).isZero();
        assertThat(get(lista(FILIAL), FILIAL, 200).at("/data/0/idOptIn").asString()).isEqualTo(filialId);
        assertThat(get(rota(DETALHE, primeiroId), FILIAL, 404))
                .isEqualTo(get(rota(DETALHE, UUID.randomUUID().toString()), FILIAL, 404));
        assertThat(get(primeiro, SAC, 404)).isEqualTo(get(PROCESSAMENTOS + "?idProcessamento=" + "Z".repeat(20), SAC, 404));
        assertThat(get(primeiro, OUTRO, 404))
                .isEqualTo(get(PROCESSAMENTOS + "?idProcessamento=" + "Z".repeat(20), OUTRO, 404));
        get(lista(FILIAL), SAC, 404);
    }

    @Test
    void paginaEContagemCompartilhamSnapshotSobEscritaConcorrente() throws Exception {
        try (var threads = Executors.newSingleThreadExecutor()) {
            var publicacoes = threads.submit(() -> {
                for (int i = 0; i < 6; i++) {
                    criarPendente(FIN, informe());
                }
                return null;
            });
            for (int i = 0; i < 12; i++) {
                var pagina = get(lista(FIN) + "?tamanhoPagina=100&dataFinal=2026-12-10", FIN, 200);
                assertThat(pagina.at("/meta/totalRegistros").asLong()).isEqualTo(pagina.get("data").size());
            }
            publicacoes.get(30, TimeUnit.SECONDS);
        }
        assertThat(get(lista(FIN), FIN, 200).get("data").size()).isEqualTo(6);
    }

    @Test
    void segurancaDistingueCredencialInvalidaPapelEDocumentoRde() throws Exception {
        var ausente = enviar("POST", INFORME, null, informe(), 401);
        assertThat(ausente.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        enviar("POST", INFORME, new Ator("X".repeat(48), null, null), informe(), 401);
        enviar("POST", INFORME, SAC, informe(), 403);
        enviar("POST", INFORME, LEGADO, informe(), 403);
        enviar("POST", INFORME, OUTRO, informe(), 403);
        get(lista(FIN), LEGADO, 403);
        var id = criarPendente(FIN, informe());
        get(rota(DETALHE, id), FIN, 403);
        enviar("PATCH", rota(ACEITE, id), FILIAL, ACEITAR, 404);
        enviar("PUT", rota(ACEITE, id), SAC, ACEITAR, 401);
        jdbc.sql("UPDATE escrituradora.sacador SET habilitado = false WHERE id = :id").param("id", SAC.id()).update();
        get(rota(DETALHE, id), SAC, 403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "{\"data\":{}}", "{\"data\":null}", "{\"data\":{},\"data\":{}}",
            "NUMERO", "EXTRA", "RAIZ", "FREQUENCIA", "HISTORICA", "CPF", "INVALIDA", "SACADOS"})
    void rejeitaInformeInvalido(String caso) throws Exception {
        var corpo = switch (caso) {
            case "NUMERO" -> informe().replace("\"" + FIN.cnpj() + "\"", FIN.cnpj());
            case "EXTRA" -> informe().replace("\"indicadorCnpjBase\"", "\"extra\":\"x\",\"indicadorCnpjBase\"");
            case "RAIZ" -> informe().replace("\"N\"", "\"S\"");
            case "FREQUENCIA" -> informe().replace("SEM_RECORRENCIA", "DIARIA");
            case "HISTORICA" -> informe().replace("ATIVA", "HISTORICA");
            case "CPF" -> informe().replace("\"CNPJ\"", "\"CPF\"");
            case "INVALIDA" -> informe().replace("2026-12-08", "2026-02-29");
            case "SACADOS" -> informe().replace("\"parametrosOptIn\": {", "\"parametrosOptIn\": {\"dadosSacadosAbrangidos\": [],");
            default -> caso;
        };
        enviar("POST", INFORME, FIN, corpo, 400);
    }

    @Test
    void validaCorpoQueryMediaTypeEReferencias() throws Exception {
        var id = criarPendente(FIN, informe());
        for (var corpo : List.of("{\"data\":{\"aceiteRecusaOptin\":\"RECUSAR\"}}",
                "{\"data\":{\"aceiteRecusaOptin\":\"ACEITAR\",\"motivoRecusaOptin\":null}}",
                "{\"data\":{\"aceiteRecusaOptin\":\"ACEITAR\",\"motivoRecusaOptin\":\"NAO_AUTORIZADO\"}}",
                "{\"data\":{\"aceiteRecusaOptin\":true}}")) {
            enviar("PATCH", rota(ACEITE, id), SAC, corpo, 400);
        }
        enviar("PATCH", rota(OPT_OUT_SACADOR, id), SAC, "{}", 400);
        enviar("PATCH", rota(OPT_OUT_FINANCIADOR, id) + "?extra=x", FIN, null, 400);
        for (var query : List.of("pagina=0", "pagina=2147483648", "pagina=99999999999999999999", "tamanhoPagina=101",
                "pagina=1&pagina=1", "inexistente=x", "abrangencia=TODAS")) {
            get(lista(FIN) + "?" + query, FIN, 400);
        }
        get(PROCESSAMENTOS, FIN, 400);
        get(PROCESSAMENTOS + "?idProcessamento=curto", FIN, 400);
        get(rota(DETALHE, "a".repeat(38)), SAC, 400);
        get(rota(DETALHE, "%2e%2e"), SAC, 400);
        responder("POST", INFORME, FIN, informe(), "text/plain", null, 415);
        responder("POST", INFORME, FIN, "parametro=formulario", "application/x-www-form-urlencoded", null, 415);
        responder("GET", lista(FIN), FIN, null, null, "text/html", 406);
    }

    @Test
    void indisponibilidadeDeRecebimentoDevolve503SemRecibo() throws Exception {
        jdbc.sql("""
                CREATE FUNCTION escrituradora.rde_recebimento_teste() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION USING ERRCODE = '40001', MESSAGE = 'falha transitória do teste';
                END;
                $$
                """).update();
        jdbc.sql("""
                CREATE TRIGGER rde_recebimento_teste BEFORE INSERT ON escrituradora.processamento_opt_in
                FOR EACH ROW EXECUTE FUNCTION escrituradora.rde_recebimento_teste()
                """).update();
        try {
            var resposta = enviar("POST", INFORME, FIN, informe(), 503);
            assertThat(resposta.headers().firstValue("Location")).isEmpty();
            assertThat(JSON.readTree(resposta.body()).get("title").asString()).isEqualTo("Serviço indisponível");
        } finally {
            jdbc.sql("DROP TRIGGER rde_recebimento_teste ON escrituradora.processamento_opt_in").update();
            jdbc.sql("DROP FUNCTION escrituradora.rde_recebimento_teste()").update();
        }
    }

    @Test
    void vigenciaFuturaEManifestacaoTempestivaEfetivadaAposJanela() throws Exception {
        var idFuturo = criarPendente(FIN, informe(FIN, SAC, "FUTURA", "2026-12-09", "2026-12-10"));
        concluir(aceitar("PATCH", rota(ACEITE, idFuturo), SAC, ACEITAR), SAC);
        assertThat(get(rota(DETALHE, idFuturo), SAC, 200).at("/data/parametrosOptIn/descricaoStatus").asString())
                .isEqualTo("Aprovado, com vigência futura");
        var id = criarPendente(FIN, informe());
        var tardio = criarPendente(FIN, informe());
        RELOGIO.set(AGORA.plus(Duration.ofHours(24)).minusNanos(1000));
        var aceite = aceitar("PATCH", rota(ACEITE, id), SAC, ACEITAR);
        RELOGIO.set(AGORA.plus(Duration.ofHours(24)));
        assertThat(get(rota(DETALHE, id), SAC, 200).at("/data/parametrosOptIn/descricaoStatus").asString())
                .isEqualTo("Janela de manifestação encerrada");
        assertThat(concluir(aceite, SAC)).isEqualTo(id);
        rejeitado(aceitar("PATCH", rota(ACEITE, tardio), SAC, ACEITAR), SAC, "PRAZO_DE_MANIFESTACAO_ENCERRADO");
        estado(id, SAC, "APROVADO_SACADOR");
    }

    @Test
    void dataInicialIgualAFinalComViradaDeMesAnoEBissexto() throws Exception {
        for (var cenario : List.of(List.of("2026-12-08", "2026-12-09", "DIA"),
                List.of("2026-12-31", "2027-01-01", "ANO"), List.of("2028-02-29", "2028-03-01", "BISSEXTO"))) {
            var data = cenario.getFirst();
            RELOGIO.set(Instant.parse(data + "T15:00:00Z"));
            var id = criarPendente(FIN, informe(FIN, NUMERICO, cenario.get(2), data, data));
            concluir(aceitar("PATCH", rota(ACEITE, id), NUMERICO, ACEITAR), NUMERICO);
            var fim = Instant.parse(cenario.get(1) + "T03:00:00Z");
            RELOGIO.set(fim.minusNanos(1000));
            estado(id, NUMERICO, "APROVADO_SACADOR");
            RELOGIO.set(fim);
            var detalhe = get(rota(DETALHE, id), NUMERICO, 200);
            assertThat(detalhe.at("/data/parametrosOptIn/statusOptIn").asString()).isEqualTo("VENCIDO");
            assertThat(detalhe.at("/data/parametrosOptIn/vigenciaOptIn/dataFinalVigencia").asString()).isEqualTo(data);
        }
    }

    @Test
    void vigenciaHistoricaComHorarioArbitrarioConservaOInstanteEProjecaoCivil() throws Exception {
        var id = criarPendente(FIN, informe());
        jdbc.sql("""
                UPDATE escrituradora.opt_in_rde
                SET inicio_vigencia = TIMESTAMPTZ '2026-12-08T14:31:00Z', anuencia_inicio_vigencia = TIMESTAMPTZ '2026-12-08T14:31:00Z',
                    fim_vigencia = TIMESTAMPTZ '2026-12-10T15:18:00Z', anuencia_fim_vigencia = TIMESTAMPTZ '2026-12-10T15:18:00Z'
                WHERE identificador_externo = :id
                """).param("id", id).update();
        RELOGIO.set(Instant.parse("2026-12-10T15:18:00Z"));
        var detalhe = get(rota(DETALHE, id), SAC, 200);
        assertThat(detalhe.at("/data/parametrosOptIn/vigenciaOptIn/dataFinalVigencia").asString()).isEqualTo("2026-12-10");
        assertThat(detalhe.at("/data/parametrosOptIn/statusOptIn").asString()).isEqualTo("VENCIDO");
        assertThat(get(lista(FIN) + "?dataFinal=2026-12-10", FIN, 200).at("/data/0/idOptIn").asString()).isEqualTo(id);
        assertThat(get(lista(FIN) + "?dataFinal=2026-12-11", FIN, 200).at("/meta/totalRegistros").asLong()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-10T03:00:00Z, 2026-12-09",
        "2026-12-10T03:00:00.000001Z, 2026-12-10",
        "2026-12-11T03:00:00Z, 2026-12-10",
        "2026-12-11T03:00:00.000001Z, 2026-12-11"})
    void filtraDataFinalNosLimitesDeMicrossegundo(String fimExclusivo, String dataCivil) throws Exception {
        var id = criarPendente(FIN, informe());
        jdbc.sql("""
                UPDATE escrituradora.opt_in_rde SET fim_vigencia = :fim, anuencia_fim_vigencia = :fim
                WHERE identificador_externo = :id
                """).param("fim", Instant.parse(fimExclusivo).atOffset(ZoneOffset.UTC)).param("id", id).update();

        var detalhe = get(rota(DETALHE, id), SAC, 200);
        assertThat(detalhe.at("/data/parametrosOptIn/vigenciaOptIn/dataFinalVigencia").asString()).isEqualTo(dataCivil);
        var pagina = get(lista(FIN) + "?dataFinal=2026-12-10", FIN, 200);
        var esperado = dataCivil.equals("2026-12-10") ? 1 : 0;
        assertThat(pagina.get("data").size()).isEqualTo(esperado);
        assertThat(pagina.at("/meta/totalRegistros").asLong()).isEqualTo(esperado);
        var alemDoFim = get(lista(FIN) + "?dataFinal=2026-12-10&pagina=2&tamanhoPagina=1", FIN, 200);
        assertThat(alemDoFim.get("data").size()).isZero();
        assertThat(alemDoFim.at("/meta/totalRegistros").asLong()).isEqualTo(esperado);
    }

    @Test
    void reenvioIgualGeraOutroProtocoloEAceitaEfeitoSeparado() throws Exception {
        var primeiro = aceitar("POST", INFORME, FIN, informe());
        var segundo = aceitar("POST", INFORME, FIN, informe());
        assertThat(segundo).isNotEqualTo(primeiro);
        worker.processarProximo();
        worker.processarProximo();
        assertThat(get(lista(SAC), SAC, 200).get("data").size()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({
        ", 200",
        "application/json, 200",
        "*/*, 200",
        "application/*, 200",
        "'" + PREFERIR_PROBLEMA + "', 200",
        "'application/vnd.exemplo+json, application/json;q=0.5', 200",
        "'application/json;q=0, */*;q=1', 406",
        "application/problem+json, 406",
        "text/html, 406"
    })
    void negociaRepresentacaoNosTresGets(String accept, int status) throws Exception {
        var recibo = aceitar("POST", INFORME, FIN, informe());
        var id = concluir(recibo, FIN);
        assertAll(
                () -> verificarConsultaNegociada(lista(FIN), FIN, accept, status, "/data/0/idOptIn", id),
                () -> verificarConsultaNegociada(rota(DETALHE, id), SAC, accept, status, "/data/idOptIn", id),
                () -> verificarConsultaNegociada(recibo, FIN, accept, status, "/data/0/idUnicosolicitacao", id));
    }

    @Test
    void negociacaoDeComandosRejeitaAntesDePersistirEPreservaRecibos() throws Exception {
        verificarRejeicao406(responder("POST", INFORME, FIN, informe(), "application/json", "text/html", 406));
        assertThat(contarProcessamentos()).isZero();

        var recebido = responder("POST", INFORME, FIN, informe(), "application/json", PREFERIR_PROBLEMA, 202);
        var id = concluir(verificarRecibo(recebido), FIN);

        verificarRejeicao406(responder("PATCH", rota(ACEITE, id), SAC, ACEITAR, "application/json", "application/problem+json", 406));
        verificarRejeicao406(responder("PATCH", rota(OPT_OUT_SACADOR, id), SAC, null, null, "text/html", 406));
        verificarRejeicao406(responder("PATCH", rota(OPT_OUT_FINANCIADOR, id), FIN, null, null, "application/problem+json", 406));
        assertThat(contarProcessamentos()).isEqualTo(1);
        worker.processarProximo();
        estado(id, SAC, "PENDENTE_APROVACAO");

        var aceite = responder("PATCH", rota(ACEITE, id), SAC, ACEITAR, "application/json", PREFERIR_PROBLEMA, 202);
        assertThat(concluir(verificarRecibo(aceite), SAC)).isEqualTo(id);
        estado(id, SAC, "APROVADO_SACADOR");
    }

    @Test
    void acceptMistoPreservaErroDeRecursoAusenteOuAlheio() throws Exception {
        var recibo = aceitar("POST", INFORME, FIN, informe());
        var id = concluir(recibo, FIN);
        var inexistente = rota(DETALHE, UUID.randomUUID().toString());
        var ausente = responder("GET", inexistente, FILIAL, null, null, PREFERIR_PROBLEMA, 404);
        var alheio = responder("GET", rota(DETALHE, id), FILIAL, null, null, PREFERIR_PROBLEMA, 404);
        var processamento = responder("GET", recibo, SAC, null, null, PREFERIR_PROBLEMA, 404);
        assertThat(JSON.readTree(ausente.body())).isEqualTo(JSON.readTree("""
                {"status":404,"title":"Recurso não encontrado"}
                """));
        assertThat(alheio.body()).isEqualTo(ausente.body());
        assertThat(processamento.body()).isEqualTo(ausente.body());
    }

    private void verificarConsultaNegociada(String caminho, Ator ator, String accept, int status,
            String campo, String id) throws Exception {
        var resposta = responder("GET", caminho, ator, null, null, accept, status);
        if (status == 406) {
            verificarRejeicao406(resposta);
        } else {
            assertThat(JSON.readTree(resposta.body()).at(campo).asString()).isEqualTo(id);
        }
    }

    private static void verificarRejeicao406(HttpResponse<String> resposta) {
        assertThat(JSON.readTree(resposta.body())).isEqualTo(JSON.readTree("""
                {"status":406,"title":"Representação não disponível"}
                """));
        assertThat(resposta.headers().firstValue("Location")).isEmpty();
    }

    private long contarProcessamentos() {
        return jdbc.sql("SELECT count(*) FROM escrituradora.processamento_opt_in").query(Long.class).single();
    }

    private String concluir(String recibo, Ator ator) throws Exception {
        worker.processarProximo();
        var resultado = acompanhar(recibo, ator);
        assertThat(resultado.get("status").asString()).isEqualTo("4");
        assertThat(resultado.has("resultado")).isFalse();
        assertThat(resultado.has("dataHoraConclusao")).isTrue();
        var id = resultado.get("idUnicosolicitacao").asString();
        assertThat(id).matches("[a-f0-9-]{36}");
        return id;
    }

    private void rejeitado(String recibo, Ator ator, String motivo) throws Exception {
        worker.processarProximo();
        var resultado = acompanhar(recibo, ator);
        assertThat(resultado.get("status").asString()).isEqualTo("2");
        assertThat(resultado.at("/resultado/tipo").asString()).isEqualTo("REJEICAO_NEGOCIO");
        assertThat(resultado.at("/resultado/motivo").asString()).isEqualTo(motivo);
        assertThat(resultado.has("idUnicosolicitacao")).isFalse();
    }

    private void estado(String id, Ator ator, String esperado) throws Exception {
        assertThat(get(rota(DETALHE, id), ator, 200).at("/data/parametrosOptIn/statusOptIn").asString()).isEqualTo(esperado);
    }

    private String aceitar(String metodo, String caminho, Ator ator, String corpo) throws Exception {
        return verificarRecibo(enviar(metodo, caminho, ator, corpo, 202));
    }

    private String verificarRecibo(HttpResponse<String> resposta) {
        var recibo = JSON.readTree(resposta.body());
        assertThat(recibo.at("/data/idProcessamento").asString()).matches("[A-Za-z0-9_-]{20}");
        assertThat(recibo.at("/data/dataHoraProcessamento").asString()).isEqualTo(recibo.at("/meta/requestDateTime").asString());
        assertThat(recibo.at("/data/dataHoraProcessamento").asString()).matches(".{19}Z");
        var location = resposta.headers().firstValue("Location").orElseThrow();
        assertThat(location).isEqualTo(PROCESSAMENTOS + "?idProcessamento=" + recibo.at("/data/idProcessamento").asString());
        if (registrarRecibo) {
            registrarRecibo = false;
            System.out.println("RDE_EXEMPLO_RECIBO " + recibo);
        }
        return location;
    }

    private JsonNode acompanhar(String caminho, Ator ator) throws Exception {
        return get(caminho, ator, 200).at("/data/0");
    }

    private JsonNode get(String caminho, Ator ator, int status) throws Exception {
        return JSON.readTree(enviar("GET", caminho, ator, null, status).body());
    }

    private HttpResponse<String> enviar(String metodo, String caminho, Ator ator, String corpo, int status) throws Exception {
        return responder(metodo, caminho, ator, corpo, corpo == null ? null : "application/json", null, status);
    }

    private HttpResponse<String> responder(String metodo, String caminho, Ator ator, String corpo,
            String midia, String accept, int status) throws Exception {
        var pedido = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho)).timeout(Duration.ofSeconds(10))
                .method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(corpo));
        if (ator != null) pedido.header("Authorization", "Bearer " + ator.token());
        if (midia != null) pedido.header("Content-Type", midia);
        if (accept != null) pedido.header("Accept", accept);
        var resposta = HTTP.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(resposta.statusCode()).as("%s %s, resposta %s", metodo, caminho, resposta.body()).isEqualTo(status);
        var midiaObtida = resposta.headers().firstValue("Content-Type").orElseThrow();
        var midiaEsperada = status < 400 ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_PROBLEM_JSON;
        assertThat(midiaEsperada.equalsTypeAndSubtype(MediaType.parseMediaType(midiaObtida)))
                .as("%s %s com Accept %s devolveu %s, esperado %s", metodo, caminho, accept, midiaObtida, midiaEsperada)
                .isTrue();
        if (!metodo.equals("PUT")) assertThat(resposta.headers().firstValue("Cache-Control")).contains("no-store");
        return resposta;
    }

    static String lista(Ator ator) { return LISTA.replace("{numeroDocumento}", ator.cnpj()); }

    static String rota(String caminho, String id) { return caminho.replace("{idOptIn}", id); }

    static String informe() { return informe(FIN, SAC, "ANUENCIA", "2026-12-08", "2026-12-10"); }

    private static String informe(Ator fin, Ator sac, String codigo, String inicio, String fim) {
        return """
                {"data":{
                    "dadosInteressado":{"tipoDocumento":"CNPJ","numeroDocumento":"%s"},
                    "codigoAutorizacao":"%s","dataAutorizacao":"2026-12-07",
                    "parametrosOptIn": {
                        "dadosSacador":{"tipoDocumento":"CNPJ","numeroDocumento":"%s","indicadorCnpjBase":"N"},
                        "abrangenciaAgenda":"ATIVA","frequenciaAgenda":"SEM_RECORRENCIA",
                        "vigenciaOptin":{"dataInicioVigencia":"%s","dataFimVigencia":"%s"}
                    }
                }}
                """.formatted(fin.cnpj(), codigo, sac.cnpj(), inicio, fim);
    }

    static Sacador sacador(Ator ator, String nome) {
        return new Sacador(ator.id(), new Cnpj(ator.cnpj()), nome, ExemploEscrituracao.endereco(), LocalDate.of(2025, 1, 1), true);
    }

    private static void token(DynamicPropertyRegistry r, int n, Ator ator, String papel) {
        var p = "signataria.autenticacao-local.tokens[" + n + "].";
        r.add(p + "sha256", () -> {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ator.token().getBytes(StandardCharsets.US_ASCII)));
            } catch (java.security.NoSuchAlgorithmException falha) {
                throw new AssertionError(falha);
            }
        });
        r.add(p + papel + "-id", ator.id()::toString);
        if (papel.equals("financiador") && ator.cnpj() != null) r.add(p + "financiador-cnpj", ator::cnpj);
    }

    private static void anuencia(DynamicPropertyRegistry r, int n, Ator fin, Ator sac, String codigo, String inicio, String fim) {
        var p = "signataria.opt-in.anuencias[" + n + "].";
        r.add(p + "financiador-id", fin.id()::toString);
        r.add(p + "financiador-cnpj", fin::cnpj);
        r.add(p + "sacador-id", sac.id()::toString);
        r.add(p + "sacador-cnpj", sac::cnpj);
        r.add(p + "codigo-autorizacao", () -> codigo);
        r.add(p + "data-autorizacao", () -> "2026-12-07");
        r.add(p + "abrangencia", () -> "AGENDA_ATIVA");
        r.add(p + "inicio-vigencia", () -> LocalDate.parse(inicio).atStartOfDay(ZoneId.of("America/Sao_Paulo")).toInstant().toString());
        r.add(p + "fim-vigencia", () -> LocalDate.parse(fim).plusDays(1).atStartOfDay(ZoneId.of("America/Sao_Paulo")).toInstant().toString());
    }

    private static void impedimento(DynamicPropertyRegistry r, int n, Ator fin, String situacao) {
        var p = "signataria.opt-in.impedimentos[" + n + "].";
        r.add(p + "financiador-id", fin.id()::toString);
        r.add(p + "financiador-cnpj", fin::cnpj);
        r.add(p + "sacador-cnpj-origem", FILIAL::cnpj);
        r.add(p + "situacao", () -> situacao);
        r.add(p + "referencia", () -> "fonte-ficticia-" + n);
        r.add(p + "valido-desde", () -> "2026-12-08T00:00:00Z");
        r.add(p + "valido-ate", () -> "2026-12-11T03:00:00Z");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracaoRelogio {
        @Bean
        @Primary
        FonteTempoOperacional tempoControlavel(Clock relogio) {
            return relogio::instant;
        }

        @Bean
        @Primary
        Clock relogioRde() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instant(), zona); }
                @Override public Instant instant() { return RELOGIO.get(); }
            };
        }
    }
}
