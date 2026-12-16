package br.com.duplicataescritural.signataria.escrituracao.aplicacao;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao.Estado.CONCLUIDO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
class AutoridadeTemporalEscrituracaoTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

    @Test
    void admiteEProcessaComTempoDoMesmoBancoApesarDosRelogiosLocaisEDaEsperaPorLock() throws Exception {
        var horaLocalApi = Instant.parse("2000-01-01T00:00:00Z");
        var horaLocalWorker = Instant.parse("2099-01-01T00:00:00Z");
        try (var api = iniciar(horaLocalApi);
                var executor = iniciar(horaLocalWorker);
                var concorrente = Executors.newSingleThreadExecutor()) {
            assertThat(api.getBean(Clock.class).instant()).isEqualTo(horaLocalApi);
            assertThat(executor.getBean(Clock.class).instant()).isEqualTo(horaLocalWorker);
            var jdbc = api.getBean(JdbcClient.class);
            var transacao = new TransactionTemplate(api.getBean(PlatformTransactionManager.class));
            var admissao = api.getBean(ServicoEscrituracao.class);
            var sacador = api.getBean(SacadorRepository.class).saveAndFlush(ExemploEscrituracao.sacador()).fotografia();
            var dados = ExemploEscrituracao.dados();
            var chave = new ChaveIdempotencia("autoridade-temporal");

            var pedido = transacao.execute(status -> {
                var inicioTransacao = jdbc.sql("SELECT transaction_timestamp()").query(OffsetDateTime.class).single();
                var admitido = admissao.receber(sacador, chave, dados);
                assertThat(admitido.recebidoEm()).isAfter(inicioTransacao.toInstant());
                assertThat(admitido.recebidoEm().getNano() % 1_000).isZero();
                assertThat(admitido.proximaExecucaoEm()).isEqualTo(admitido.recebidoEm());
                return admitido;
            });
            assertThat(admissao.receber(sacador, chave, dados).recebidoEm()).isEqualTo(pedido.recebidoEm());
            jdbc.sql("""
                    UPDATE escrituradora.processamento_escrituracao
                    SET proxima_execucao_em = clock_timestamp() + interval '1 hour'
                    WHERE id = :id
                    """).param("id", pedido.id()).update();

            var worker = executor.getBean(ServicoProcessamentoEscrituracao.class);
            var disputa = transacao.execute(status -> {
                jdbc.sql("SELECT id FROM escrituradora.processamento_escrituracao WHERE id = :id FOR UPDATE")
                        .param("id", pedido.id()).query(UUID.class).single();
                var bloqueador = jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
                var disparo = concorrente.submit(() -> worker.processarDisparo(pedido.id()));
                await().pollInSameThread().atMost(Duration.ofSeconds(5)).until(() -> jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_stat_activity WHERE :pid = ANY(pg_blocking_pids(pid))
                        )
                        """).param("pid", bloqueador).query(Boolean.class).single());

                var elegivelEm = jdbc.sql("""
                        UPDATE escrituradora.processamento_escrituracao
                        SET proxima_execucao_em = clock_timestamp()
                        WHERE id = :id RETURNING proxima_execucao_em
                        """).param("id", pedido.id()).query(OffsetDateTime.class).single().toInstant();
                return new Disputa(disparo, elegivelEm);
            });

            assertThat(disputa.disparo().get(10, TimeUnit.SECONDS)).isTrue();
            api.getBean(ServicoProcessamentoEscrituracao.class).processarProximo();
            var concluido = admissao.consultar(pedido.id(), sacador.id()).orElseThrow();
            var agoraBanco = jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
            assertThat(concluido.estado()).isEqualTo(CONCLUIDO);
            assertThat(concluido.tentativas()).isOne();
            assertThat(concluido.escrituradaEm()).isBetween(disputa.elegivelEm(), agoraBanco);
            assertThat(concluido.finalizadoEm()).isBetween(concluido.escrituradaEm(), agoraBanco);
            assertThat(api.getBean(DuplicataRepository.class).count()).isOne();
        }
    }

    private ConfigurableApplicationContext iniciar(Instant horaLocal) {
        return new SpringApplicationBuilder(SignatariaApplication.class, RelogioTeste.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--signataria.escrituracao.processamento.habilitado=false",
                "--teste.escrituracao.hora-local=" + horaLocal);
    }

    private record Disputa(Future<Boolean> disparo, Instant elegivelEm) { }

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioTeste {
        @Bean
        @Primary
        Clock relogioLocal(@Value("${teste.escrituracao.hora-local}") String horaLocal) {
            return Clock.fixed(Instant.parse(horaLocal), ZoneOffset.UTC);
        }
    }
}
