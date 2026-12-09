package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.signataria.SignatariaApplication;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.DadosEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Diagnostico;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Reserva;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.AgendadorAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura.CatalogoDisponibilidadeSimulado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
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
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(properties = {
    "signataria.autenticacao-local.tokens[0].sha256=" + ProcessamentoAgendaTests.HASH,
    "signataria.autenticacao-local.tokens[0].financiador-id=" + ProcessamentoAgendaTests.ID_FINANCIADOR,
    "signataria.opt-in.impedimentos[0].financiador-id=" + ProcessamentoAgendaTests.ID_FINANCIADOR,
    "signataria.opt-in.impedimentos[0].financiador-cnpj=12ABC34501DE35",
    "signataria.opt-in.impedimentos[0].sacador-cnpj-origem=11222333000181",
    "signataria.opt-in.impedimentos[0].situacao=AUSENCIA_COMPROVADA",
    "signataria.opt-in.impedimentos[0].referencia=cenario-agenda",
    "signataria.opt-in.impedimentos[0].valido-desde=2026-11-12T08:00:00Z",
    "signataria.opt-in.impedimentos[0].valido-ate=2026-11-12T10:00:00Z"
})
@Import(ProcessamentoAgendaTests.ConfiguracaoRelogio.class)
class ProcessamentoAgendaTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final String ID_FINANCIADOR = "00000000-0000-0000-0000-000000000011";
    static final String HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final Financiador FINANCIADOR = new Financiador(UUID.fromString(ID_FINANCIADOR), new Cnpj("12ABC34501DE35"));
    private static final Cnpj FILIAL = new Cnpj("11222333000262");
    private static final Instant AGORA = Instant.parse("2026-11-12T09:00:00.123456Z");
    private static final Instant FIM = AGORA.plusSeconds(300);
    private static final AtomicReference<Instant> RELOGIO = new AtomicReference<>(AGORA);
    private static final LocalDate VENCIMENTO = LocalDate.of(2024, 2, 10);

    @Autowired ServicoAgenda servico;
    @Autowired ServicoProcessamentoAgenda worker;
    @Autowired ServicoProcessamentoOptIn workerOptIn;
    @Autowired ServicoEscrituracao escrituracao;
    @Autowired SacadorRepository sacadores;
    @Autowired DuplicataRepository duplicatas;
    @Autowired PlatformTransactionManager gerenciador;
    @Autowired JdbcClient jdbc;
    @Autowired ApplicationContext contexto;
    @MockitoSpyBean RepositorioAgenda repositorio;
    @MockitoSpyBean RepositorioOptIn optIns;
    @MockitoSpyBean RepositorioProcessamentoOptIn filaOptIn;
    @MockitoSpyBean CatalogoDisponibilidadeSimulado catalogo;

    private br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador matriz;
    private OptIn optIn;

    @BeforeEach
    void preparar() {
        RELOGIO.set(AGORA);
        jdbc.sql("TRUNCATE escrituradora.item_agenda, escrituradora.processamento_agenda, escrituradora.processamento_opt_in, "
                + "escrituradora.opt_in_rde, escrituradora.autorizacao_consulta, escrituradora.processamento_escrituracao, "
                + "escrituradora.duplicata, escrituradora.sacador").update();
        matriz = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        optIn = aprovar("agenda-principal");
    }

    @Test
    void capturaFotografiaIntegralComLimitesInclusivosMesmoSeORelogioAvancar() {
        var aberta = escriturar(matriz, "aberta", VENCIMENTO, "10", "11222333000181");
        var parcial = escriturar(matriz, "parcial", VENCIMENTO.plusDays(1), "20", "12ABC34501DE35");
        escriturar(matriz, "fora-valor", VENCIMENTO, "21", "11222333000181");
        escriturar(matriz, "fora-vencimento", VENCIMENTO.minusDays(1), "10", "11222333000181");
        escriturar(filial(), "outra", VENCIMENTO, "10", "11222333000181");
        var fatoAberta = evidencia(aberta, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO,
                Comprometimento.DESCONHECIDO, Bloqueio.CONFIRMADO, Bloqueio.DESCONHECIDO, AGORA.plusSeconds(1));
        var fatoParcial = evidencia(parcial, SituacaoDuplicata.ATIVA, SituacaoPagamento.PARCIALMENTE_LIQUIDADA,
                Comprometimento.COMPROMETIDA, Bloqueio.DESCONHECIDO, Bloqueio.CONFIRMADO, AGORA.plusSeconds(1));
        doAnswer(chamada -> {
            RELOGIO.set(AGORA.plusSeconds(2));
            return Optional.of(fatoAberta);
        }).when(catalogo).buscar(fatoAberta.duplicata());
        doReturn(Optional.of(fatoParcial)).when(catalogo).buscar(fatoParcial.duplicata());
        var comando = solicitar(new ParametrosAgenda(matriz.cnpj(), "Com filtros", Abrangencia.AGENDA_ATIVA, true,
                VENCIMENTO, VENCIMENTO.plusDays(1), new BigDecimal("10"), new BigDecimal("20")));
        var reserva = worker.reservarProximo().orElseThrow();
        worker.executar(reserva);
        var resultado = exigir(comando, Estado.CONCLUIDO, null, 2);
        assertThat(resultado.referenciaRecebiveisEm()).isEqualTo(AGORA);
        assertThat(resultado.materializadaEm()).isEqualTo(AGORA.plusSeconds(2));
        assertThat(resultado.autorizacaoDecididaEm()).isEqualTo(resultado.materializadaEm());
        conferirFotografia(comando, aberta, fatoAberta);
        conferirFotografia(comando, parcial, fatoParcial);
        worker.executar(reserva);
        worker.processarProximo();
        assertThat(ler(comando)).isEqualTo(resultado);
        assertThat(contarItens(comando)).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"NENHUMA,CONCLUIDO,", "CANCELADA,CONCLUIDO,", "LIQUIDADA,CONCLUIDO,",
        "SEM_EVIDENCIA,REJEITADO,EVIDENCIA_AUSENTE", "EXPIRADA,REJEITADO,EVIDENCIA_INVALIDA",
        "INDETERMINADA,REJEITADO,PERTENCA_INDETERMINADA", "FONTE_FALHOU,FALHA_DEFINITIVA,ERRO_TECNICO"})
    void distingueAgendaVaziaDeRejeicaoEDeFalha(String caso, Estado estado, Diagnostico diagnostico) {
        var comando = solicitar();
        if (!caso.equals("NENHUMA")) {
            var duplicata = escriturar(matriz, "membro");
            var ref = referencia(duplicata);
            switch (caso) {
                case "CANCELADA" -> cadastrar(evidencia(duplicata, SituacaoDuplicata.CANCELADA, SituacaoPagamento.EM_ABERTO));
                case "LIQUIDADA" -> cadastrar(evidencia(duplicata, SituacaoDuplicata.ATIVA, SituacaoPagamento.LIQUIDADA));
                case "EXPIRADA" -> cadastrar(evidencia(duplicata, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO,
                        Comprometimento.DESCONHECIDO, Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO, AGORA));
                case "INDETERMINADA" -> cadastrar(evidencia(duplicata, SituacaoDuplicata.DESCONHECIDA, SituacaoPagamento.EM_ABERTO));
                case "FONTE_FALHOU" -> doThrow(new IllegalStateException("Falha da fonte")).when(catalogo).buscar(ref);
                case "SEM_EVIDENCIA" -> { }
                default -> throw new AssertionError(caso);
            }
        }
        worker.processarProximo();
        exigir(comando, estado, diagnostico, 0);
    }

    @Test
    void filtroUnilateralDescartaCandidatoAntesDaEvidenciaENovaSolicitacaoTemOutraFotografia() {
        var membro = escriturar(matriz, "limite", VENCIMENTO, "10", "12ABC34501DE35");
        escriturar(matriz, "abaixo", VENCIMENTO, "9", "11222333000181");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var filtro = new ParametrosAgenda(matriz.cnpj(), "Filtro", Abrangencia.AGENDA_ATIVA, true,
                null, null, new BigDecimal("10"), null);
        var primeira = solicitar(filtro);
        worker.processarProximo();
        exigir(primeira, Estado.CONCLUIDO, null, 1);
        cadastrar(evidencia(membro, SituacaoDuplicata.CANCELADA, SituacaoPagamento.EM_ABERTO));
        var segunda = solicitar(filtro);
        worker.processarProximo();
        exigir(segunda, Estado.CONCLUIDO, null, 0);
        assertThat(segunda.referencias()).isNotEqualTo(primeira.referencias());
        assertThat(contarItens(primeira)).isOne();
    }

    @ParameterizedTest
    @CsvSource({"VENCIDO", "DESABILITADO", "FINANCIADOR_DIVERGENTE", "FILIAL", "CANCELADO_COM_NOVA_CONCESSAO"})
    void rejeitaEmNovaTransacaoQuandoOptInOriginalNaoAutoriza(String caso) {
        var comando = solicitar();
        var duplicata = escriturar(matriz, "membro");
        cadastrar(evidencia(duplicata, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        switch (caso) {
            case "VENCIDO" -> RELOGIO.set(FIM);
            case "DESABILITADO" -> jdbc.sql("UPDATE escrituradora.sacador SET habilitado = false WHERE id = :id")
                    .param("id", matriz.id()).update();
            case "FINANCIADOR_DIVERGENTE" -> jdbc.sql("UPDATE escrituradora.processamento_agenda SET financiador_cnpj = :cnpj WHERE id = :id")
                    .param("id", comando.id()).param("cnpj", matriz.cnpj().valor()).update();
            case "FILIAL" -> {
                var filial = filial();
                jdbc.sql("UPDATE escrituradora.processamento_agenda SET sacador_id = :sacador, sacador_cnpj = :cnpj WHERE id = :id")
                        .param("id", comando.id()).param("sacador", filial.id()).param("cnpj", filial.cnpj().valor()).update();
            }
            case "CANCELADO_COM_NOVA_CONCESSAO" -> {
                solicitarOptOut(false);
                workerOptIn.processarProximo();
                assertThat(optIns.buscarPorId(optIn.id()).orElseThrow().optIn().estado()).isEqualTo(OptIn.Estado.CANCELADO);
                aprovar("nova-concessao");
            }
            default -> throw new AssertionError(caso);
        }
        worker.processarProximo();
        var resultado = exigir(comando, Estado.REJEITADO, Diagnostico.AUTORIZACAO_INDISPONIVEL, 0);
        assertThat(resultado.tentativaIniciadaEm()).isNull();
        assertThat(resultado.reservaToken()).isNull();
    }

    @Test
    void expiraVigenciaDepoisDeInserirFotografiaCompletaEReverteTudo() {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        // A vigência acaba dentro desta reserva.
        RELOGIO.set(FIM.minusSeconds(10));
        var reserva = worker.reservarProximo().orElseThrow();
        doAnswer(chamada -> {
            chamada.callRealMethod();
            assertThat(contarItens(comando)).isOne();
            RELOGIO.set(FIM);
            return null;
        }).when(alvoRepositorio()).inserirItens(eq(reserva), any(), any());
        worker.executar(reserva);
        exigir(comando, Estado.REJEITADO, Diagnostico.AUTORIZACAO_INDISPONIVEL, 0);
    }

    @Test
    void expiraReservaAposSqlDeConclusaoEReverteAntesDoCommit() {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        var reserva = worker.reservarProximo().orElseThrow();
        var expira = reservaExpira(comando);
        doAnswer(chamada -> {
            chamada.callRealMethod();
            assertThat(contarItens(comando)).isOne();
            RELOGIO.set(expira);
            return null;
        }).when(alvoRepositorio()).concluir(eq(reserva), any(), any(), any(), any());
        worker.executar(reserva);
        assertThat(exigir(comando, Estado.EM_EXECUCAO, null, 0).tentativaIniciadaEm()).isNull();
        assertThat(worker.reservarProximo()).isEmpty();
        exigir(comando, Estado.PENDENTE, Diagnostico.RESERVA_EXPIRADA, 0);
    }

    @Test
    void falhaNoSegundoItemDoLoteReverteOPrimeiroEEncerraSemRetry() {
        var primeiro = escriturar(matriz, "membro1");
        var segundo = escriturar(matriz, "membro2");
        cadastrar(evidencia(primeiro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        cadastrar(evidencia(segundo, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        doAnswer(chamada -> {
            List<ItemAgenda> itens = chamada.getArgument(1);
            assertThat(itens).hasSize(2);
            itens.set(1, itens.getFirst()); // A constraint de UUID/IUD dispara no segundo INSERT real.
            return chamada.callRealMethod();
        }).when(alvoRepositorio()).inserirItens(any(), any(), any());
        worker.processarProximo();
        assertThat(exigir(comando, Estado.FALHA_DEFINITIVA, Diagnostico.ERRO_TECNICO, 0).tentativas()).isOne();
    }

    @Test
    void aplicaBackoffEEncerraAposTresFalhasRecuperaveis() {
        var comando = solicitar();
        var membro = escriturar(matriz, "membro");
        doThrow(new TransientDataAccessResourceException("Falha transitória controlada")).when(catalogo).buscar(referencia(membro));
        worker.processarProximo();
        assertThat(exigir(comando, Estado.PENDENTE, Diagnostico.FALHA_TRANSITORIA, 0).proximaTentativaEm())
                .isEqualTo(AGORA.plusSeconds(5));
        RELOGIO.set(AGORA.plusSeconds(5).minusNanos(1_000));
        assertThat(worker.reservarProximo()).isEmpty();
        RELOGIO.set(AGORA.plusSeconds(5));
        worker.processarProximo();
        assertThat(exigir(comando, Estado.PENDENTE, Diagnostico.FALHA_TRANSITORIA, 0).proximaTentativaEm())
                .isEqualTo(AGORA.plusSeconds(35));
        RELOGIO.set(AGORA.plusSeconds(35));
        worker.processarProximo();
        assertThat(exigir(comando, Estado.FALHA_DEFINITIVA, Diagnostico.TENTATIVAS_ESGOTADAS, 0).tentativas()).isEqualTo(3);
    }

    @Test
    void pulaLinhaBloqueadaEWorkersConcorrentesTemReservasExclusivas() throws Exception {
        var primeiro = solicitar();
        RELOGIO.set(AGORA.plusSeconds(1));
        var segundo = solicitar();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            new TransactionTemplate(gerenciador).executeWithoutResult(status -> {
                repositorio.bloquear(primeiro.id()).orElseThrow();
                assertThat(obter(executor.submit(worker::reservarProximo)).orElseThrow().id()).isEqualTo(segundo.id());
            });
            var largada = new CountDownLatch(1);
            var a = executor.submit(() -> { aguardar(largada); return worker.reservarProximo(); });
            var b = executor.submit(() -> { aguardar(largada); return worker.reservarProximo(); });
            largada.countDown();
            assertThat(List.of(obter(a), obter(b)).stream().flatMap(Optional::stream).map(Reserva::id))
                    .containsExactly(primeiro.id());
        }
        assertThat(ler(primeiro).tentativas()).isOne();
        assertThat(ler(segundo).tentativas()).isOne();
    }

    @Test
    void tokenTentativaEDiagnosticoObsoletoNaoAtravessamRecuperacao() throws Exception {
        var comando = solicitar();
        var membro = escriturar(matriz, "membro");
        var anterior = worker.reservarProximo().orElseThrow();
        doThrow(new TransientDataAccessResourceException("Falha da primeira execução")).when(catalogo).buscar(referencia(membro));
        var chegouAoRegistro = new CountDownLatch(1);
        var continuar = new CountDownLatch(1);
        var bloqueios = new AtomicInteger();
        doAnswer(chamada -> {
            if (bloqueios.incrementAndGet() == 2) {
                chegouAoRegistro.countDown();
                aguardar(continuar);
            }
            return chamada.callRealMethod();
        }).when(alvoRepositorio()).bloquear(comando.id());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var execucao = executor.submit(() -> worker.executar(anterior));
            try {
                aguardar(chegouAoRegistro);
                RELOGIO.set(reservaExpira(comando));
                assertThat(worker.reservarProximo()).isEmpty();
                var recuperado = exigir(comando, Estado.PENDENTE, Diagnostico.RESERVA_EXPIRADA, 0);
                RELOGIO.set(recuperado.proximaTentativaEm());
                var atual = worker.reservarProximo().orElseThrow();
                assertThat(atual.token()).isNotEqualTo(anterior.token());
                assertThat(atual.tentativa()).isEqualTo(2);
                worker.executar(new Reserva(atual.id(), anterior.token(), atual.tentativa()));
                worker.executar(new Reserva(atual.id(), atual.token(), anterior.tentativa()));
                assertThatThrownBy(() -> new TransactionTemplate(gerenciador).executeWithoutResult(status ->
                        repositorio.registrarFalha(anterior, Estado.REJEITADO, Diagnostico.EVIDENCIA_AUSENTE, RELOGIO.get(), null)))
                        .isInstanceOf(OptimisticLockingFailureException.class);
                assertThat(exigir(comando, Estado.EM_EXECUCAO, null, 0).reserva()).isEqualTo(atual);
                cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
                worker.executar(atual);
                continuar.countDown();
                obter(execucao);
                worker.executar(anterior);
                exigir(comando, Estado.CONCLUIDO, null, 1);
            } finally {
                continuar.countDown();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void agendaComLockPrimeiroConfirmaAntesDoCancelamento(boolean peloSacador) {
        var membro = escriturar(matriz, "membro");
        var evidencia = evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO);
        var comando = solicitar();
        var cancelamento = solicitarOptOut(peloSacador);
        var pidAgenda = new CompletableFuture<Integer>();
        var pidOptOut = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        doAnswer(chamada -> {
            pidAgenda.complete(pid());
            aguardar(liberar);
            return Optional.of(evidencia);
        }).when(catalogo).buscar(evidencia.duplicata());
        doAnswer(chamada -> {
            pidOptOut.complete(pid());
            var leitura = chamada.callRealMethod();
            var processo = servico.consultarProcessamento(FINANCIADOR, comando.referencias().processamento()).orElseThrow();
            assertThat(processo.estado()).isEqualTo(Estado.CONCLUIDO);
            assertThat(contarItens(comando)).isOne();
            return leitura;
        }).when(AopTestUtils.<RepositorioOptIn>getUltimateTargetObject(optIns)).bloquearParaCancelamento(optIn.id());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var agenda = executor.submit(worker::processarProximo);
            try {
                var leitor = obter(pidAgenda);
                var optOut = executor.submit(workerOptIn::processarProximo);
                aguardarBloqueio(obter(pidOptOut), leitor);
                assertThat(contarItens(comando)).isZero();
                liberar.countDown();
                obter(agenda);
                obter(optOut);
            } finally {
                liberar.countDown();
            }
        }
        exigir(comando, Estado.CONCLUIDO, null, 1);
        assertThat(filaOptIn.buscarPorId(cancelamento).orElseThrow().estado().name()).isEqualTo("CONCLUIDO");
    }

    @ParameterizedTest
    @CsvSource({"true,CONFIRMA", "false,CONFIRMA", "true,REVERTE", "false,REVERTE", "true,EXPIRA_RESERVA", "false,EXPIRA_RESERVA"})
    void agendaAguardaOptOutERespeitaResultadoEValidadeDaReserva(boolean peloSacador, String desfecho) {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        var reserva = worker.reservarProximo().orElseThrow();
        var vencimentoReserva = reservaExpira(comando);
        var cancelamento = solicitarOptOut(peloSacador);
        var pidAgenda = new CompletableFuture<Integer>();
        var pidOptOut = new CompletableFuture<Integer>();
        var liberar = new CountDownLatch(1);
        doAnswer(chamada -> {
            chamada.callRealMethod();
            pidOptOut.complete(pid());
            aguardar(liberar);
            if (!desfecho.equals("CONFIRMA")) {
                throw new TransientDataAccessResourceException("Rollback controlado do cancelamento");
            }
            return null;
        }).when(AopTestUtils.<RepositorioProcessamentoOptIn>getUltimateTargetObject(filaOptIn))
                .concluir(any(), any(), any(), any());
        doAnswer(chamada -> {
            chamada.callRealMethod();
            pidAgenda.complete(pid());
            return null;
        }).when(alvoRepositorio()).iniciar(eq(reserva), any());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var optOut = executor.submit(workerOptIn::processarProximo);
            try {
                var escritor = obter(pidOptOut);
                var agenda = executor.submit(() -> worker.executar(reserva));
                aguardarBloqueio(obter(pidAgenda), escritor);
                assertThat(contarItens(comando)).isZero();
                if (desfecho.equals("EXPIRA_RESERVA")) {
                    RELOGIO.set(vencimentoReserva);
                }
                liberar.countDown();
                obter(optOut);
                obter(agenda);
            } finally {
                liberar.countDown();
            }
        }
        switch (desfecho) {
            case "CONFIRMA" -> {
                exigir(comando, Estado.REJEITADO, Diagnostico.AUTORIZACAO_INDISPONIVEL, 0);
                assertThat(filaOptIn.buscarPorId(cancelamento).orElseThrow().estado().name()).isEqualTo("CONCLUIDO");
            }
            case "REVERTE" -> {
                exigir(comando, Estado.CONCLUIDO, null, 1);
                assertThat(optIns.buscarPorId(optIn.id()).orElseThrow().optIn().estado()).isEqualTo(OptIn.Estado.APROVADO);
            }
            case "EXPIRA_RESERVA" -> {
                assertThat(exigir(comando, Estado.EM_EXECUCAO, null, 0).tentativaIniciadaEm()).isNull();
                assertThat(worker.reservarProximo()).isEmpty();
                exigir(comando, Estado.PENDENTE, Diagnostico.RESERVA_EXPIRADA, 0);
            }
            default -> throw new AssertionError(desfecho);
        }
    }

    @Test
    void agendadorCondicionalRecuperaReservaDeOutroContextoEMaterializaComCatalogoConfigurado() {
        assertThat(contexto.getBeansOfType(AgendadorAgenda.class)).isEmpty();
        var membro = escriturar(matriz, "catalogo");
        var comando = solicitar();
        var anterior = worker.reservarProximo().orElseThrow();
        RELOGIO.set(reservaExpira(comando));
        try (var reiniciado = new SpringApplicationBuilder(SignatariaApplication.class, ConfiguracaoRelogio.class)
                .run("--spring.profiles.active=local", "--server.port=0",
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--signataria.autenticacao-local.tokens[0].sha256=" + HASH,
                        "--signataria.autenticacao-local.tokens[0].financiador-id=" + ID_FINANCIADOR,
                        "--signataria.agenda.processamento.habilitado=true",
                        "--signataria.agenda.processamento.polling=25ms",
                        "--signataria.disponibilidade.origem=CATALOGO_AGENDA",
                        "--signataria.disponibilidade.versao=1",
                        "--signataria.disponibilidade.origem-escrituracao=SIGNATARIA_LOCAL",
                        "--signataria.disponibilidade.evidencias[0].duplicata-id=" + membro.id(),
                        "--signataria.disponibilidade.evidencias[0].sacador-id=" + matriz.id(),
                        "--signataria.disponibilidade.evidencias[0].cnpj-sacador=" + matriz.cnpj().valor(),
                        "--signataria.disponibilidade.evidencias[0].referencia-em=" + membro.escrituradaEm(),
                        "--signataria.disponibilidade.evidencias[0].valida-ate=" + FIM,
                        "--signataria.disponibilidade.evidencias[0].situacao=ATIVA",
                        "--signataria.disponibilidade.evidencias[0].pagamento=EM_ABERTO",
                        "--signataria.disponibilidade.evidencias[0].comprometimento=DESCONHECIDO",
                        "--signataria.disponibilidade.evidencias[0].bloqueio-sacador=DESCONHECIDO",
                        "--signataria.disponibilidade.evidencias[0].bloqueio-judicial=DESCONHECIDO")) {
            assertThat(reiniciado.getBeansOfType(AgendadorAgenda.class)).hasSize(1);
            await().atMost(8, TimeUnit.SECONDS).untilAsserted(() ->
                    exigir(comando, Estado.PENDENTE, Diagnostico.RESERVA_EXPIRADA, 0));
            RELOGIO.set(ler(comando).proximaTentativaEm());
            await().atMost(8, TimeUnit.SECONDS).untilAsserted(() -> exigir(comando, Estado.CONCLUIDO, null, 1));
            var outra = reiniciado.getBean(ServicoAgenda.class).solicitar(FINANCIADOR, optIn.identificadorExterno().orElseThrow(),
                    comando.parametros());
            await().atMost(8, TimeUnit.SECONDS).untilAsserted(() -> exigir(outra, Estado.CONCLUIDO, null, 1));
            worker.executar(anterior);
            assertThat(exigir(comando, Estado.CONCLUIDO, null, 1).tentativas()).isEqualTo(2);
        }
    }

    private RepositorioAgenda alvoRepositorio() {
        return AopTestUtils.getUltimateTargetObject(repositorio);
    }

    private int pid() {
        return jdbc.sql("SELECT pg_backend_pid()").query(Integer.class).single();
    }

    private void aguardarBloqueio(int espera, int dono) {
        await().pollInterval(10, TimeUnit.MILLISECONDS).atMost(4, TimeUnit.SECONDS).until(() ->
                jdbc.sql("SELECT :dono = ANY(pg_blocking_pids(:espera))").param("dono", dono).param("espera", espera)
                        .query(Boolean.class).single());
    }

    private br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador filial() {
        return sacadores.saveAndFlush(new br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador(UUID.randomUUID(),
                FILIAL, "Filial", matriz.domicilio(), matriz.inicioOperacao(), true));
    }

    private OptIn aprovar(String codigo) {
        var informado = AGORA.minusSeconds(120);
        var sacador = new Sacador(matriz.id(), matriz.cnpj());
        var parametros = new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, informado, FIM);
        var dados = new DadosOptIn(FINANCIADOR, sacador, codigo, AGORA.atZone(ZoneOffset.UTC).toLocalDate(), parametros);
        var anuencia = new AnuenciaOptIn(FINANCIADOR, sacador, codigo, dados.dataAutorizacao(), parametros);
        var autorizado = OptIn.informar(UUID.randomUUID(), FINANCIADOR, dados, Optional.of(anuencia), informado, FIM);
        autorizado.vincularIdentificadorExterno(UUID.randomUUID().toString());
        autorizado.aprovar(sacador, informado, informado);
        optIns.incluir(autorizado);
        return autorizado;
    }

    private ProcessamentoAgenda solicitar() {
        return solicitar(new ParametrosAgenda(matriz.cnpj(), "Agenda", Abrangencia.AGENDA_ATIVA, true, null, null, null, null));
    }

    private ProcessamentoAgenda solicitar(ParametrosAgenda parametros) {
        return servico.solicitar(FINANCIADOR, optIn.identificadorExterno().orElseThrow(), parametros);
    }

    private UUID solicitarOptOut(boolean peloSacador) {
        return peloSacador
                ? workerOptIn.solicitarOptOutPeloSacador(new SacadorAutenticado(matriz.fotografia()), optIn.id())
                : workerOptIn.solicitarOptOutPeloFinanciador(
                        new FinanciadorAutenticado(FINANCIADOR.id(), Optional.of(FINANCIADOR.documento())), optIn.id());
    }

    private Duplicata escriturar(br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador sacador, String numero) {
        return escriturar(sacador, numero, VENCIMENTO, "100", "12ABC34501DE35");
    }

    private Duplicata escriturar(br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador sacador, String numero,
            LocalDate vencimento, String valor, String cnpjSacado) {
        var modelo = ExemploEscrituracao.dados();
        var sacado = new DadosEscrituracao.Sacado(cnpjSacado, "Sacado", modelo.sacado().domicilio());
        var face = new BigDecimal(valor).setScale(2);
        var dados = new DadosEscrituracao(sacado, modelo.tipoDuplicata(), numero, numero, 1,
                modelo.dataFaturamento(), vencimento, face, face, modelo.documentoFiscal());
        var pedido = escrituracao.receber(sacador.fotografia(), new ChaveIdempotencia("agenda-" + numero), dados);
        return duplicatas.saveAndFlush(Duplicata.escriturar(pedido, AGORA.minusSeconds(1)));
    }

    private static ReferenciaDuplicata referencia(Duplicata duplicata) {
        return new ReferenciaDuplicata("SIGNATARIA_LOCAL", duplicata.id(), duplicata.sacadorId(), duplicata.sacadorCnpj());
    }

    private EvidenciaDisponibilidade evidencia(Duplicata duplicata, SituacaoDuplicata situacao, SituacaoPagamento pagamento) {
        return evidencia(duplicata, situacao, pagamento, Comprometimento.DESCONHECIDO,
                Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO, FIM);
    }

    private EvidenciaDisponibilidade evidencia(Duplicata duplicata, SituacaoDuplicata situacao, SituacaoPagamento pagamento,
            Comprometimento comprometimento, Bloqueio sacador, Bloqueio judicial, Instant validaAte) {
        return new EvidenciaDisponibilidade(referencia(duplicata), catalogo.fonte(), duplicata.escrituradaEm(),
                validaAte, situacao, pagamento, comprometimento, sacador, judicial);
    }

    private void cadastrar(EvidenciaDisponibilidade evidencia) {
        doReturn(Optional.of(evidencia)).when(catalogo).buscar(evidencia.duplicata());
    }

    private long contarItens(ProcessamentoAgenda processo) {
        return jdbc.sql("SELECT count(*) FROM escrituradora.item_agenda WHERE processamento_id = :id")
                .param("id", processo.id()).query(Long.class).single();
    }

    private Instant reservaExpira(ProcessamentoAgenda comando) {
        return ler(comando).reservaExpiraEm();
    }

    private ProcessamentoAgenda ler(ProcessamentoAgenda comando) {
        return new TransactionTemplate(gerenciador).execute(status -> repositorio.bloquear(comando.id()).orElseThrow());
    }

    private ProcessamentoAgenda exigir(ProcessamentoAgenda comando, Estado estado, Diagnostico diagnostico, int itens) {
        var resultado = ler(comando);
        assertThat(resultado.estado()).isEqualTo(estado);
        assertThat(resultado.diagnostico()).isEqualTo(diagnostico == null ? null : diagnostico.name());
        assertThat(resultado.referencias()).isEqualTo(comando.referencias());
        assertThat(contarItens(comando)).isEqualTo(itens);
        return resultado;
    }

    private void conferirFotografia(ProcessamentoAgenda comando, Duplicata duplicata, EvidenciaDisponibilidade evidencia) {
        var linha = jdbc.sql("SELECT * FROM escrituradora.item_agenda WHERE processamento_id = :proc AND duplicata_id = :dup")
                .param("proc", comando.id()).param("dup", duplicata.id()).query().singleRow();
        assertThat(linha).containsEntry("iud", duplicata.iud())
                .containsEntry("sacado_cnpj", duplicata.dados().sacado().cnpj())
                .containsEntry("faturamento", java.sql.Date.valueOf(duplicata.dados().dataFaturamento()))
                .containsEntry("vencimento", java.sql.Date.valueOf(duplicata.dados().dataVencimento()))
                .containsEntry("valor_face", duplicata.dados().valorDuplicata())
                .containsEntry("escriturada_em", java.sql.Timestamp.from(duplicata.escrituradaEm()))
                .containsEntry("evidencia_origem", evidencia.fonte().origem())
                .containsEntry("evidencia_versao", evidencia.fonte().versao())
                .containsEntry("evidencia_origem_escrituracao", evidencia.fonte().origemEscrituracao())
                .containsEntry("evidencia_referencia_em", java.sql.Timestamp.from(evidencia.referenciaEm()))
                .containsEntry("evidencia_valida_ate", java.sql.Timestamp.from(evidencia.validaAte()))
                .containsEntry("evidencia_pagamento", evidencia.pagamento().name())
                .containsEntry("evidencia_comprometimento", evidencia.comprometimento().name())
                .containsEntry("evidencia_bloqueio_sacador", evidencia.bloqueioSacador().name())
                .containsEntry("evidencia_bloqueio_judicial", evidencia.bloqueioJudicial().name());
    }

    private static void aguardar(CountDownLatch barreira) {
        try {
            assertThat(barreira.await(6, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new AssertionError(falha);
        }
    }

    private static <T> T obter(java.util.concurrent.Future<T> tarefa) {
        try {
            return tarefa.get(8, TimeUnit.SECONDS);
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new AssertionError(falha);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException falha) {
            throw new AssertionError(falha);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ConfiguracaoRelogio {
        @Bean @Primary
        Clock relogioProcessamentoAgenda() {
            return new Clock() {
                @Override public Instant instant() { return RELOGIO.get(); }
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instant(), zona); }
            };
        }
    }
}
