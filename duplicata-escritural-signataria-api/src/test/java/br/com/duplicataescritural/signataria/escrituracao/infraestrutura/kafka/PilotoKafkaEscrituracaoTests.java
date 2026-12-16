package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.FotografiaSacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.OutboxEscrituracao;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.signataria.escrituracao.infraestrutura.kafka.ConfiguracaoKafkaEscrituracao.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "signataria.escrituracao.kafka.habilitado=true",
        "signataria.escrituracao.kafka.polling=1h",
        "signataria.escrituracao.processamento.habilitado=true",
        "signataria.escrituracao.processamento.polling=1h"
})
class PilotoKafkaEscrituracaoTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.1")
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    private static final UUID SACADOR = UUID.randomUUID();
    private static final String TOKEN = token();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Duration LIMITE = Duration.ofSeconds(25);

    @LocalServerPort int porta;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired OutboxEscrituracao outbox;
    @Autowired RelayEscrituracao relay;
    @Autowired ServicoEscrituracao admissao;
    @Autowired PlatformTransactionManager transacoes;
    @Autowired DataSource conexoes;
    @Autowired MeterRegistry metricas;
    @MockitoSpyBean ServicoProcessamentoEscrituracao worker;
    @MockitoSpyBean TransporteEscrituracaoKafka transporte;
    @MockitoSpyBean FonteTempoOperacional tempo;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry propriedades) throws Exception {
        try (var admin = admin()) {
            admin.createTopics(List.of(new NewTopic(TOPICO, 1, (short) 1), new NewTopic(DLT, 1, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(TOKEN.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        propriedades.add("signataria.autenticacao-local.tokens[0].sha256", () -> hash);
        propriedades.add("signataria.autenticacao-local.tokens[0].sacador-id", SACADOR::toString);
        propriedades.add("signataria.escrituracao.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @BeforeEach
    void preparar() {
        jdbc.sql("DELETE FROM escrituradora.outbox_escrituracao").update();
        jdbc.sql("DELETE FROM escrituradora.processamento_escrituracao").update();
        jdbc.sql("DELETE FROM escrituradora.duplicata").update();
        jdbc.sql("""
                INSERT INTO escrituradora.sacador VALUES (:id, '11222333000181', 'Sacador fictício',
                  '{"logradouro":"Rua Teste","numero":"1","bairro":"Centro","cep":"01001000",
                    "municipioIbge":"3550308","uf":"SP"}', '2020-01-01', true)
                ON CONFLICT DO NOTHING
                """).param("id", SACADOR).update();
    }

    @Test
    void rollbackDaAdmissaoDesfazComandoEOutboxEConflitoConcorrentePreservaUmRecibo() throws Exception {
        var fotografia = new FotografiaSacador(SACADOR, new Cnpj("11222333000181"),
                "Sacador fictício", ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true);
        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            admissao.receber(fotografia, new ChaveIdempotencia("rollback"), ExemploEscrituracao.dados());
            status.setRollbackOnly();
        });
        assertThat(contar("processamento_escrituracao")).isZero();
        assertThat(contar("outbox_escrituracao")).isZero();

        UUID vencedor;
        try (var concorrentes = Executors.newVirtualThreadPerTaskExecutor()) {
            var pronto = new CountDownLatch(1);
            var primeiro = concorrentes.submit(() -> { pronto.await(); return post("mesma-chave"); });
            var segundo = concorrentes.submit(() -> { pronto.await(); return post("mesma-chave"); });
            pronto.countDown();
            vencedor = primeiro.get(15, TimeUnit.SECONDS);
            assertThat(segundo.get(15, TimeUnit.SECONDS)).isEqualTo(vencedor);
        }
        assertThat(contar("processamento_escrituracao")).isEqualTo(1);
        assertThat(contar("outbox_escrituracao")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT processamento_id FROM escrituradora.outbox_escrituracao")
                .query(UUID.class).single()).isEqualTo(vencedor);
        assertThat(jdbc.sql("""
                SELECT p.recebido_em = p.proxima_execucao_em AND p.recebido_em = o.criado_em
                FROM escrituradora.processamento_escrituracao p
                JOIN escrituradora.outbox_escrituracao o ON o.processamento_id = p.id
                WHERE p.id = :id
                """).param("id", vencedor).query(Boolean.class).single()).isTrue();
    }

    @Test
    void relayEConsumidorConcluemEscrituracaoSemVarredura() throws Exception {
        clearInvocations(worker);
        var particao = new TopicPartition(TOPICO, 0);
        long antes = fim(particao);
        UUID id = post("fluxo-relay-consumidor");

        relay.publicarPendentes();

        assertThat(publicada(id)).isTrue();
        long publicado = fim(particao);
        assertThat(publicado).isEqualTo(antes + 1);
        await().atMost(LIMITE).untilAsserted(() -> assertThat(offset(particao)).isEqualTo(publicado));
        assertThat(obter(id)).isEqualTo("CONCLUIDO");
        assertThat(tentativas(id)).isEqualTo(1);
        assertThat(contar("duplicata")).isEqualTo(1);
        verify(worker).processarDisparo(id);
        verify(worker, never()).processarProximo();
    }

    @Test
    void falhaDeAcessoAoPostgresqlMantemOffsetParaReentregaSemDlt() throws Exception {
        UUID id = post("falha-de-acesso-postgresql");
        var particaoDlt = new TopicPartition(DLT, 0);
        long fimDlt = fim(particaoDlt);
        var reentregas = metricas.counter("signataria.escrituracao.kafka.consumo", "resultado", "reentrega");
        double antes = reentregas.count();
        RecordMetadata disparo;
        try (var bloqueio = conexoes.getConnection(); var comando = bloqueio.createStatement()) {
            bloqueio.setAutoCommit(false);
            comando.execute("LOCK TABLE escrituradora.processamento_escrituracao IN ACCESS EXCLUSIVE MODE");
            try {
                disparo = disparar(id);
                // O timeout transacional dispara enquanto a reserva por ID aguarda o lock real.
                await().atMost(LIMITE).untilAsserted(() -> assertThat(reentregas.count()).isGreaterThan(antes));
                assertThat(offset(disparo)).isLessThanOrEqualTo(disparo.offset());
                assertThat(fim(particaoDlt)).isEqualTo(fimDlt);
            } finally {
                bloqueio.rollback();
            }
        }

        esperarOffset(disparo);
        assertThat(obter(id)).isEqualTo("CONCLUIDO");
        assertThat(tentativas(id)).isEqualTo(1);
        assertThat(contar("duplicata")).isEqualTo(1);
        assertThat(fim(particaoDlt)).isEqualTo(fimDlt);
    }

    @Test
    void relayEVarreduraConcorremComUmUnicoEfeito() throws Exception {
        UUID id = post("concorrencia-disparos");
        try (var concorrentes = Executors.newVirtualThreadPerTaskExecutor()) {
            var pronto = new CountDownLatch(1);
            var relayEmCurso = concorrentes.submit(() -> { pronto.await(); relay.publicarPendentes(); return null; });
            var varredura = concorrentes.submit(() -> { pronto.await(); worker.processarProximo(); return null; });
            pronto.countDown();
            relayEmCurso.get(15, TimeUnit.SECONDS);
            varredura.get(15, TimeUnit.SECONDS);
        }
        assertThat(publicada(id)).isTrue();
        var particao = new TopicPartition(TOPICO, 0);
        long fim = fim(particao);
        await().atMost(LIMITE).untilAsserted(() -> assertThat(offset(particao)).isGreaterThanOrEqualTo(fim));
        assertThat(obter(id)).isEqualTo("CONCLUIDO");
        assertThat(tentativas(id)).isEqualTo(1);
        assertThat(contar("duplicata")).isEqualTo(1);
    }

    @Test
    void republicaAposAckSemMarcacaoEFencingProtegeReservaAtual() throws Exception {
        UUID id = post("republicacao");
        var antiga = outbox.reservar(Duration.ofSeconds(30)).orElseThrow();
        assertThat(antiga.id()).isEqualTo(id);

        // O broker confirma o envio, mas o relay cai antes de gravar publicado_em.
        var primeiro = disparar(id);
        esperarOffset(primeiro);
        assertThat(publicada(id)).isFalse();

        expirarReserva(id);
        var atual = outbox.reservar(Duration.ofSeconds(30)).orElseThrow();
        assertThat(atual.token()).isNotEqualTo(antiga.token());
        assertThat(outbox.confirmar(antiga)).isFalse();
        var segundo = disparar(id);
        assertThat(outbox.confirmar(atual)).isTrue();
        esperarOffset(segundo);

        assertThat(obter(id)).isEqualTo("CONCLUIDO");
        assertThat(tentativas(id)).isEqualTo(1);
        assertThat(contar("duplicata")).isEqualTo(1);
        outbox.expurgar(Duration.ofDays(7), 1);
        assertThat(contar("outbox_escrituracao")).isEqualTo(1);
        jdbc.sql("""
                UPDATE escrituradora.outbox_escrituracao SET publicado_em = clock_timestamp() - interval '8 days'
                WHERE processamento_id = :id
                """).param("id", id).update();
        outbox.expurgar(Duration.ofDays(7), 1);
        assertThat(contar("outbox_escrituracao")).isZero();
    }

    @Test
    void confirmacaoAposAckAmostraOTempoDepoisDeEsperarPeloLock() throws Exception {
        UUID id = post("ack-espera-lock");
        var reserva = outbox.reservar(Duration.ofSeconds(30)).orElseThrow();
        esperarOffset(disparar(id));

        try (var concorrente = Executors.newSingleThreadExecutor()) {
            var confirmacao = new TransactionTemplate(transacoes).execute(status -> {
                jdbc.sql("SELECT processamento_id FROM escrituradora.outbox_escrituracao WHERE processamento_id = :id FOR UPDATE")
                        .param("id", id).query(UUID.class).single();
                var bloqueador = jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
                var pendente = concorrente.submit(() -> outbox.confirmar(reserva));
                await().pollInSameThread().atMost(Duration.ofSeconds(5)).until(() -> jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity WHERE :pid = ANY(pg_blocking_pids(pid))
                        )
                        """).param("pid", bloqueador).query(Boolean.class).single());
                expirarReserva(id);
                return pendente;
            });
            assertThat(confirmacao.get(5, TimeUnit.SECONDS)).isFalse();
        }

        assertThat(publicada(id)).isFalse();
        assertThat(jdbc.sql("SELECT reserva FROM escrituradora.outbox_escrituracao WHERE processamento_id = :id")
                .param("id", id).query(UUID.class).single()).isEqualTo(reserva.token());
    }

    @Test
    void fonteIndisponivelAposAckPreservaReservaEPermiteRepublicacao() throws Exception {
        UUID id = post("ack-sem-fonte-temporal");
        var falhar = new AtomicBoolean();
        var threadRelay = Thread.currentThread();
        doAnswer(chamada -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            chamada.callRealMethod();
            falhar.set(true);
            return null;
        }).doCallRealMethod().when(transporte).publicar(eq(TOPICO), eq(id.toString()), anyString());
        doAnswer(chamada -> {
            if (Thread.currentThread() == threadRelay && falhar.getAndSet(false)) {
                throw new TransientDataAccessResourceException("Fonte temporal indisponível");
            }
            return chamada.callRealMethod();
        }).when(tempo).agora();
        var particao = new TopicPartition(TOPICO, 0);
        var falhas = metricas.counter("signataria.escrituracao.outbox.publicacao", "resultado", "falha");
        long fimAntes = fim(particao);
        double falhasAntes = falhas.count();

        relay.publicarPendentes();

        assertThat(falhas.count()).isEqualTo(falhasAntes + 1);
        assertThat(fim(particao)).isEqualTo(fimAntes + 1);
        assertThat(publicada(id)).isFalse();
        assertThat(outbox.reservar(Duration.ofSeconds(30))).isEmpty();

        expirarReserva(id);
        relay.publicarPendentes();

        assertThat(publicada(id)).isTrue();
        assertThat(fim(particao)).isEqualTo(fimAntes + 2);
        await().atMost(LIMITE).untilAsserted(() -> assertThat(offset(particao)).isEqualTo(fimAntes + 2));
        assertThat(tentativas(id)).isOne();
        assertThat(contar("duplicata")).isOne();
    }

    @Test
    void medeIdadeDaPendenciaComHoraDoPostgresql() throws Exception {
        UUID id = post("idade-pendencia");
        var criadoEm = jdbc.sql("""
                UPDATE escrituradora.outbox_escrituracao SET criado_em = clock_timestamp() - interval '2 days'
                WHERE processamento_id = :id RETURNING criado_em
                """).param("id", id).query(OffsetDateTime.class).single().toInstant();
        var inicio = agoraBanco();

        relay.publicarPendentes();

        var fim = agoraBanco();
        assertThat(metricas.get("signataria.escrituracao.outbox.pendentes").gauge().value()).isEqualTo(1);
        assertThat(metricas.get("signataria.escrituracao.outbox.idade_pendente_segundos").gauge().value())
                .isBetween((double) Duration.between(criadoEm, inicio).toSeconds(),
                        (double) Duration.between(criadoEm, fim).toSeconds());
        await().atMost(LIMITE).untilAsserted(() -> assertThat(obter(id)).isEqualTo("CONCLUIDO"));
        relay.publicarPendentes();
        assertThat(metricas.get("signataria.escrituracao.outbox.idade_pendente_segundos").gauge().value()).isZero();
    }

    @Test
    void commitPostgresqlAntesDoOffsetReentregaSemNovoEfeito() throws Exception {
        UUID id = post("perda-offset");
        var entregas = new AtomicInteger();
        var commit = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        doAnswer(chamada -> {
            boolean processado = (boolean) chamada.callRealMethod();
            if (entregas.incrementAndGet() == 1) {
                commit.countDown();
                if (!liberar.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Expirou a janela de teste");
                throw new IllegalStateException("Queda simulada antes de confirmar offset");
            }
            return processado;
        }).when(worker).processarDisparo(id);

        var mensagem = disparar(id);
        try {
            assertThat(commit.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(obter(id)).isEqualTo("CONCLUIDO");
            assertThat(offset(mensagem)).isLessThanOrEqualTo(mensagem.offset());
        } finally {
            liberar.countDown();
        }
        esperarOffset(mensagem);
        assertThat(entregas.get()).isGreaterThanOrEqualTo(2);
        assertThat(tentativas(id)).isEqualTo(1);
        assertThat(contar("duplicata")).isEqualTo(1);
    }

    @Test
    void dltSanitizadaRecebeDiagnosticoAntesDaConfirmacaoDoOffset() throws Exception {
        var tentativas = new AtomicInteger();
        var entrou = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        doAnswer(chamada -> {
            if (tentativas.incrementAndGet() == 1) {
                entrou.countDown();
                if (!liberar.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Expirou a janela de teste");
                throw new IllegalStateException("DLT sem ACK na primeira tentativa");
            }
            return chamada.callRealMethod();
        }).when(transporte).publicar(eq(DLT), anyString(), anyString());
        var registro = enviar(TOPICO, "chave-original-descartavel", "{\"segredo\":\"corpo-original-descartavel\"}");
        try {
            assertThat(entrou.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(offset(registro)).isLessThanOrEqualTo(registro.offset());
        } finally {
            liberar.countDown();
        }
        esperarOffset(registro);
        assertThat(tentativas.get()).isGreaterThanOrEqualTo(2);

        var particao = new TopicPartition(DLT, registro.partition());
        try (var leitor = new KafkaConsumer<>(Map.of("bootstrap.servers", KAFKA.getBootstrapServers(),
                "enable.auto.commit", false), new StringDeserializer(), new StringDeserializer())) {
            leitor.assign(List.of(particao));
            leitor.seekToBeginning(List.of(particao));
            var diagnostico = await().atMost(LIMITE).until(
                    () -> {
                        for (var item : leitor.poll(Duration.ofMillis(300))) {
                            if (item.key().equals(registro.partition() + ":" + registro.offset())) return item;
                        }
                        return null;
                    }, java.util.Objects::nonNull);
            assertThat(diagnostico.value()).contains("MENSAGEM_INVALIDA_OU_INCOMPATIVEL")
                    .doesNotContain("chave-original-descartavel", "corpo-original-descartavel");
            assertThat(diagnostico.headers()).isEmpty();
        }
    }

    @Test
    void brokerIndisponivelPreservaRestERecuperacaoSqlEOutboxPendente() throws Exception {
        var docker = KAFKA.getDockerClient();
        docker.pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            UUID id = post("sem-broker");
            relay.publicarPendentes();
            assertThat(obter(id)).isEqualTo("PENDENTE");
            worker.processarProximo();
            assertThat(obter(id)).isEqualTo("CONCLUIDO");
            assertThat(publicada(id)).isFalse();
            outbox.expurgar(Duration.ofDays(7), 100);
            assertThat(contar("outbox_escrituracao")).isEqualTo(1);
        } finally {
            docker.unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
    }

    private UUID post(String chave) throws Exception {
        String corpo = """
                {"sacado":{"cnpj":"12ABC34501DE35","nome":"Sacado fictício","domicilio":{"logradouro":"Rua Teste",
                "numero":"1","bairro":"Centro","cep":"01001000","municipioIbge":"3550308","uf":"SP"}},
                "tipoDuplicata":"MERCANTIL","numeroDuplicata":"DUP-KAFKA","numeroFatura":"FAT-KAFKA","numeroParcela":1,
                "dataFaturamento":"2024-01-10","dataVencimento":"2027-12-31","valorFatura":100,"valorDuplicata":100,
                "documentoFiscal":{"tipo":"NFE","numero":"123","serie":"1"}}
                """;
        var resposta = HTTP.send(HttpRequest.newBuilder(uri("/api/v1/escrituracoes/manuais"))
                .header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", chave)
                .header("Content-Type", "application/json").timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(resposta.statusCode()).isEqualTo(202);
        return UUID.fromString(json.readTree(resposta.body()).path("idProcessamento").asString());
    }

    private String obter(UUID id) throws Exception {
        var resposta = HTTP.send(HttpRequest.newBuilder(uri("/api/v1/escrituracoes/processamentos/" + id))
                .header("Authorization", "Bearer " + TOKEN).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(resposta.statusCode()).isEqualTo(200);
        return json.readTree(resposta.body()).path("status").asString();
    }

    private URI uri(String caminho) { return URI.create("http://127.0.0.1:" + porta + caminho); }

    private long contar(String tabela) {
        return jdbc.sql("SELECT count(*) FROM escrituradora." + tabela).query(Long.class).single();
    }

    private int tentativas(UUID id) {
        return jdbc.sql("SELECT tentativas FROM escrituradora.processamento_escrituracao WHERE id = :id")
                .param("id", id).query(Integer.class).single();
    }

    private boolean publicada(UUID id) {
        return jdbc.sql("SELECT publicado_em IS NOT NULL FROM escrituradora.outbox_escrituracao WHERE processamento_id = :id")
                .param("id", id).query(Boolean.class).single();
    }

    private void expirarReserva(UUID id) {
        jdbc.sql("""
                UPDATE escrituradora.outbox_escrituracao SET reserva_expira_em = clock_timestamp()
                WHERE processamento_id = :id AND reserva IS NOT NULL
                """).param("id", id).update();
    }

    private Instant agoraBanco() {
        return jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
    }

    private static long offset(RecordMetadata registro) throws Exception {
        return offset(new TopicPartition(registro.topic(), registro.partition()));
    }

    private static long offset(TopicPartition particao) throws Exception {
        try (var admin = admin()) {
            var posicao = admin.listConsumerGroupOffsets(GRUPO).partitionsToOffsetAndMetadata()
                    .get(8, TimeUnit.SECONDS).get(particao);
            return posicao == null ? 0 : posicao.offset();
        }
    }

    private static long fim(TopicPartition particao) throws Exception {
        try (var admin = admin()) {
            return admin.listOffsets(Map.of(particao, OffsetSpec.latest())).all().get(8, TimeUnit.SECONDS).get(particao).offset();
        }
    }

    private static void esperarOffset(RecordMetadata registro) {
        await().atMost(LIMITE).untilAsserted(() -> assertThat(offset(registro)).isGreaterThan(registro.offset()));
    }

    private static RecordMetadata disparar(UUID id) throws Exception {
        return enviar(TOPICO, id.toString(), """
                {"tipo":"ExecutarEscrituracao","versao":1,"idProcessamento":"%s"}
                """.formatted(id));
    }

    private static RecordMetadata enviar(String topico, String chave, String valor) throws Exception {
        try (var produtor = new KafkaProducer<>(Map.of("bootstrap.servers", KAFKA.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            return produtor.send(new ProducerRecord<>(topico, chave, valor)).get(10, TimeUnit.SECONDS);
        }
    }

    private static Admin admin() { return Admin.create(Map.of("bootstrap.servers", KAFKA.getBootstrapServers())); }

    private static String token() {
        var bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
