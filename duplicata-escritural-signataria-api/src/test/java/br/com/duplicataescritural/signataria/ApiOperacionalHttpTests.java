package br.com.duplicataescritural.signataria;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.FotografiaSacador;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.util.ClassUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class ApiOperacionalHttpTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();


    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Test
    void apiSemRuntimeKafkaAdmiteComOutboxObrigatoriaERollbackAtomico() throws Exception {
        String token = UUID.randomUUID().toString();
        var sacador = new FotografiaSacador(UUID.randomUUID(), new Cnpj("11222333000181"),
                "Sacador fictício", ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true);
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
        try (var api = iniciar(
                "--signataria.escrituracao.kafka.bootstrap-servers=invalido",
                "--signataria.autenticacao-local.tokens[0].sha256=" + hash,
                "--signataria.autenticacao-local.tokens[0].sacador-id=" + sacador.id())) {
            assertThat(api.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
            assertThat(ClassUtils.isPresent("org.springframework.kafka.core.KafkaTemplate", api.getClassLoader())).isFalse();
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
    void rejeitaPilotoLocalSemRecuperacaoMesmoNoPapelApi() {
        assertThatThrownBy(() -> iniciar(
                "--signataria.escrituracao.processamento.habilitado=false",
                "--signataria.autenticacao-local.tokens[0].sha256=" + "a".repeat(64),
                "--signataria.autenticacao-local.tokens[0].sacador-id=" + UUID.randomUUID()))
                .hasRootCauseMessage("O piloto Kafka exige a recuperação PostgreSQL da Escrituração ativa");
    }

    private static ConfigurableApplicationContext iniciar(String... extras) {
        var argumentos = new ArrayList<>(List.of(
                "--server.port=0", "--spring.profiles.active=local",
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
