package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.FotografiaSacador;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PapeisOperacionaisHttpTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.1")
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Test
    void apiSemRuntimeKafkaAdmiteComOutboxObrigatoriaERollbackAtomico() throws Exception {
        String token = UUID.randomUUID().toString();
        var sacador = new FotografiaSacador(UUID.randomUUID(), new Cnpj("11222333000181"),
                "Sacador fictício", ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true);
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
        try (var api = iniciar("api", "local",
                "--signataria.escrituracao.kafka.bootstrap-servers=invalido",
                "--signataria.autenticacao-local.tokens[0].sha256=" + hash,
                "--signataria.autenticacao-local.tokens[0].sacador-id=" + sacador.id())) {
            assertThat(api.getBeansOfType(KafkaMessageListenerContainer.class)).isEmpty();
            assertThat(api.getBeansOfType(ProducerFactory.class)).isEmpty();
            assertThat(api.getBeansOfType(RelayEscrituracao.class)).isEmpty();
            assertThat(api.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
            assertThat(get(api, "/v3/api-docs", null).statusCode()).isEqualTo(200);
            assertThat(get(api, "/api/v1/escrituracoes/processamentos/" + UUID.randomUUID(), null).statusCode())
                    .isEqualTo(401);

            var jdbc = api.getBean(JdbcClient.class);
            jdbc.sql("""
                    INSERT INTO escrituradora.sacador VALUES (:id, '11222333000181', 'Sacador fictício',
                      '{"logradouro":"Rua Teste","numero":"1","bairro":"Centro","cep":"01001000",
                        "municipioIbge":"3550308","uf":"SP"}', '2020-01-01', true)
                    """).param("id", sacador.id()).update();
            var admissao = api.getBean(ServicoEscrituracao.class);
            var chave = new ChaveIdempotencia("admissao-api");
            var dados = ExemploEscrituracao.dados();

            jdbc.sql("""
                    ALTER TABLE escrituradora.outbox_escrituracao
                    ADD CONSTRAINT outbox_indisponivel_teste CHECK (false) NOT VALID
                    """).update();
            try {
                assertThatExceptionOfType(DataIntegrityViolationException.class)
                        .isThrownBy(() -> admissao.receber(sacador, chave, dados));
                assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.processamento_escrituracao WHERE sacador_id = :id")
                        .param("id", sacador.id()).query(Long.class).single()).isZero();
            } finally {
                jdbc.sql("ALTER TABLE escrituradora.outbox_escrituracao DROP CONSTRAINT outbox_indisponivel_teste").update();
            }

            var recebido = admissao.receber(sacador, chave, dados);
            assertThat(admissao.receber(sacador, chave, dados).id()).isEqualTo(recebido.id());
            assertThat(jdbc.sql("""
                    SELECT p.recebido_em = o.criado_em AND o.publicado_em IS NULL AND o.reserva IS NULL
                    FROM escrituradora.processamento_escrituracao p
                    JOIN escrituradora.outbox_escrituracao o ON o.processamento_id = p.id
                    WHERE p.id = :id
                    """).param("id", recebido.id()).query(Boolean.class).single()).isTrue();
        }
    }

    @Test
    void workerAtivaProcessamentoEMantemApenasSuperficieOperacionalProtegida() throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(ConfiguracaoKafkaEscrituracao.TOPICO, 1, (short) 1),
                    new NewTopic(ConfiguracaoKafkaEscrituracao.DLT, 1, (short) 1))).all().get(15, TimeUnit.SECONDS);
        }
        var senha = UUID.randomUUID().toString();
        var hash = new BCryptPasswordEncoder().encode(senha);
        var basic = "Basic " + Base64.getEncoder().encodeToString(("operador:" + senha).getBytes(StandardCharsets.UTF_8));
        try (var worker = iniciar("worker", "local,monitoramento",
                "--signataria.escrituracao.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                "--signataria.monitoramento.usuario=operador", "--signataria.monitoramento.senha-hash=" + hash,
                "--springdoc.api-docs.enabled=true", "--springdoc.swagger-ui.enabled=true",
                "--management.endpoints.web.exposure.include=*")) {
            assertThat(worker.getBean(KafkaMessageListenerContainer.class).isRunning()).isTrue();
            assertThat(worker.getBeansOfType(RelayEscrituracao.class)).hasSize(1);
            assertThat(worker.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).hasSize(4);
            assertThat(worker.containsBean("seguranca")).isFalse();
            assertThat(worker.containsBean("rejeicaoDeCaminhoRde")).isFalse();
            assertThat(worker.getBeansOfType(RequestMappingHandlerMapping.class).values().stream()
                    .flatMap(mapeamento -> mapeamento.getHandlerMethods().keySet().stream())
                    .flatMap(rota -> rota.getPatternValues().stream()))
                    .noneMatch(rota -> List.of("/api/", "/agnd/", "/opt/", "/sacador/", "/solicitacao/", "/v3/", "/swagger")
                            .stream().anyMatch(rota::startsWith));
            var saude = get(worker, "/actuator/health", null);
            assertThat(saude.statusCode()).isEqualTo(200);
            assertThat(saude.body()).contains("\"status\":\"UP\"").doesNotContain("\"components\"", "\"details\"");
            assertThat(get(worker, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
            assertThat(get(worker, "/actuator/prometheus", "Bearer ficticio").statusCode()).isEqualTo(401);
            assertThat(get(worker, "/actuator/prometheus", basic).statusCode()).isEqualTo(200);
            for (var caminho : List.of("/actuator/info", "/actuator/metrics", "/actuator/env", "/error",
                    "/v3/api-docs", "/swagger-ui/index.html", "/opt/v1/opt-in")) {
                assertThat(get(worker, caminho, basic).statusCode()).as(caminho).isEqualTo(403);
            }
        }
    }

    @Test
    void rejeitaPilotoLocalSemRecuperacaoMesmoNoPapelApi() {
        assertThatThrownBy(() -> iniciar("api", "local",
                "--signataria.escrituracao.processamento.habilitado=false",
                "--signataria.autenticacao-local.tokens[0].sha256=" + "a".repeat(64),
                "--signataria.autenticacao-local.tokens[0].sacador-id=" + UUID.randomUUID()))
                .hasRootCauseMessage("O piloto Kafka exige a recuperação PostgreSQL da Escrituração ativa");
    }

    private static ConfigurableApplicationContext iniciar(String papel, String perfis, String... extras) {
        var argumentos = new ArrayList<>(List.of(
                "--server.port=0", "--spring.profiles.active=" + perfis, "--signataria.papel=" + papel,
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--signataria.escrituracao.kafka.habilitado=true",
                "--signataria.escrituracao.processamento.habilitado=true",
                "--signataria.opt-in.processamento.habilitado=true",
                "--signataria.agenda.processamento.habilitado=true"));
        for (var extra : extras) {
            // Argumentos repetidos são agregados pelo Spring, inclusive para propriedades escalares.
            argumentos.removeIf(arg -> arg.startsWith(extra.substring(0, extra.indexOf('=') + 1)));
            argumentos.add(extra);
        }
        return new SpringApplicationBuilder(SignatariaApplication.class).run(argumentos.toArray(String[]::new));
    }

    private static HttpResponse<String> get(ConfigurableApplicationContext contexto, String caminho,
            String credencial) throws Exception {
        var porta = contexto.getEnvironment().getRequiredProperty("local.server.port");
        var requisicao = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
                .timeout(Duration.ofSeconds(10));
        if (credencial != null) {
            requisicao.header("Authorization", credencial);
        }
        return HTTP.send(requisicao.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
