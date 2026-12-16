package br.com.duplicataescritural.worker;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.util.ClassUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class WorkerOperacionalHttpTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

    @Test
    void executaVarredurasEProtegeSuperficieOperacionalSemClasspathDaApi() throws Exception {
        var senha = UUID.randomUUID().toString();
        var hash = new BCryptPasswordEncoder().encode(senha);
        var basic = "Basic " + Base64.getEncoder().encodeToString(("operador:" + senha).getBytes(StandardCharsets.UTF_8));
        try (var worker = new SpringApplicationBuilder(SignatariaWorkerApplication.class).run(
                "--server.port=0", "--spring.profiles.active=local,monitoramento",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--signataria.escrituracao.processamento.habilitado=true", "--signataria.opt-in.processamento.habilitado=true",
                "--signataria.agenda.processamento.habilitado=true",
                "--signataria.monitoramento.usuario=operador", "--signataria.monitoramento.senha-hash=" + hash,
                "--management.endpoints.web.exposure.include=*"); var http = HttpClient.newHttpClient()) {
            assertThat(worker.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).hasSize(3);
            for (var tipo : List.of("br.com.duplicataescritural.signataria.escrituracao.api.EscrituracaoController",
                    "br.com.duplicataescritural.signataria.seguranca.FiltroTokenLocal",
                    "org.springdoc.core.configuration.SpringDocConfiguration")) {
                assertThat(ClassUtils.isPresent(tipo, worker.getClassLoader())).as(tipo).isFalse();
            }
            for (var grupo : List.of("", "/readiness", "/liveness")) {
                var saude = get(http, worker, "/actuator/health" + grupo, null);
                assertThat(saude.statusCode()).isEqualTo(200);
                assertThat(saude.body()).contains("\"status\":\"UP\"").doesNotContain("\"components\"", "\"details\"");
            }
            assertThat(get(http, worker, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
            assertThat(get(http, worker, "/actuator/prometheus", "Bearer ficticio").statusCode()).isEqualTo(401);
            assertThat(get(http, worker, "/actuator/prometheus", basic).statusCode()).isEqualTo(200);
            for (var caminho : List.of("/actuator/info", "/actuator/metrics", "/actuator/env", "/error",
                    "/v3/api-docs", "/swagger-ui/index.html", "/opt/v1/opt-in")) {
                assertThat(get(http, worker, caminho, basic).statusCode()).as(caminho).isEqualTo(403);
            }
        }
    }

    private static HttpResponse<String> get(HttpClient http, ConfigurableApplicationContext contexto,
            String caminho, String credencial) throws Exception {
        var porta = contexto.getEnvironment().getRequiredProperty("local.server.port");
        var requisicao = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
                .timeout(Duration.ofSeconds(10));
        if (credencial != null) requisicao.header("Authorization", credencial);
        return http.send(requisicao.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
