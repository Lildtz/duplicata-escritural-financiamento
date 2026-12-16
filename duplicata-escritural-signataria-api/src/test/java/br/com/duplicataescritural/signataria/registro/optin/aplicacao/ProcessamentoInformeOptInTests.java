package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Reserva;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.worker.registro.optin.infraestrutura.AgendadorProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioProcessamentoOptIn;
import br.com.duplicataescritural.signataria.seguranca.FinanciadorAutenticado;
import br.com.duplicataescritural.signataria.seguranca.SacadorAutenticado;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest
@Import(ProcessamentoInformeOptInTests.ConfiguracaoRelogio.class)
class ProcessamentoInformeOptInTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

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

    @Autowired ServicoProcessamentoOptIn servico;
    @Autowired ServicoAutorizacaoAgenda autorizacaoAgenda;
    @Autowired RepositorioProcessamentoOptIn processamentos;
    @Autowired RepositorioOptIn optIns;
    @Autowired SacadorRepository sacadores;
    @Autowired FonteAnuenciaOptIn anuencias;
    @Autowired FonteImpedimentoOptOut impedimentos;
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
        assertThat(contexto.getBeansOfType(AgendadorProcessamentoOptIn.class)).isEmpty();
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
        assertThat(optIn.identificadorExterno()).hasValueSatisfying(referencia -> {
            assertThat(referencia).matches("[0-9a-f-]{36}").isNotEqualTo(optIn.id().toString());
        });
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
        var outraInstancia = new ServicoProcessamentoOptIn(processamentos, optIns, sacadores, anuencias, impedimentos, politica, RELOGIO::instant,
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
        String referenciaPublica;
        try (var antes = iniciarAplicacao()) {
            var primeira = antes.getBean(ServicoProcessamentoOptIn.class);
            var recibo = primeira.receberInforme(FINANCIADOR, CNPJ_FINANCIADOR, CNPJ_SACADOR, "anuencia-valida", DATA, PARAMETROS);
            id = recibo.processamentoId();
            referenciaPublica = recibo.referencia();
            assertThat(referenciaPublica).matches("[A-Za-z0-9_-]{20}").isNotEqualTo(id.toString());
            assertThat(primeira.reservarProximo()).contains(new Reserva(id, 1));
        }
        RELOGIO.definir(buscar(id).reservaExpiraEm());
        try (var depois = iniciarAplicacao()) {
            var recuperadora = depois.getBean(ServicoProcessamentoOptIn.class);
            recuperadora.processarProximo();
            assertThat(buscar(id).diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
            RELOGIO.definir(buscar(id).proximaTentativaEm());
            recuperadora.processarProximo();
        }
        assertThat(buscar(id).tentativas()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT identificador_externo FROM " + TABELA + " WHERE id = :id")
                .param("id", id).query(String.class).single()).isEqualTo(referenciaPublica);
        optInConcluido(buscar(id));
        assertThat(contarOptIns()).isEqualTo(1);
    }

    @Test
    void confirmacaoDuravelUsaRecebimentoTempestivoMesmoEfetivadaAposJanela() {
        var alvo = criarPendente();
        var manifestada = RECEBIDO.plusSeconds(5);
        RELOGIO.definir(manifestada.plusNanos(999));
        var id = new TransactionTemplate(transactionManager).execute(status -> {
            var referencia = servico.confirmar(sacadorAutenticado(), alvo);
            status.setRollbackOnly();
            return referencia;
        });
        assertThat(buscar(id).tipo()).isEqualTo(Tipo.CONFIRMACAO);
        assertThat(buscar(id).alteracao().optInAlvoId()).isEqualTo(alvo);
        assertThat(buscar(id).recebidoEm()).isEqualTo(manifestada);
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.PENDENTE);
        var efeito = RECEBIDO.plus(Duration.ofHours(25));
        RELOGIO.definir(efeito);
        servico.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(buscar(id).efetivadoEm()).isEqualTo(efeito);
        var optIn = ler(alvo);
        assertThat(optIn.manifestacao().orElseThrow().manifestadaEm()).isEqualTo(manifestada);
        assertThat(optIn.manifestacao().orElseThrow().efetivadaEm()).isEqualTo(efeito);
        assertThat(autoriza(optIn, efeito.minusNanos(1000))).isFalse();
        assertThat(autoriza(optIn, efeito)).isTrue();
    }

    @Test
    void estabelecimentoAlheioOptInInexistenteEPapelIncompativelSaoIndistinguiveis() {
        var alvo = criarPendente();
        var filial = new Sacador(UUID.randomUUID(), new Cnpj("12ABC34501DF16"), "Filial fictícia",
                ExemploEscrituracao.endereco(), DATA, true);
        var outro = new SacadorAutenticado(sacadores.saveAndFlush(filial).fotografia());
        var ator = sacadorAutenticado();
        var mensagem = "Opt-in indisponível para o solicitante";
        assertThatIllegalArgumentException().isThrownBy(() -> servico.confirmar(outro, alvo)).withMessage(mensagem);
        assertThatIllegalArgumentException().isThrownBy(() -> servico.confirmar(ator, UUID.randomUUID())).withMessage(mensagem);
        assertThatIllegalArgumentException().isThrownBy(() -> servico.confirmar(FINANCIADOR, alvo)).withMessage(mensagem);
        assertThatIllegalArgumentException().isThrownBy(() -> servico.recusar(FINANCIADOR, alvo, MotivoRecusa.NAO_AUTORIZADO))
                .withMessage(mensagem);
        assertThatIllegalArgumentException().isThrownBy(() -> servico.solicitarOptOutPeloSacador(outro, alvo)).withMessage(mensagem);
        assertThatIllegalArgumentException().isThrownBy(() -> servico.recusar(ator, alvo, null));
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA + " WHERE opt_in_alvo_id = :alvo")
                .param("alvo", alvo).query(Long.class).single()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"true,24,24,JANELA_MANIFESTACAO_ENCERRADA", "false,24,24,JANELA_MANIFESTACAO_ENCERRADA",
            "true,1,48,VIGENCIA_ENCERRADA", "false,1,48,VIGENCIA_ENCERRADA"})
    void manifestacaoForaDaJanelaOuEfeitoForaDaVigenciaSaoRejeitados(boolean confirmar,
            int horaManifestada, int horaEfeito, Diagnostico diagnostico) {
        var alvo = criarPendente();
        RELOGIO.definir(RECEBIDO.plus(Duration.ofHours(horaManifestada)));
        var ator = sacadorAutenticado();
        var id = confirmar ? servico.confirmar(ator, alvo) : servico.recusar(ator, alvo, MotivoRecusa.PARAMETROS_INCORRETOS);
        RELOGIO.definir(RECEBIDO.plus(Duration.ofHours(horaEfeito)));
        servico.processarProximo();
        assertThat(buscar(id).diagnostico()).isEqualTo(diagnostico);
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.PENDENTE);
    }

    @Test
    void recusaTemMotivoEImpedeAcessoEReabertura() {
        var alvo = criarPendente();
        var ator = sacadorAutenticado();
        var id = servico.recusar(ator, alvo, MotivoRecusa.PARAMETROS_INCORRETOS);
        RELOGIO.definir(RECEBIDO.plus(Duration.ofHours(25)));
        servico.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.CONCLUIDO);
        var optIn = ler(alvo);
        assertThat(optIn.manifestacao().orElseThrow().motivo()).contains(MotivoRecusa.PARAMETROS_INCORRETOS);
        assertThat(optIn.manifestacao().orElseThrow().manifestadaEm()).isEqualTo(RECEBIDO);
        assertThat(autoriza(optIn, RELOGIO.instant())).isFalse();
        var reabertura = servico.confirmar(ator, alvo);
        servico.processarProximo();
        assertThat(buscar(reabertura).diagnostico()).isEqualTo(Diagnostico.ESTADO_INCOMPATIVEL);
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.RECUSADO);
    }

    @Test
    void optOutSacadorRegistraEvidenciaProvisionadaECortaAcessoNaEfetivacao() {
        var alvo = criarAprovado();
        var id = servico.solicitarOptOutPeloSacador(sacadorAutenticado(), alvo);
        var efeito = RECEBIDO.plusSeconds(11);
        RELOGIO.definir(efeito);
        servico.processarProximo();

        var resultado = buscar(id);
        assertThat(resultado.estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(resultado.efetivadoEm()).isEqualTo(efeito);
        assertThat(resultado.evidencia()).isEqualTo(new FonteImpedimentoOptOut.Evidencia(
                new ImpedimentoOptOut(new Financiador(FINANCIADOR_ID, CNPJ_FINANCIADOR), "12ABC345",
                        efeito, Situacao.AUSENCIA_COMPROVADA), "catalogo-local:consulta-ficticia"));
        var optIn = ler(alvo);
        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.SACADOR, efeito));
        assertThat(autoriza(optIn, efeito.minusNanos(1000))).isTrue();
        assertThat(autoriza(optIn, efeito)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"ausente,IMPEDIMENTO_AUSENTE", "financiador,IMPEDIMENTO_INCOMPATIVEL",
            "raiz,IMPEDIMENTO_INCOMPATIVEL", "instante,IMPEDIMENTO_INCOMPATIVEL",
            "indeterminada,IMPEDIMENTO_INDETERMINADO", "bloqueada,IMPEDIMENTO_COMPROVADO"})
    void optOutSacadorRejeitaEvidenciaAusenteInaplicavelOuDesfavoravel(String falha, Diagnostico esperado) {
        var alvo = criarAprovado();
        var worker = worker(optIns, processamentos, anuencias, (financiador, raiz, instante) -> {
            if (falha.equals("ausente")) {
                return Optional.empty();
            }
            var situacao = switch (falha) {
                case "indeterminada" -> Situacao.INDETERMINADA;
                case "bloqueada" -> Situacao.IMPEDIMENTO_COMPROVADO;
                default -> Situacao.AUSENCIA_COMPROVADA;
            };
            var evidencia = new ImpedimentoOptOut(
                    falha.equals("financiador") ? new Financiador(UUID.randomUUID(), CNPJ_FINANCIADOR) : financiador,
                    falha.equals("raiz") ? "11222333" : raiz, falha.equals("instante") ? instante.minusSeconds(1) : instante, situacao);
            return Optional.of(new FonteImpedimentoOptOut.Evidencia(evidencia, "consulta-ficticia"));
        });
        var id = servico.solicitarOptOutPeloSacador(sacadorAutenticado(), alvo);
        worker.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.REJEITADO);
        assertThat(buscar(id).diagnostico()).isEqualTo(esperado);
        assertThat(buscar(id).evidencia()).isNull();
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
    }

    @Test
    void optOutFinanciadorExigeBeneficiarioComDocumentoEPreservaEstadoDoAgregado() {
        var alvo = criarPendente();
        var idAlheio = new FinanciadorAutenticado(UUID.randomUUID(), FINANCIADOR.documento());
        var documentoAlheio = new FinanciadorAutenticado(FINANCIADOR_ID, Optional.of(CNPJ_SACADOR));
        var legado = new FinanciadorAutenticado(FINANCIADOR_ID);
        for (var ator : List.of(idAlheio, documentoAlheio, legado)) {
            assertThatIllegalArgumentException().isThrownBy(() -> servico.solicitarOptOutPeloFinanciador(ator, alvo))
                    .withMessage("Opt-in indisponível para o solicitante");
        }
        var pendente = servico.solicitarOptOutPeloFinanciador(FINANCIADOR, alvo);
        servico.processarProximo();
        assertThat(buscar(pendente).diagnostico()).isEqualTo(Diagnostico.ESTADO_INCOMPATIVEL);
        servico.confirmar(sacadorAutenticado(), alvo);
        servico.processarProximo();
        var worker = worker(optIns, processamentos, anuencias, (financiador, raiz, instante) -> {
            throw new AssertionError("Opt-out pelo Financiador independe de impedimento");
        });
        var cancelamento = servico.solicitarOptOutPeloFinanciador(FINANCIADOR, alvo);
        RELOGIO.definir(RECEBIDO.plusSeconds(1));
        worker.processarProximo();
        assertThat(buscar(cancelamento).estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(buscar(cancelamento).evidencia()).isNull();
        var optIn = ler(alvo);
        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.FINANCIADOR, RELOGIO.instant()));
        assertThat(autoriza(optIn, RECEBIDO)).isTrue();
        assertThat(autoriza(optIn, RELOGIO.instant())).isFalse();
        var reabertura = servico.confirmar(sacadorAutenticado(), alvo);
        servico.processarProximo();
        assertThat(buscar(reabertura).diagnostico()).isEqualTo(Diagnostico.ESTADO_INCOMPATIVEL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMACAO_RECUSA", "DUAS_CONFIRMACOES"})
    void concorrenciaReverteVersaoObsoletaEReavaliaComAgregadoAtual(String disputa) throws Exception {
        var alvo = criarPendente();
        var ator = sacadorAutenticado();
        var vencedor = servico.confirmar(ator, alvo);
        var primeira = servico.reservarProximo().orElseThrow();
        var perdedor = switch (disputa) {
            case "DUAS_CONFIRMACOES" -> servico.confirmar(ator, alvo);
            case "CONFIRMACAO_RECUSA" -> servico.recusar(ator, alvo, MotivoRecusa.NAO_AUTORIZADO);
            default -> throw new AssertionError(disputa);
        };
        var segunda = servico.reservarProximo().orElseThrow();
        var leu = new CountDownLatch(1);
        var podeGravar = new CountDownLatch(1);
        var repositorio = espionarOptIns();
        doAnswer(chamada -> {
            var leitura = chamada.callRealMethod();
            leu.countDown();
            assertThat(podeGravar.await(5, TimeUnit.SECONDS)).isTrue();
            return leitura;
        }).when(repositorio).buscarPorId(alvo);
        var worker = worker(repositorio, processamentos, anuencias, impedimentos);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var concorrente = executor.submit(() -> worker.executar(segunda));
            try {
                assertThat(leu.await(5, TimeUnit.SECONDS)).isTrue();
                servico.executar(primeira);
                assertThat(buscar(vencedor).estado()).isEqualTo(Estado.CONCLUIDO);
            } finally {
                podeGravar.countDown();
            }
            concorrente.get(10, TimeUnit.SECONDS);
        }
        var recuperado = buscar(perdedor);
        assertThat(recuperado.diagnostico()).isEqualTo(Diagnostico.CONFLITO_CONCORRENTE);
        assertThat(recuperado.evidencia()).isNull();
        var versao = versaoDe(alvo);
        RELOGIO.definir(recuperado.proximaTentativaEm());
        worker(optIns, processamentos, anuencias, (financiador, raiz, instante) -> {
            throw new AssertionError("O Opt-in já foi cancelado");
        }).processarProximo();
        assertThat(buscar(perdedor).tentativas()).isEqualTo(2);
        assertThat(buscar(perdedor).diagnostico()).isEqualTo(Diagnostico.ESTADO_INCOMPATIVEL);
        assertThat(versaoDe(alvo)).isEqualTo(versao);
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
    }

    @ParameterizedTest
    @CsvSource({"OPT_OUT_SACADOR,false", "OPT_OUT_FINANCIADOR,false", "OPT_OUT_SACADOR,true", "OPT_OUT_FINANCIADOR,true"})
    void aguardaAgendaAntesDeEfetivarOptOutERevalidaReserva(Tipo tipo, boolean expirar) throws Exception {
        var alvo = criarAprovado();
        var optIn = ler(alvo);
        var id = solicitarOptOut(tipo, alvo);
        var reserva = servico.reservarProximo().orElseThrow();
        var pidAgenda = new CompletableFuture<Integer>();
        var pidOptOut = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        var repositorio = observarEsperaOptOut(alvo, pidOptOut);
        var worker = worker(repositorio, processamentos, anuencias, impedimentos);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var agenda = executor.submit(() -> transacaoAgenda().execute(status ->
                    autorizacaoAgenda.comOptInAutorizado(optIn.identificadorExterno().orElseThrow(), optIn.dados().financiador(),
                            CNPJ_SACADOR, Abrangencia.AGENDA_ATIVA, autorizacao -> {
                                pidAgenda.complete(pidDaConexao());
                                aguardar(liberar);
                                return autorizacao.revalidar();
                            })));
            try {
                var leitor = pidAgenda.get(5, TimeUnit.SECONDS);
                var optOut = executor.submit(() -> worker.executar(reserva));
                verificarEsperaNoPostgres(pidOptOut.get(5, TimeUnit.SECONDS), leitor);
                assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
                assertThat(buscar(id).efetivadoEm()).isNull();
                RELOGIO.definir(expirar ? buscar(id).reservaExpiraEm() : RECEBIDO.plusSeconds(1));
                liberar.countDown();
                assertThat(agenda.get(5, TimeUnit.SECONDS)).isEqualTo(RELOGIO.instant());
                optOut.get(5, TimeUnit.SECONDS);
            } finally {
                liberar.countDown();
            }
        }
        var resultado = buscar(id);
        if (expirar) {
            assertThat(resultado.estado()).isEqualTo(Estado.EM_EXECUCAO);
            assertThat(resultado.efetivadoEm()).isNull();
            assertThat(resultado.evidencia()).isNull();
            assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
            assertThat(servico.reservarProximo()).isEmpty();
            assertThat(buscar(id).diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
        } else {
            verificarOptOutConcluido(tipo, alvo, resultado);
        }
    }

    @ParameterizedTest
    @CsvSource({"OPT_OUT_SACADOR,false", "OPT_OUT_FINANCIADOR,false", "OPT_OUT_SACADOR,true", "OPT_OUT_FINANCIADOR,true"})
    void agendaAguardaOptOutELeSomenteOResultadoConfirmado(Tipo tipo, boolean reverter) throws Exception {
        var alvo = criarAprovado();
        var optIn = ler(alvo);
        var id = solicitarOptOut(tipo, alvo);
        var reserva = servico.reservarProximo().orElseThrow();
        var pidAgenda = new CompletableFuture<Integer>();
        var pidOptOut = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        var fila = spy(new RepositorioProcessamentoOptIn(jdbc));
        doAnswer(chamada -> {
            chamada.callRealMethod();
            verificarOptOutConcluido(tipo, alvo, buscar(id));
            pidOptOut.complete(pidDaConexao());
            aguardar(liberar);
            if (reverter) {
                throw new TransientDataAccessResourceException("Rollback controlado depois dos efeitos");
            }
            return null;
        }).when(fila).concluir(eq(reserva), any(), any(), any());
        RELOGIO.definir(RECEBIDO.plusSeconds(1));
        var worker = worker(optIns, fila, anuencias, impedimentos);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var optOut = executor.submit(() -> worker.executar(reserva));
            try {
                var escritor = pidOptOut.get(5, TimeUnit.SECONDS);
                var agenda = executor.submit(() -> {
                    try {
                        return transacaoAgenda().execute(status -> {
                            pidAgenda.complete(pidDaConexao());
                            return autorizacaoAgenda.comOptInOriginal(alvo, optIn.dados().financiador(), optIn.dados().sacador(),
                                    Abrangencia.AGENDA_ATIVA, autorizacao -> true);
                        });
                    } catch (AcessoOptIn erro) {
                        assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO);
                        return false;
                    }
                });
                verificarEsperaNoPostgres(pidAgenda.get(5, TimeUnit.SECONDS), escritor);
                assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
                assertThat(buscar(id).efetivadoEm()).isNull();
                liberar.countDown();
                assertThat(agenda.get(5, TimeUnit.SECONDS)).isEqualTo(reverter);
                optOut.get(5, TimeUnit.SECONDS);
            } finally {
                liberar.countDown();
            }
        }
        var resultado = buscar(id);
        if (reverter) {
            assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
            assertThat(resultado.estado()).isEqualTo(Estado.PENDENTE);
            assertThat(resultado.diagnostico()).isEqualTo(Diagnostico.FALHA_TRANSITORIA);
            assertThat(resultado.efetivadoEm()).isNull();
            assertThat(resultado.evidencia()).isNull();
        } else {
            verificarOptOutConcluido(tipo, alvo, resultado);
        }
    }

    @Test
    void doisOptOutsConcorrentesReavaliamOAgregadoSobLockDeEscrita() throws Exception {
        var alvo = criarAprovado();
        var vencedor = solicitarOptOut(Tipo.OPT_OUT_FINANCIADOR, alvo);
        var primeira = servico.reservarProximo().orElseThrow();
        var perdedor = solicitarOptOut(Tipo.OPT_OUT_SACADOR, alvo);
        var segunda = servico.reservarProximo().orElseThrow();
        var pidVencedor = new CompletableFuture<Integer>();
        var pidConcorrente = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        var fila = spy(new RepositorioProcessamentoOptIn(jdbc));
        doAnswer(chamada -> {
            chamada.callRealMethod();
            pidVencedor.complete(pidDaConexao());
            aguardar(liberar);
            return null;
        }).when(fila).concluir(eq(primeira), any(), any(), any());
        var workerVencedor = worker(optIns, fila, anuencias, impedimentos);
        var concorrente = worker(observarEsperaOptOut(alvo, pidConcorrente), processamentos, anuencias,
                (financiador, raiz, instante) -> { throw new AssertionError("Opt-in já cancelado"); });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var optOut = executor.submit(() -> workerVencedor.executar(primeira));
            try {
                var escritor = pidVencedor.get(5, TimeUnit.SECONDS);
                var outro = executor.submit(() -> concorrente.executar(segunda));
                verificarEsperaNoPostgres(pidConcorrente.get(5, TimeUnit.SECONDS), escritor);
                liberar.countDown();
                optOut.get(5, TimeUnit.SECONDS);
                outro.get(5, TimeUnit.SECONDS);
            } finally {
                liberar.countDown();
            }
        }
        verificarOptOutConcluido(Tipo.OPT_OUT_FINANCIADOR, alvo, buscar(vencedor));
        assertThat(buscar(perdedor).estado()).isEqualTo(Estado.REJEITADO);
        assertThat(buscar(perdedor).diagnostico()).isEqualTo(Diagnostico.ESTADO_INCOMPATIVEL);
        assertThat(buscar(perdedor).tentativas()).isOne();
        assertThat(buscar(perdedor).evidencia()).isNull();
    }

    @Test
    void reavaliacaoSobLockObservaUltimoMicrossegundoEExpiracaoDaVigencia() {
        var optIn = ler(criarAprovado());
        RELOGIO.definir(FIM.minusNanos(1_000));
        transacaoAgenda().executeWithoutResult(status -> autorizacaoAgenda.comOptInOriginal(
                optIn.id(), optIn.dados().financiador(), optIn.dados().sacador(), Abrangencia.AGENDA_ATIVA, autorizacao -> {
                    assertThat(autorizacao.revalidar()).isEqualTo(FIM.minusNanos(1_000));
                    RELOGIO.definir(FIM);
                    assertThatThrownBy(autorizacao::revalidar).isInstanceOfSatisfying(AcessoOptIn.class,
                            erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
                    return null;
                }));
    }

    private UUID solicitarOptOut(Tipo tipo, UUID alvo) {
        return switch (tipo) {
            case OPT_OUT_SACADOR -> servico.solicitarOptOutPeloSacador(sacadorAutenticado(), alvo);
            case OPT_OUT_FINANCIADOR -> servico.solicitarOptOutPeloFinanciador(FINANCIADOR, alvo);
            default -> throw new AssertionError(tipo);
        };
    }

    private void verificarOptOutConcluido(Tipo tipo, UUID alvo, ProcessamentoOptIn resultado) {
        assertThat(resultado.estado()).isEqualTo(Estado.CONCLUIDO);
        var cancelamento = ler(alvo).cancelamento().orElseThrow();
        assertThat(cancelamento.efetivadoEm()).isEqualTo(RELOGIO.instant().truncatedTo(ChronoUnit.MICROS));
        assertThat(resultado.efetivadoEm()).isEqualTo(cancelamento.efetivadoEm());
        if (tipo == Tipo.OPT_OUT_SACADOR) {
            assertThat(cancelamento.autor()).isEqualTo(OptIn.AutorCancelamento.SACADOR);
            assertThat(resultado.evidencia().impedimento().referenciaEm()).isEqualTo(cancelamento.efetivadoEm());
            assertThat(resultado.evidencia().origem()).isEqualTo("catalogo-local:consulta-ficticia");
        } else {
            assertThat(cancelamento.autor()).isEqualTo(OptIn.AutorCancelamento.FINANCIADOR);
            assertThat(resultado.evidencia()).isNull();
        }
    }

    private RepositorioOptIn observarEsperaOptOut(UUID alvo, CompletableFuture<Integer> pid) {
        var repositorio = espionarOptIns();
        doAnswer(chamada -> {
            pid.complete(pidDaConexao());
            return chamada.callRealMethod();
        }).when(repositorio).bloquearParaCancelamento(alvo);
        return repositorio;
    }

    private int pidDaConexao() {
        return jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
    }

    private void verificarEsperaNoPostgres(int bloqueado, int bloqueador) {
        var prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        do {
            if (jdbc.sql("SELECT :bloqueador = ANY(pg_blocking_pids(:bloqueado))")
                    .param("bloqueador", bloqueador).param("bloqueado", bloqueado).query(Boolean.class).single()) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        } while (System.nanoTime() < prazo);
        throw new AssertionError("PostgreSQL não observou a espera pelo lock");
    }

    private static void aguardar(CountDownLatch sinal) {
        try {
            assertThat(sinal.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupcao) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupcao);
        }
    }

    private TransactionTemplate transacaoAgenda() {
        var transacao = new TransactionTemplate(transactionManager);
        transacao.setTimeout(10);
        return transacao;
    }

    @ParameterizedTest
    @ValueSource(strings = {"FONTE_INFORME", "INSERCAO_INFORME", "FONTE_OPT_OUT", "ATUALIZACAO_OPT_OUT", "AUDITORIA_OPT_OUT"})
    void reservaExpiraDentroDaExecucaoEReverteEfeitosAntesDeRecuperar(String ponto) {
        var informe = ponto.endsWith("_INFORME");
        var alvo = informe ? null : criarAprovado();
        var id = informe ? informar("anuencia-valida") : servico.solicitarOptOutPeloSacador(sacadorAutenticado(), alvo);
        var antiga = servico.reservarProximo().orElseThrow();
        var expira = buscar(id).reservaExpiraEm();
        var repositorio = espionarOptIns();
        var fila = spy(new RepositorioProcessamentoOptIn(jdbc));
        var efeitoVisto = new AtomicBoolean();
        if (ponto.equals("INSERCAO_INFORME")) {
            doAnswer(chamada -> {
                chamada.callRealMethod();
                efeitoVisto.set(contarOptIns() == 1);
                RELOGIO.definir(expira);
                return null;
            }).when(repositorio).incluir(any());
        }
        if (ponto.equals("ATUALIZACAO_OPT_OUT")) {
            doAnswer(chamada -> {
                chamada.callRealMethod();
                efeitoVisto.set(ler(alvo).estado() == OptIn.Estado.CANCELADO);
                RELOGIO.definir(expira);
                return null;
            }).when(repositorio).atualizar(any());
        }
        if (ponto.equals("AUDITORIA_OPT_OUT")) {
            doAnswer(chamada -> {
                chamada.callRealMethod();
                efeitoVisto.set(buscar(id).evidencia() != null && ler(alvo).estado() == OptIn.Estado.CANCELADO);
                RELOGIO.definir(expira);
                return null;
            }).when(fila).concluir(eq(antiga), any(), any(), any());
        }
        var executor = worker(repositorio, fila, (financiador, sacador, codigo) -> {
            var evidencia = anuencias.buscar(financiador, sacador, codigo);
            if (ponto.equals("FONTE_INFORME")) {
                RELOGIO.definir(expira);
            }
            return evidencia;
        }, (financiador, raiz, instante) -> {
            var evidencia = impedimentos.avaliar(financiador, raiz, instante);
            if (ponto.equals("FONTE_OPT_OUT")) {
                RELOGIO.definir(expira);
            }
            return evidencia;
        });
        executor.executar(antiga);
        if (ponto.equals("FONTE_INFORME")) {
            verify(repositorio, never()).incluir(any());
        }
        if (ponto.equals("FONTE_OPT_OUT")) {
            verify(repositorio, never()).atualizar(any());
        }
        assertThat(efeitoVisto.get()).isEqualTo(!ponto.startsWith("FONTE"));
        assertThat(RELOGIO.instant()).isEqualTo(expira);
        assertThat(buscar(id).estado()).isEqualTo(Estado.EM_EXECUCAO);
        assertThat(buscar(id).evidencia()).isNull();
        if (informe) {
            semEfeito(buscar(id));
        } else {
            assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
        }
        assertThat(servico.reservarProximo()).isEmpty();
        assertThat(buscar(id).diagnostico()).isEqualTo(Diagnostico.RESERVA_EXPIRADA);
        RELOGIO.definir(buscar(id).proximaTentativaEm());
        var atual = servico.reservarProximo().orElseThrow();
        servico.executar(antiga);
        assertThat(buscar(id).estado()).isEqualTo(Estado.EM_EXECUCAO);
        servico.executar(atual);
        var concluido = buscar(id);
        assertThat(concluido.estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(concluido.tentativas()).isEqualTo(2);
        assertThat(contarOptIns()).isEqualTo(1);
        servico.executar(atual);
        assertThat(buscar(id)).isEqualTo(concluido);
        if (!informe) {
            assertThat(concluido.evidencia().impedimento().referenciaEm()).isEqualTo(RELOGIO.instant());
            assertThat(ler(alvo).cancelamento().orElseThrow().efetivadoEm()).isEqualTo(RELOGIO.instant());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMACAO", "RECUSA", "OPT_OUT_FINANCIADOR"})
    void expirarReservaAposAtualizarOptInReverteOsOutrosComandos(Tipo tipo) {
        var financiador = tipo == Tipo.OPT_OUT_FINANCIADOR;
        var alvo = financiador ? criarAprovado() : criarPendente();
        var estadoOriginal = ler(alvo).estado();
        var id = switch (tipo) {
            case CONFIRMACAO -> servico.confirmar(sacadorAutenticado(), alvo);
            case RECUSA -> servico.recusar(sacadorAutenticado(), alvo, MotivoRecusa.NAO_AUTORIZADO);
            case OPT_OUT_FINANCIADOR -> servico.solicitarOptOutPeloFinanciador(FINANCIADOR, alvo);
            default -> throw new AssertionError(tipo);
        };
        var reserva = servico.reservarProximo().orElseThrow();
        var expira = buscar(id).reservaExpiraEm();
        var repositorio = espionarOptIns();
        doAnswer(chamada -> {
            chamada.callRealMethod();
            assertThat(ler(alvo).estado()).isNotEqualTo(estadoOriginal);
            RELOGIO.definir(expira);
            return null;
        }).when(repositorio).atualizar(any());
        worker(repositorio, processamentos, anuencias, impedimentos).executar(reserva);
        assertThat(buscar(id).estado()).isEqualTo(Estado.EM_EXECUCAO);
        assertThat(ler(alvo).estado()).isEqualTo(estadoOriginal);
        assertThat(servico.reservarProximo()).isEmpty();
        RELOGIO.definir(buscar(id).proximaTentativaEm());
        servico.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.CONCLUIDO);
        assertThat(buscar(id).efetivadoEm()).isEqualTo(RELOGIO.instant());
        if (!financiador) {
            assertThat(ler(alvo).manifestacao().orElseThrow().manifestadaEm()).isEqualTo(RECEBIDO);
        }
    }

    @Test
    void falhaTecnicaDepoisDaGravacaoDaAuditoriaReverteCancelamentoEResultado() {
        var alvo = criarAprovado();
        var id = servico.solicitarOptOutPeloSacador(sacadorAutenticado(), alvo);
        var reserva = servico.reservarProximo().orElseThrow();
        var fila = spy(new RepositorioProcessamentoOptIn(jdbc));
        doAnswer(chamada -> {
            chamada.callRealMethod();
            assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.CANCELADO);
            assertThat(buscar(id).evidencia()).isNotNull();
            throw new TransientDataAccessResourceException("Falha controlada");
        }).when(fila).concluir(eq(reserva), any(), any(), any());
        worker(optIns, fila, anuencias, impedimentos).executar(reserva);
        var recuperado = buscar(id);
        assertThat(recuperado.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(recuperado.diagnostico()).isEqualTo(Diagnostico.FALHA_TRANSITORIA);
        assertThat(recuperado.evidencia()).isNull();
        assertThat(ler(alvo).estado()).isEqualTo(OptIn.Estado.APROVADO);
        RELOGIO.definir(recuperado.proximaTentativaEm());
        servico.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.CONCLUIDO);
    }

    private RepositorioOptIn espionarOptIns() {
        return spy(AopTestUtils.<RepositorioOptIn>getUltimateTargetObject(optIns));
    }

    private ServicoProcessamentoOptIn worker(RepositorioOptIn repositorio, RepositorioProcessamentoOptIn fila,
            FonteAnuenciaOptIn fonteAnuencia, FonteImpedimentoOptOut fonteImpedimento) {
        return new ServicoProcessamentoOptIn(fila, repositorio, sacadores, fonteAnuencia, fonteImpedimento, politica,
                RELOGIO::instant, transactionManager);
    }

    private UUID criarPendente() {
        var id = informar("anuencia-valida");
        servico.processarProximo();
        return optInConcluido(buscar(id)).id();
    }

    private UUID criarAprovado() {
        var alvo = criarPendente();
        var id = servico.confirmar(sacadorAutenticado(), alvo);
        servico.processarProximo();
        assertThat(buscar(id).estado()).isEqualTo(Estado.CONCLUIDO);
        return alvo;
    }

    private SacadorAutenticado sacadorAutenticado() {
        return new SacadorAutenticado(sacadores.findById(SACADOR_ID).orElseThrow().fotografia());
    }

    private OptIn ler(UUID id) {
        return optIns.buscarPorId(id).orElseThrow().optIn();
    }

    private boolean autoriza(OptIn optIn, Instant instante) {
        return optIn.autoriza(optIn.dados().financiador(), optIn.dados().sacador(), Abrangencia.AGENDA_ATIVA, instante);
    }

    private long versaoDe(UUID alvo) {
        return jdbc.sql("SELECT versao FROM escrituradora.opt_in_rde WHERE id = :id")
                .param("id", alvo).query(Long.class).single();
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

    private static Optional<Reserva> reservarApos(CountDownLatch largada, ServicoProcessamentoOptIn servico) throws InterruptedException {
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
                "signataria.opt-in.processamento.habilitado=false",
                "signataria.opt-in.impedimentos[0].financiador-id=" + FINANCIADOR_ID,
                "signataria.opt-in.impedimentos[0].financiador-cnpj=" + CNPJ_FINANCIADOR.valor(),
                "signataria.opt-in.impedimentos[0].sacador-cnpj-origem=" + CNPJ_SACADOR.valor(),
                "signataria.opt-in.impedimentos[0].situacao=AUSENCIA_COMPROVADA",
                "signataria.opt-in.impedimentos[0].referencia=consulta-ficticia",
                "signataria.opt-in.impedimentos[0].valido-desde=" + RECEBIDO,
                "signataria.opt-in.impedimentos[0].valido-ate=" + FIM));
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
        FonteTempoOperacional tempoControlavel(Clock relogio) {
            return relogio::instant;
        }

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
