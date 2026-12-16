package br.com.duplicataescritural.signataria.registro.optin.api;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import br.com.duplicataescritural.worker.registro.optin.infraestrutura.AgendadorProcessamentoOptIn;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.signataria.registro.optin.api.OptInRdeHttpTests.*;
import static br.com.duplicataescritural.signataria.registro.optin.api.RotasOptIn.*;
import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "signataria.opt-in.processamento.habilitado=true",
        "signataria.opt-in.processamento.polling=50ms"
})
@Import({OptInRdeAgendadorHttpTests.AmbienteDeTeste.class, AgendadorProcessamentoOptIn.class})
@DirtiesContext
class OptInRdeAgendadorHttpTests {
    private static final Duration PRAZO = Duration.ofSeconds(10);
    private static final Duration INTERVALO = Duration.ofMillis(50);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(PRAZO).build();
    private static final JsonMapper JSON = new JsonMapper();

    @LocalServerPort int porta;
    @Autowired SacadorRepository sacadores;
    @Autowired JdbcClient jdbc;

    @DynamicPropertySource
    static void provisionar(DynamicPropertyRegistry registro) {
        provisionarParticipantesECatalogos(registro);
    }

    @Test
    void percorreCicloPorHttpComProcessamentoAutomatico() throws Exception {
        sacadores.saveAllAndFlush(List.of(sacador(SAC, "Empresa Sacadora"), sacador(FILIAL, "Filial")));

        var informe = aceitar("POST", INFORME, FIN, informe());
        var criado = aguardarConclusao(informe, FIN, "OPT_IN");
        var id = criado.path("idUnicosolicitacao").asString();
        assertThat(id).matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
        assertThat(get(informe.location(), SAC, 404).path("status").asInt()).isEqualTo(404);

        var detalhe = rota(DETALHE, id);
        verificarItem(item(lista(SAC), SAC), id, "PENDENTE_APROVACAO");
        verificarItem(get(detalhe, SAC, 200).path("data"), id, "PENDENTE_APROVACAO");
        assertThat(get(detalhe, FILIAL, 404).path("status").asInt()).isEqualTo(404);

        var confirmacao = aceitar("PATCH", rota(ACEITE, id), SAC, ACEITAR);
        var confirmado = aguardarConclusao(confirmacao, SAC, "CONFIRMACAO_OPT_IN");
        assertThat(confirmado.path("idUnicosolicitacao").asString()).isEqualTo(id);
        var listaFinanciador = lista(FIN) + "?cnpjSacador=" + SAC.cnpj();
        verificarItem(item(listaFinanciador, FIN), id, "APROVADO_SACADOR");

        var optOut = aceitar("PATCH", rota(OPT_OUT_SACADOR, id), SAC, null);
        var cancelado = aguardarConclusao(optOut, SAC, "OPT_OUT_SACADOR");
        assertThat(cancelado.path("idUnicosolicitacao").asString()).isEqualTo(id);
        verificarItem(get(detalhe, SAC, 200).path("data"), id, "CANCELADO_SACADOR");
        verificarItem(item(listaFinanciador, FIN), id, "CANCELADO_SACADOR");

        assertThat(item(informe.location(), FIN)).isEqualTo(criado);
        assertThat(item(confirmacao.location(), SAC)).isEqualTo(confirmado);
        assertThat(item(optOut.location(), SAC)).isEqualTo(cancelado);
        verificarAuditoria();
    }

    private Recibo aceitar(String metodo, String caminho, Ator ator, String corpo) throws Exception {
        var resposta = enviar(metodo, caminho, ator, corpo, 202, PRAZO);
        var envelope = JSON.readTree(resposta.body());
        var id = envelope.at("/data/idProcessamento").asString();
        var recebidoEm = envelope.at("/data/dataHoraProcessamento").asString();
        assertThat(id).matches("[A-Za-z0-9_-]{20}");
        assertThat(recebidoEm).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z")
                .isEqualTo(envelope.at("/meta/requestDateTime").asString());
        var location = resposta.headers().firstValue("Location").orElseThrow();
        assertThat(location).isEqualTo(PROCESSAMENTOS + "?idProcessamento=" + id);
        System.out.printf("RDE_AUTO %s %s -> %d %s Location=%s%n", metodo, caminho, resposta.statusCode(),
                resposta.headers().firstValue("Content-Type").orElseThrow(), location);
        return new Recibo(id, location, recebidoEm);
    }

    private JsonNode aguardarConclusao(Recibo recibo, Ator ator, String tipo) throws Exception {
        long limite = System.nanoTime() + PRAZO.toNanos();
        long restante = limite - System.nanoTime();
        while (restante > 0) {
            var resposta = enviar("GET", recibo.location(), ator, null, 200, Duration.ofNanos(restante));
            var item = unico(JSON.readTree(resposta.body()));
            assertThat(item.path("idProcessamento").asString()).isEqualTo(recibo.id());
            assertThat(item.path("dataHoraCriacao").asString()).isEqualTo(recibo.recebidoEm());
            assertThat(item.path("tipoSolicitacao").asString()).isEqualTo(tipo);
            if (!item.path("status").asString().equals("1")) {
                assertThat(item.path("status").asString()).as("processamento %s", item).isEqualTo("4");
                assertThat(item.hasNonNull("dataHoraConclusao")).isTrue();
                assertThat(item.has("resultado")).isFalse();
                System.out.printf("RDE_AUTO GET %s -> %d %s tipo=%s status=%s idOptIn=%s%n", recibo.location(),
                        resposta.statusCode(), resposta.headers().firstValue("Content-Type").orElseThrow(), tipo,
                        item.path("status").asString(), item.path("idUnicosolicitacao").asString());
                return item;
            }
            assertThat(item.has("idUnicosolicitacao")).isFalse();
            assertThat(item.has("dataHoraConclusao")).isFalse();
            assertThat(item.has("resultado")).isFalse();
            restante = limite - System.nanoTime();
            if (restante > 0) Thread.sleep(Duration.ofNanos(Math.min(restante, INTERVALO.toNanos())));
            restante = limite - System.nanoTime();
        }
        throw new AssertionError("Agendador não concluiu " + tipo + " no prazo para " + recibo.location());
    }

    private JsonNode item(String caminho, Ator ator) throws Exception {
        return unico(get(caminho, ator, 200));
    }

    private static JsonNode unico(JsonNode envelope) {
        var dados = envelope.path("data");
        assertThat(dados.isArray()).isTrue();
        assertThat(dados.size()).isEqualTo(1);
        return dados.get(0);
    }

    private static void verificarItem(JsonNode item, String id, String estado) {
        assertThat(item.path("idOptIn").asString()).isEqualTo(id);
        assertThat(item.at("/parametrosOptIn/statusOptIn").asString()).isEqualTo(estado);
        System.out.printf("RDE_AUTO idOptIn=%s statusOptIn=%s%n", id, estado);
    }

    private JsonNode get(String caminho, Ator ator, int status) throws Exception {
        var resposta = enviar("GET", caminho, ator, null, status, PRAZO);
        System.out.printf("RDE_AUTO GET %s -> %d %s%n", caminho, resposta.statusCode(),
                resposta.headers().firstValue("Content-Type").orElseThrow());
        return JSON.readTree(resposta.body());
    }

    private HttpResponse<String> enviar(String metodo, String caminho, Ator ator, String corpo,
            int status, Duration timeout) throws Exception {
        var pedido = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho))
                .timeout(timeout)
                .header("Authorization", "Bearer " + ator.token())
                .header("Accept", "application/problem+json, application/json;q=0.5")
                .method(metodo, corpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(corpo));
        if (corpo != null) pedido.header("Content-Type", "application/json");
        var resposta = HTTP.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(resposta.statusCode()).as("%s %s, resposta %s", metodo, caminho, resposta.body()).isEqualTo(status);
        var mediaType = status < 400 ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_PROBLEM_JSON;
        assertThat(MediaType.parseMediaType(resposta.headers().firstValue("Content-Type").orElseThrow())
                .equalsTypeAndSubtype(mediaType)).isTrue();
        assertThat(resposta.headers().firstValue("Cache-Control")).contains("no-store");
        return resposta;
    }

    private void verificarAuditoria() {
        // O resultado da jornada vem de HTTP. O banco comprova cardinalidade, tentativa e evidência.
        assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.opt_in_rde").query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("""
                SELECT tipo || ':' || estado || ':' || tentativas
                  FROM escrituradora.processamento_opt_in
                """).query(String.class).list())
                .containsExactlyInAnyOrder("INFORME_OPT_IN:CONCLUIDO:1", "CONFIRMACAO:CONCLUIDO:1", "OPT_OUT_SACADOR:CONCLUIDO:1");
        assertThat(jdbc.sql("""
                SELECT p.impedimento_origem
                  FROM escrituradora.processamento_opt_in p
                  JOIN escrituradora.opt_in_rde o ON o.id = p.opt_in_alvo_id
                 WHERE p.tipo = 'OPT_OUT_SACADOR'
                   AND p.impedimento_situacao = 'AUSENCIA_COMPROVADA'
                   AND p.impedimento_referencia_em = p.efetivado_em
                   AND o.cancelamento_efetivado_em = p.efetivado_em
                """).query(String.class).single()).isEqualTo("catalogo-local:fonte-ficticia-0");
    }

    private record Recibo(String id, String location, String recebidoEm) { }

    @TestConfiguration(proxyBeanMethods = false)
    static class AmbienteDeTeste {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgresqlSignataria();
        }

        @Bean
        @Primary
        FonteTempoOperacional tempoControlavel(Clock relogio) {
            return relogio::instant;
        }

        @Bean
        @Primary
        Clock relogioRde() {
            var base = Clock.systemUTC();
            return Clock.offset(base, Duration.between(base.instant(), AGORA));
        }
    }
}
