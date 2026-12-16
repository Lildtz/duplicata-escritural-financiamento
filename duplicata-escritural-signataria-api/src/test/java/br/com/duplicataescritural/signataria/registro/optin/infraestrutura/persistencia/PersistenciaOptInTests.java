package br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.IdentidadeOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Papel;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.AutorCancelamento;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest
class PersistenciaOptInTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRESQL = new PostgresqlSignataria();

    private static final Financiador FINANCIADOR = new Financiador(UUID.randomUUID(), new Cnpj("11222333000181"));
    private static final Sacador SACADOR = new Sacador(UUID.randomUUID(), new Cnpj("12ABC34501DE35"));
    private static final Instant INFORME = Instant.parse("2026-11-12T09:00:00.123451Z");
    private static final Instant LIMITE = INFORME.plusSeconds(7200);
    private static final Instant MANIFESTACAO = INFORME.plusSeconds(300).plusNanos(1000);
    private static final Instant EFETIVACAO = MANIFESTACAO.plusNanos(2000);
    private static final Instant CANCELAMENTO = EFETIVACAO.plusSeconds(900).plusNanos(3000);
    private static final Instant FIM = INFORME.plusSeconds(86400);

    @Autowired RepositorioOptIn repositorio;
    @Autowired JdbcClient jdbc;
    @Autowired EntityManager entidades;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void preservaInformePendenteEAnuenciaSeparadaSemIdentificadorExterno() {
        var original = novoOptIn();
        repositorio.incluir(original);
        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();

        assertThat(recuperado.id()).isEqualTo(original.id());
        assertThat(recuperado.dados()).isEqualTo(original.dados());
        assertThat(recuperado.anuencia()).isEqualTo(original.anuencia());
        assertThat(recuperado.informadoEm()).isEqualTo(INFORME);
        assertThat(recuperado.limiteManifestacao()).isEqualTo(LIMITE);
        assertThat(recuperado.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(recuperado.identificadorExterno()).isEmpty();
        assertThat(recuperado.manifestacao()).isEmpty();
        assertThat(recuperado.cancelamento()).isEmpty();
        assertThat(autoriza(recuperado, EFETIVACAO)).isFalse();
        assertThat(repositorio.buscarPorId(UUID.randomUUID())).isEmpty();
        assertThat(repositorio.buscarPorIdentificadorExterno("inexistente")).isEmpty();
        assertThat(repositorio.buscarPorIdentificadorExterno(null)).isEmpty();
        var titular = new IdentidadeOptIn(Papel.FINANCIADOR, FINANCIADOR.id(), FINANCIADOR.documento());
        assertThat(repositorio.buscarDoTitular(titular, null)).isEmpty();
    }

    @Test
    void permiteRepetirCodigoDeAutorizacaoSemConfundiLoComIdentificadorExterno() {
        var primeiro = inserirOptIn();
        var segundo = inserirOptIn();
        assertThat(segundo.dados().codigoAutorizacao()).isEqualTo(primeiro.dados().codigoAutorizacao());
        assertThat(repositorio.buscarPorId(primeiro.id())).isPresent();
        assertThat(repositorio.buscarPorId(segundo.id())).isPresent();
    }

    @Test
    void atribuiIdentificadorOpacoPosteriormenteERecuperaPorEle() {
        var original = inserirOptIn();
        var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
        var identificador = "ref/" + UUID.randomUUID() + "/complemento";
        leitura.optIn().vincularIdentificadorExterno(identificador);
        repositorio.atualizar(leitura);

        var recuperado = repositorio.buscarPorIdentificadorExterno(identificador).orElseThrow().optIn();
        assertThat(recuperado.id()).isEqualTo(original.id());
        assertThat(recuperado.identificadorExterno()).contains(identificador);
        assertThatIllegalStateException().isThrownBy(() -> recuperado.vincularIdentificadorExterno("outra"));
    }

    @Test
    void rejeitaIdentificadorExternoDuplicadoSemPersistirParteDaAtualizacao() {
        var referencia = "ref/" + UUID.randomUUID();
        var titular = novoOptIn();
        titular.vincularIdentificadorExterno(referencia);
        repositorio.incluir(titular);
        var outro = inserirOptIn();
        var leitura = repositorio.buscarPorId(outro.id()).orElseThrow();
        leitura.optIn().vincularIdentificadorExterno(referencia);
        aprovar(leitura.optIn());

        assertThatThrownBy(() -> repositorio.atualizar(leitura)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(repositorio.buscarPorIdentificadorExterno(referencia).orElseThrow().optIn().id()).isEqualTo(titular.id());
        var recuperado = repositorio.buscarPorId(outro.id()).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(recuperado.identificadorExterno()).isEmpty();
    }

    @Test
    void preservaAprovacaoEAutorizacaoNasFronteirasTemporais() {
        var original = inserirOptIn();
        var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
        aprovar(leitura.optIn());
        repositorio.atualizar(leitura);
        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();

        assertThat(recuperado.estado()).isEqualTo(Estado.APROVADO);
        assertThat(recuperado.manifestacao()).contains(new OptIn.Manifestacao(
                Estado.APROVADO, Optional.empty(), MANIFESTACAO, EFETIVACAO));
        assertThat(recuperado.dados().parametros()).isEqualTo(original.dados().parametros());
        for (var instante : new Instant[]{EFETIVACAO.minusNanos(1_000), EFETIVACAO, FIM.minusNanos(1_000), FIM}) {
            assertThat(autoriza(recuperado, instante)).isEqualTo(autoriza(leitura.optIn(), instante));
        }
        assertThat(autoriza(recuperado, EFETIVACAO.minusNanos(1_000))).isFalse();
        assertThat(autoriza(recuperado, EFETIVACAO)).isTrue();
        assertThat(autoriza(recuperado, FIM.minusNanos(1_000))).isTrue();
        assertThat(autoriza(recuperado, FIM)).isFalse();
    }

    @Test
    void preservaFronteiraInicialDaVigenciaQuandoAprovacaoOcorreAntes() {
        var inicioVigencia = EFETIVACAO.plusNanos(1000);
        var original = novoOptIn(INFORME, inicioVigencia);
        aprovar(original);
        repositorio.incluir(original);
        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();

        assertThat(recuperado.dados().parametros().inicioVigencia()).isEqualTo(inicioVigencia);
        assertThat(autoriza(recuperado, EFETIVACAO)).isFalse();
        assertThat(autoriza(recuperado, inicioVigencia)).isTrue();
    }

    @Test
    void preservaRecusaEMotivoSemAutorizarAcesso() {
        var original = inserirOptIn();
        var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
        recusar(leitura.optIn());
        repositorio.atualizar(leitura);

        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(Estado.RECUSADO);
        assertThat(recuperado.manifestacao()).contains(new OptIn.Manifestacao(
                Estado.RECUSADO, Optional.of(MotivoRecusa.NAO_AUTORIZADO), MANIFESTACAO, EFETIVACAO));
        assertThat(autoriza(recuperado, EFETIVACAO)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(AutorCancelamento.class)
    void preservaCancelamentoEfetivadoESuasFronteiras(AutorCancelamento autor) {
        var original = novoOptIn();
        aprovar(original);
        repositorio.incluir(original);
        var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
        if (autor == AutorCancelamento.SACADOR) {
            var evidencia = new ImpedimentoOptOut(FINANCIADOR, "12ABC345", CANCELAMENTO,
                    ImpedimentoOptOut.Situacao.AUSENCIA_COMPROVADA);
            leitura.optIn().cancelarPeloSacador(SACADOR, Optional.of(evidencia), CANCELAMENTO);
        } else {
            leitura.optIn().cancelarPeloFinanciador(FINANCIADOR, CANCELAMENTO);
        }
        repositorio.atualizar(leitura);

        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(Estado.CANCELADO);
        assertThat(recuperado.cancelamento()).contains(new OptIn.Cancelamento(autor, CANCELAMENTO));
        assertThat(recuperado.manifestacao()).isEqualTo(original.manifestacao());
        assertThat(autoriza(recuperado, CANCELAMENTO.minusNanos(1_000))).isTrue();
        assertThat(autoriza(recuperado, CANCELAMENTO)).isFalse();
        assertThatIllegalStateException().isThrownBy(() -> aprovar(recuperado));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "inicio_vigencia = fim_vigencia",
            "limite_manifestacao = informado_em",
            "anuencia_codigo_autorizacao = 'codigo-divergente'",
            "resultado_manifestacao = 'RECUSADO', manifestada_em = informado_em, manifestacao_efetivada_em = informado_em",
            "resultado_manifestacao = 'APROVADO'",
            "autor_cancelamento = 'SACADOR', cancelamento_efetivado_em = informado_em",
            "autor_cancelamento = 'FINANCIADOR'"})
    void bancoRejeitaCombinacaoInconsistente(String alteracao) {
        var original = inserirOptIn();
        assertThatThrownBy(() -> jdbc.sql("UPDATE escrituradora.opt_in_rde SET " + alteracao + " WHERE id = :id")
                .param("id", original.id()).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(repositorio.buscarPorId(original.id()).orElseThrow().optIn().estado()).isEqualTo(Estado.PENDENTE);
    }

    @Test
    void reconstituicaoRejeitaCnpjComDigitosVerificadoresInvalidosMesmoQuandoFormatoPassaNoBanco() {
        var original = inserirOptIn();
        jdbc.sql("""
                UPDATE escrituradora.opt_in_rde
                SET financiador_cnpj = '11222333000180', anuencia_financiador_cnpj = '11222333000180'
                WHERE id = :id
                """).param("id", original.id()).update();

        assertThatThrownBy(() -> repositorio.buscarPorId(original.id()))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Dígitos verificadores");
    }

    @Test
    void rejeitaFracoesInferioresAMicrossegundoAntesDeGravarInformeOuManifestacao() {
        var impreciso = novoOptIn(INFORME.plusNanos(1), INFORME);
        assertThatThrownBy(() -> repositorio.incluir(impreciso))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("representável em microssegundos");
        assertThat(repositorio.buscarPorId(impreciso.id())).isEmpty();

        var original = inserirOptIn();
        var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
        leitura.optIn().aprovar(SACADOR, MANIFESTACAO, EFETIVACAO.plusNanos(500));
        assertThatThrownBy(() -> repositorio.atualizar(leitura))
                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("representável em microssegundos");
        assertThat(repositorio.buscarPorId(original.id()).orElseThrow().optIn().manifestacao()).isEmpty();
    }

    @Test
    void aprovarERecusarEmTransacoesIndependentesEfetivaUmaUnicaDecisao() throws Exception {
        var original = inserirOptIn();
        boolean primeiraVenceu = disputar(original.id(), PersistenciaOptInTests::aprovar, PersistenciaOptInTests::recusar);
        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(primeiraVenceu ? Estado.APROVADO : Estado.RECUSADO);
        assertThat(autoriza(recuperado, EFETIVACAO)).isEqualTo(primeiraVenceu);
    }

    @Test
    void alteracaoConcorrenteDaMesmaIdentidadeRejeitaLeituraObsoletaSemSobrescreverReferencia() throws Exception {
        var original = inserirOptIn();
        boolean primeiraVenceu = disputar(original.id(), optIn -> optIn.vincularIdentificadorExterno("ref-primeira"),
                optIn -> optIn.vincularIdentificadorExterno("ref-segunda"));

        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();
        assertThat(recuperado.identificadorExterno()).contains(primeiraVenceu ? "ref-primeira" : "ref-segunda");
    }

    @Test
    void locksCompartilhadosDaAgendaCoexistemEImpedemEscrita() {
        var original = novoOptIn();
        original.vincularIdentificadorExterno("ref/" + UUID.randomUUID());
        aprovar(original);
        repositorio.incluir(original);
        var referencia = original.identificadorExterno().orElseThrow();
        var titular = new IdentidadeOptIn(Papel.FINANCIADOR, FINANCIADOR.id(), FINANCIADOR.documento());
        var outraTransacao = transacaoIndependente();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(repositorio.compartilharDoTitular(titular, referencia)).isPresent();
            outraTransacao.executeWithoutResult(interna ->
                    assertThat(repositorio.compartilharDoTitular(titular, original.id())).isPresent());
            assertThatThrownBy(() -> outraTransacao.executeWithoutResult(interna ->
                    jdbc.sql("SELECT id FROM escrituradora.opt_in_rde WHERE id = :id FOR NO KEY UPDATE NOWAIT")
                            .param("id", original.id()).query(UUID.class).single()))
                    .rootCause().isInstanceOfSatisfying(SQLException.class,
                            erro -> assertThat(erro.getSQLState()).isEqualTo("55P03"));
        });
    }

    @Test
    void pessimisticWritePermiteKeyShareQueOForUpdateDoOptOutImpede() {
        var id = inserirOptIn().id();
        var outraTransacao = transacaoIndependente();
        var keyShare = jdbc.sql("SELECT id FROM escrituradora.opt_in_rde WHERE id = :id FOR KEY SHARE NOWAIT")
                .param("id", id);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(entidades.find(OptInPersistido.class, id, LockModeType.PESSIMISTIC_WRITE)).isNotNull();
            assertThatThrownBy(() -> outraTransacao.executeWithoutResult(interna ->
                    jdbc.sql("SELECT id FROM escrituradora.opt_in_rde WHERE id = :id FOR SHARE NOWAIT")
                            .param("id", id).query(UUID.class).single()))
                    .rootCause().isInstanceOfSatisfying(SQLException.class,
                            erro -> assertThat(erro.getSQLState()).isEqualTo("55P03"));
            var bloqueado = outraTransacao.execute(interna -> keyShare.query(UUID.class).single());
            assertThat(bloqueado).isEqualTo(id);
        });
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(repositorio.bloquearParaCancelamento(id)).isPresent();
            assertThatThrownBy(() -> outraTransacao.executeWithoutResult(interna -> keyShare.query(UUID.class).single()))
                    .rootCause().isInstanceOfSatisfying(SQLException.class,
                            erro -> assertThat(erro.getSQLState()).isEqualTo("55P03"));
        });
    }

    @Test
    void novaLeituraNaMesmaTransacaoObservaCancelamentoConfirmado() {
        var original = novoOptIn();
        original.vincularIdentificadorExterno("ref/" + UUID.randomUUID());
        aprovar(original);
        repositorio.incluir(original);
        var referencia = original.identificadorExterno().orElseThrow();
        var titular = new IdentidadeOptIn(Papel.FINANCIADOR, FINANCIADOR.id(), FINANCIADOR.documento());
        var cnpjAlheio = new IdentidadeOptIn(Papel.FINANCIADOR, FINANCIADOR.id(), SACADOR.cnpj());
        var outraTransacao = transacaoIndependente();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var primeira = repositorio.buscarDoTitular(titular, referencia).orElseThrow();
            assertThat(primeira.optIn().estado()).isEqualTo(Estado.APROVADO);
            assertThat(repositorio.buscarDoTitular(cnpjAlheio, referencia)).isEmpty();
            outraTransacao.executeWithoutResult(interna -> {
                var leitura = repositorio.bloquearParaCancelamento(original.id()).orElseThrow();
                leitura.optIn().cancelarPeloFinanciador(FINANCIADOR, CANCELAMENTO);
                repositorio.atualizar(leitura);
            });
            assertThat(repositorio.compartilharDoTitular(titular, original.id()).orElseThrow().optIn().estado())
                    .isEqualTo(Estado.CANCELADO);
            assertThat(repositorio.buscarPorId(original.id()).orElseThrow().optIn().estado()).isEqualTo(Estado.CANCELADO);
            assertThat(repositorio.buscarDoTitular(titular, referencia).orElseThrow().optIn().estado())
                    .isEqualTo(Estado.CANCELADO);
        });
    }

    private TransactionTemplate transacaoIndependente() {
        var transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setTimeout(3);
        return transacao;
    }

    @Test
    void rollbackDesfazEfeitoEIdentificadorNaMesmaTransacao() {
        var original = inserirOptIn();
        var referencia = "ref/" + UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var leitura = repositorio.buscarPorId(original.id()).orElseThrow();
            aprovar(leitura.optIn());
            leitura.optIn().vincularIdentificadorExterno(referencia);
            repositorio.atualizar(leitura);
            assertThat(repositorio.buscarPorIdentificadorExterno(referencia)).isPresent();
            status.setRollbackOnly();
        });

        var recuperado = repositorio.buscarPorId(original.id()).orElseThrow().optIn();
        assertThat(recuperado.estado()).isEqualTo(Estado.PENDENTE);
        assertThat(repositorio.buscarPorIdentificadorExterno(referencia)).isEmpty();
    }

    private boolean disputar(UUID id, Consumer<OptIn> primeira, Consumer<OptIn> segunda) throws Exception {
        var leiturasConcluidas = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var resultadoPrimeira = executor.submit(() -> tentarTransicao(id, primeira, leiturasConcluidas));
            var resultadoSegunda = executor.submit(() -> tentarTransicao(id, segunda, leiturasConcluidas));
            boolean primeiraEfetivada = resultadoPrimeira.get(15, TimeUnit.SECONDS);
            assertThat(resultadoSegunda.get(15, TimeUnit.SECONDS)).isNotEqualTo(primeiraEfetivada);
            return primeiraEfetivada;
        }
    }

    private boolean tentarTransicao(UUID id, Consumer<OptIn> transicao, CyclicBarrier leiturasConcluidas) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                var leitura = repositorio.buscarPorId(id).orElseThrow();
                transicao.accept(leitura.optIn());
                aguardarLeituras(leiturasConcluidas);
                repositorio.atualizar(leitura);
            });
            return true;
        } catch (OptimisticLockingFailureException obsoleta) {
            return false;
        }
    }

    private static void aguardarLeituras(CyclicBarrier leiturasConcluidas) {
        try {
            leiturasConcluidas.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrompida) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrompida);
        } catch (BrokenBarrierException | TimeoutException falha) {
            throw new AssertionError(falha);
        }
    }

    private OptIn inserirOptIn() {
        var optIn = novoOptIn();
        repositorio.incluir(optIn);
        return optIn;
    }

    private static OptIn novoOptIn() {
        return novoOptIn(INFORME, INFORME);
    }

    private static OptIn novoOptIn(Instant informadoEm, Instant inicioVigencia) {
        var dataAutorizacao = LocalDate.of(2026, 11, 11);
        var dados = new DadosOptIn(FINANCIADOR, SACADOR, "codigo-ficticio", dataAutorizacao,
                new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, inicioVigencia, FIM));
        var evidencia = new AnuenciaOptIn(FINANCIADOR, SACADOR, "codigo-ficticio", dataAutorizacao,
                new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, inicioVigencia, FIM));
        return OptIn.informar(UUID.randomUUID(), FINANCIADOR, dados, Optional.of(evidencia), informadoEm, LIMITE);
    }

    private static void aprovar(OptIn optIn) {
        optIn.aprovar(SACADOR, MANIFESTACAO, EFETIVACAO);
    }

    private static void recusar(OptIn optIn) {
        optIn.recusar(SACADOR, MotivoRecusa.NAO_AUTORIZADO, MANIFESTACAO, EFETIVACAO);
    }

    private static boolean autoriza(OptIn optIn, Instant instante) {
        return optIn.autoriza(FINANCIADOR, SACADOR, Abrangencia.AGENDA_ATIVA, instante);
    }
}
