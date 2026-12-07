package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Reserva;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.AgendadorInformeOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.SacadorAutenticado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest
@Import(ProcessamentoInformeOptInTests.ConfiguracaoRelogio.class)
class ProcessamentoInformeOptInTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static final Instant RECEBIDO = Instant.parse("2026-11-12T09:00:00.123456Z");
    private static final Instant FIM = RECEBIDO.plus(Duration.ofDays(2));
    private static final LocalDate DATA = LocalDate.of(2026, 11, 11);
    private static final UUID FINANCIADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID SACADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000022");
    private static final Cnpj CNPJ_FINANCIADOR = new Cnpj("11222333000181");
    private static final Cnpj CNPJ_SACADOR = new Cnpj("12.abc.345/01de-35");
    private static final FinanciadorAutenticado FINANCIADOR = new FinanciadorAutenticado(FINANCIADOR_ID, Optional.of(CNPJ_FINANCIADOR));
    private static final ParametrosOptIn PARAMETROS = new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, RECEBIDO, FIM);
    private static final RelogioTeste RELOGIO = new RelogioTeste();
    private static final String TABELA = "escrituradora.processamento_opt_in";

    @Autowired ServicoInformeOptIn servico;
    @Autowired RepositorioProcessamentoOptIn processamentos;
    @Autowired RepositorioOptIn optIns;
    @Autowired SacadorRepository sacadores;
    @Autowired FonteAnuenciaOptIn anuencias;
    @Autowired PoliticaProcessamentoOptIn politica;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ConfigurableApplicationContext contexto;

    @DynamicPropertySource
    static void provisionar(DynamicPropertyRegistry registro) {
        propriedades().forEach(item -> {
            String[] partes = item.split("=", 2);
            registro.add(partes[0], () -> partes[1]);
        });
    }

    @BeforeEach
    void prepararBancoDescartavel() {
        jdbc.sql("DROP TRIGGER IF EXISTS falhar_conclusao_opt_in ON " + TABELA).update();
        jdbc.sql("DROP FUNCTION IF EXISTS escrituradora.falhar_conclusao_opt_in()").update();
        jdbc.sql("DELETE FROM " + TABELA).update();
        jdbc.sql("DELETE FROM escrituradora.opt_in_rde").update();
        sacadores.deleteAllInBatch();
        sacadores.saveAndFlush(new Sacador(SACADOR_ID, CNPJ_SACADOR, "Sacador fictício",
                ExemploEscrituracao.endereco(), DATA.minusYears(1), true));
        RELOGIO.definir(RECEBIDO.plusNanos(999));
    }

    @Test
    void soRetornaReferenciaDepoisDoCommitDoInformeSemCriarOptIn() {
        UUID id = new TransactionTemplate(transactionManager).execute(status -> {
            var referencia = informar("anuencia-valida");
            status.setRollbackOnly();
            return referencia;
        });

        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(processamento.tipo()).isEqualTo(ProcessamentoOptIn.Tipo.INFORME_OPT_IN);
        assertThat(processamento.id()).isNotEqualTo(processamento.optInPrevistoId());
        assertThat(processamento.optInCriadoId()).isNull();
        assertThat(processamento.informe().financiador().documento()).isEqualTo(CNPJ_FINANCIADOR);
        assertThat(processamento.informe().sacador().id()).isEqualTo(SACADOR_ID);
        assertThat(processamento.informe().sacador().cnpj()).isEqualTo(CNPJ_SACADOR);
        assertThat(processamento.recebidoEm()).isEqualTo(RECEBIDO);
        assertThat(processamento.tentativas()).isZero();
        semEfeito(processamento);
        assertThat(contexto.getBeansOfType(AgendadorInformeOptIn.class)).isEmpty();
    }

    @Test
    void validacaoDoRecebimentoRejeitaFinanciadorLegadoSacadorComoAtorEIdentidadeLocalInexistente() {
        var legado = new FinanciadorAutenticado(FINANCIADOR_ID);
        var sacador = new SacadorAutenticado(sacadores.findById(SACADOR_ID).orElseThrow().fotografia());
        assertThatIllegalArgumentException().isThrownBy(() -> servico.receber(legado, CNPJ_SACADOR, "codigo", DATA, PARAMETROS));
        assertThatIllegalArgumentException().isThrownBy(() -> servico.receber(sacador, CNPJ_SACADOR, "codigo", DATA, PARAMETROS));
        assertThatIllegalArgumentException().isThrownBy(() -> servico.receber(FINANCIADOR, CNPJ_FINANCIADOR, "codigo", DATA, PARAMETROS));
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single()).isZero();
    }

    @Test
    void informeValidoConcluiComOptInPendenteEAnuenciaProvisionada() {
        var parametros = new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, RECEBIDO.plusNanos(500), FIM.plusNanos(999));
        var id = servico.receber(FINANCIADOR, CNPJ_SACADOR, "anuencia-valida", DATA, parametros);
        RELOGIO.definir(RECEBIDO.plusSeconds(120).plusNanos(5678));
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.reservadoEm()).isEqualTo(RECEBIDO.plusSeconds(120).plusNanos(5000));
        assertThat(processamento.concluidoEm()).isEqualTo(processamento.reservadoEm());
        var optIn = optInConcluido(processamento);
        assertThat(optIn.informadoEm()).isEqualTo(RECEBIDO);
        assertThat(optIn.limiteManifestacao()).isEqualTo(RECEBIDO.plus(Duration.ofHours(24)));
        assertThat(optIn.dados().parametros()).isEqualTo(PARAMETROS);
        assertThat(optIn.anuencia().correspondeA(processamento.informe())).isTrue();
        assertThat(optIn.identificadorExterno()).isEmpty();
        servico.processarProximo();
        assertThat(buscar(id)).isEqualTo(processamento);
    }

    @Test
    void novasSolicitacoesComMesmoCodigoGeramComandosDistintos() {
        UUID primeiro = informar("anuencia-valida");
        UUID segundo = informar("anuencia-valida");
        servico.processarProximo();
        servico.processarProximo();

        assertThat(primeiro).isNotEqualTo(segundo);
        assertThat(optInConcluido(buscar(primeiro)).id()).isNotEqualTo(optInConcluido(buscar(segundo)).id());
    }

    @ParameterizedTest
    @CsvSource({"codigo-inexistente,ANUENCIA_AUSENTE", "data-divergente,ANUENCIA_INCOMPATIVEL",
            "data-futura,PARAMETROS_INVALIDOS"})
    void rejeitaSemRetryOuEfeitoQuandoAnuenciaOuRegraDeNegocioFalha(String codigo, Diagnostico diagnostico) {
        var dataInforme = codigo.equals("data-futura") ? DATA.plusDays(2) : DATA;
        var id = servico.receber(FINANCIADOR, CNPJ_SACADOR, codigo, dataInforme, PARAMETROS);
        servico.processarProximo();
        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.REJEITADO);
        assertThat(processamento.diagnostico()).isEqualTo(diagnostico);
        assertThat(processamento.tentativas()).isEqualTo(1);
        assertThat(processamento.proximaTentativaEm()).isNull();
        semEfeito(processamento);
        RELOGIO.definir(RECEBIDO.plusSeconds(50));
        servico.processarProximo();
        assertThat(buscar(id)).isEqualTo(processamento);
    }

    @Test
    void evidenciaDeOutroFinanciadorNaoPodeAutorizarMesmoCodigo() {
        var outro = new FinanciadorAutenticado(UUID.randomUUID(), Optional.of(CNPJ_FINANCIADOR));
        var id = servico.receber(outro, CNPJ_SACADOR, "anuencia-valida", DATA, PARAMETROS);
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.ANUENCIA_AUSENTE);
        semEfeito(processamento);
    }

    @Test
    void identidadeDoSacadorIncompativelNaExecucaoRejeitaComandoRecebido() {
        var id = informar("anuencia-valida");
        jdbc.sql("UPDATE escrituradora.sacador SET habilitado = false WHERE id = :id").param("id", SACADOR_ID).update();
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.REJEITADO);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.SACADOR_INCOMPATIVEL);
        semEfeito(processamento);
    }

    @Test
    void duasInstanciasDisputandoComandoObtemUmaSoReserva() throws Exception {
        var id = informar("anuencia-valida");
        var outraInstancia = new ServicoInformeOptIn(processamentos, optIns, sacadores, anuencias, politica, RELOGIO,
                transactionManager);
        var largada = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeira = executor.submit(() -> reservarApos(largada, servico));
            var segunda = executor.submit(() -> reservarApos(largada, outraInstancia));
            largada.countDown();

            var reservas = List.of(primeira.get(10, TimeUnit.SECONDS), segunda.get(10, TimeUnit.SECONDS)).stream()
                    .flatMap(Optional::stream).toList();
            assertThat(reservas).containsExactly(new Reserva(id, 1));
            assertThat(buscar(id).estado()).isEqualTo(Estado.EM_EXECUCAO);
            servico.executar(reservas.getFirst());
        }
        optInConcluido(buscar(id));
    }

    @Test
    void reservaExpiradaRecuperaEAExecucaoObsoletaNaoPodeConcluirNemCriarEfeito() {
        var id = informar("anuencia-valida");
        var antiga = servico.reservarProximo().orElseThrow();
        RELOGIO.definir(buscar(id).reservaExpiraEm());
        assertThat(servico.reservarProximo()).isEmpty();
        var recuperado = buscar(id);
        assertThat(recuperado.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(recuperado.diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
        assertThat(servico.reservarProximo()).isEmpty();
        RELOGIO.definir(recuperado.proximaTentativaEm());
        var atual = servico.reservarProximo().orElseThrow();
        assertThat(atual.tentativa()).isEqualTo(2);

        servico.executar(antiga);
        semEfeito(buscar(id));
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                processamentos.concluir(antiga, RELOGIO.instant()))).isInstanceOf(OptimisticLockingFailureException.class);
        servico.executar(atual);
        var concluido = buscar(id);
        optInConcluido(concluido);
        servico.executar(antiga);
        servico.executar(atual);
        assertThat(buscar(id)).isEqualTo(concluido);
        assertThat(contarOptIns()).isEqualTo(1);
    }

    @Test
    void recuperarUltimaReservaAbandonadaConcluiFalhaSemAbrirOutraTentativa() {
        var id = informar("anuencia-valida");
        for (int tentativa = 1; tentativa <= 3; tentativa++) {
            assertThat(servico.reservarProximo()).contains(new Reserva(id, tentativa));
            RELOGIO.definir(buscar(id).reservaExpiraEm());
            assertThat(servico.reservarProximo()).isEmpty();
            if (tentativa < 3) {
                RELOGIO.definir(buscar(id).proximaTentativaEm());
            }
        }
        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.FALHA_DEFINITIVA);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
        assertThat(processamento.proximaTentativaEm()).isNull();
        semEfeito(processamento);
    }

    @Test
    void sucessoSemEfeitoCorrespondenteERecusadoPelaChaveEstrangeira() {
        var id = informar("anuencia-valida");
        var reserva = servico.reservarProximo().orElseThrow();
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> processamentos.concluir(reserva, RECEBIDO)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(buscar(id).estado()).isEqualTo(Estado.EM_EXECUCAO);
        semEfeito(buscar(id));
    }

    @Test
    void falhaTransitoriaNaConclusaoReverteOptInEAgendamentoRecuperaUmaSoVez() {
        var id = informar("anuencia-valida");
        falharConclusao(id, "40001");
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.FALHA_TRANSITORIA);
        assertThat(processamento.proximaTentativaEm()).isEqualTo(RECEBIDO.plusSeconds(5));
        assertThat(processamento.concluidoEm()).isNull();
        semEfeito(processamento);
        jdbc.sql("DROP TRIGGER falhar_conclusao_opt_in ON " + TABELA).update();
        RELOGIO.definir(processamento.proximaTentativaEm().minusNanos(1000));
        assertThat(servico.reservarProximo()).isEmpty();
        RELOGIO.definir(processamento.proximaTentativaEm());
        servico.processarProximo();
        var concluido = buscar(id);
        var optIn = optInConcluido(concluido);
        assertThat(concluido.tentativas()).isEqualTo(2);
        assertThat(concluido.recebidoEm()).isEqualTo(RECEBIDO);
        assertThat(optIn.informadoEm()).isEqualTo(RECEBIDO);
        assertThat(optIn.limiteManifestacao()).isEqualTo(RECEBIDO.plus(Duration.ofHours(24)));
        assertThat(contarOptIns()).isEqualTo(1);
    }

    @Test
    void falhaTransitoriaPersistenteEsgotaTentativasSemEfeitoParcial() {
        var id = informar("anuencia-valida");
        falharConclusao(id, "40001");
        servico.processarProximo();
        RELOGIO.definir(buscar(id).proximaTentativaEm());
        servico.processarProximo();
        assertThat(buscar(id).proximaTentativaEm()).isEqualTo(RECEBIDO.plusSeconds(35));
        RELOGIO.definir(buscar(id).proximaTentativaEm());
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.FALHA_DEFINITIVA);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.FALHA_TRANSITORIA);
        assertThat(processamento.tentativas()).isEqualTo(3);
        assertThat(processamento.proximaTentativaEm()).isNull();
        semEfeito(processamento);
    }

    @Test
    void falhaTecnicaDefinitivaNaConclusaoReverteOptInSemRetry() {
        var id = informar("anuencia-valida");
        falharConclusao(id, "23514");
        servico.processarProximo();

        var processamento = buscar(id);
        assertThat(processamento.estado()).isEqualTo(Estado.FALHA_DEFINITIVA);
        assertThat(processamento.diagnostico()).isEqualTo(Diagnostico.ERRO_TECNICO);
        assertThat(processamento.tentativas()).isEqualTo(1);
        assertThat(processamento.proximaTentativaEm()).isNull();
        semEfeito(processamento);
    }

    @ParameterizedTest
    @CsvSource({"24,JANELA_MANIFESTACAO_ENCERRADA", "48,VIGENCIA_ENCERRADA"})
    void prazoEncerradoAntesDaEfetivacaoRejeitaDefinitivamente(long horas, Diagnostico diagnostico) {
        var id = informar("anuencia-valida");
        RELOGIO.definir(RECEBIDO.plus(Duration.ofHours(horas)));
        servico.processarProximo();
        var processamento = buscar(id);

        assertThat(processamento.estado()).isEqualTo(Estado.REJEITADO);
        assertThat(processamento.diagnostico()).isEqualTo(diagnostico);
        assertThat(processamento.recebidoEm()).isEqualTo(RECEBIDO);
        semEfeito(processamento);
    }

    @Test
    void reinicioDaAplicacaoRecuperaReservaDuravelAbandonada() {
        UUID id;
        try (var antes = iniciarAplicacao()) {
            var primeira = antes.getBean(ServicoInformeOptIn.class);
            id = primeira.receber(FINANCIADOR, CNPJ_SACADOR, "anuencia-valida", DATA, PARAMETROS);
            assertThat(primeira.reservarProximo()).contains(new Reserva(id, 1));
        }
        RELOGIO.definir(buscar(id).reservaExpiraEm());
        try (var depois = iniciarAplicacao()) {
            var recuperadora = depois.getBean(ServicoInformeOptIn.class);
            recuperadora.processarProximo();
            assertThat(buscar(id).diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
            RELOGIO.definir(buscar(id).proximaTentativaEm());
            recuperadora.processarProximo();
        }
        assertThat(buscar(id).tentativas()).isEqualTo(2);
        optInConcluido(buscar(id));
        assertThat(contarOptIns()).isEqualTo(1);
    }

    private UUID informar(String codigo) {
        return servico.receber(FINANCIADOR, CNPJ_SACADOR, codigo, DATA, PARAMETROS);
    }

    private ProcessamentoOptIn buscar(UUID id) {
        return processamentos.buscarPorId(id).orElseThrow();
    }

    private OptIn optInConcluido(ProcessamentoOptIn processamento) {
        assertThat(processamento.estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(processamento.optInCriadoId()).isEqualTo(processamento.optInPrevistoId());
        var optIn = optIns.buscarPorId(processamento.optInCriadoId()).orElseThrow().optIn();
        assertThat(optIn.estado()).isEqualTo(OptIn.Estado.PENDENTE);
        return optIn;
    }

    private void semEfeito(ProcessamentoOptIn processamento) {
        assertThat(processamento.optInCriadoId()).isNull();
        assertThat(optIns.buscarPorId(processamento.optInPrevistoId())).isEmpty();
        assertThat(contarOptIns()).isZero();
    }

    private long contarOptIns() {
        return jdbc.sql("SELECT count(*) FROM escrituradora.opt_in_rde").query(Long.class).single();
    }

    private static Optional<Reserva> reservarApos(CountDownLatch largada, ServicoInformeOptIn servico) throws InterruptedException {
        assertThat(largada.await(5, TimeUnit.SECONDS)).isTrue();
        return servico.reservarProximo();
    }

    private void falharConclusao(UUID id, String sqlstate) {
        jdbc.sql("""
                CREATE FUNCTION escrituradora.falhar_conclusao_opt_in() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM escrituradora.opt_in_rde WHERE id = NEW.opt_in_previsto_id) THEN
                        RAISE EXCEPTION USING ERRCODE = '22000', MESSAGE = 'efeito ausente na transacao de conclusao';
                    END IF;
                    RAISE EXCEPTION USING ERRCODE = '%s', MESSAGE = 'falha de conclusao controlada';
                END;
                $$
                """.formatted(sqlstate)).update();
        jdbc.sql("""
                CREATE TRIGGER falhar_conclusao_opt_in BEFORE UPDATE ON escrituradora.processamento_opt_in
                FOR EACH ROW WHEN (NEW.estado = 'CONCLUIDO' AND NEW.id = '%s')
                EXECUTE FUNCTION escrituradora.falhar_conclusao_opt_in()
                """.formatted(id)).update();
    }

    private static ConfigurableApplicationContext iniciarAplicacao() {
        var args = new ArrayList<>(propriedades().stream().map(item -> "--" + item).toList());
        args.addAll(List.of("--server.port=0", "--spring.profiles.active=local",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword()));
        return new SpringApplicationBuilder(SignatariaApplication.class, ConfiguracaoRelogio.class).run(args.toArray(String[]::new));
    }

    private static List<String> propriedades() {
        var propriedades = new ArrayList<>(List.of(
                "signataria.autenticacao-local.tokens[0].sha256=" + "a".repeat(64),
                "signataria.autenticacao-local.tokens[0].financiador-id=" + FINANCIADOR_ID,
                "signataria.autenticacao-local.tokens[0].financiador-cnpj=" + CNPJ_FINANCIADOR.valor(),
                "signataria.opt-in.processamento.habilitado=false"));
        var codigos = List.of("anuencia-valida", "data-divergente", "data-futura");
        for (int indice = 0; indice < codigos.size(); indice++) {
            String prefixo = "signataria.opt-in.anuencias[" + indice + "].";
            propriedades.addAll(List.of(prefixo + "financiador-id=" + FINANCIADOR_ID,
                    prefixo + "financiador-cnpj=" + CNPJ_FINANCIADOR.valor(),
                    prefixo + "sacador-id=" + SACADOR_ID, prefixo + "sacador-cnpj=" + CNPJ_SACADOR.valor(),
                    prefixo + "codigo-autorizacao=" + codigos.get(indice), prefixo + "data-autorizacao=" + DATA.plusDays(indice),
                    prefixo + "abrangencia=AGENDA_ATIVA", prefixo + "inicio-vigencia=" + RECEBIDO, prefixo + "fim-vigencia=" + FIM));
        }
        return propriedades;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracaoRelogio {
        @Bean
        @Primary
        Clock relogioInformeTeste() {
            return RELOGIO;
        }
    }

    private static final class RelogioTeste extends Clock {
        private final AtomicReference<Instant> instante = new AtomicReference<>(RECEBIDO);

        void definir(Instant valor) { instante.set(valor); }
        @Override public Instant instant() { return instante.get(); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instant(), zona); }
    }
}
