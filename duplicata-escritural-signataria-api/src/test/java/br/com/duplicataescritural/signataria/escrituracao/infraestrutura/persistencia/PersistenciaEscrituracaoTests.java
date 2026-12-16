package br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ConsultaEscrituracaoAgenda;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoConsultaDuplicatas;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ProcessamentoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@Testcontainers
@SpringBootTest(properties = "signataria.escrituracao.processamento.habilitado=false")
@Import(PersistenciaEscrituracaoTests.RelogioTeste.class)
class PersistenciaEscrituracaoTests {
    private static final Instant ADMISSAO_LEGADA = Instant.parse("2026-11-12T15:00:00Z");


    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRESQL = new PostgresqlSignataria();

    @Autowired SacadorRepository sacadores;
    @Autowired ProcessamentoEscrituracaoRepository processamentos;
    @Autowired ServicoEscrituracao servico;
    @Autowired ConsultaEscrituracaoAgenda consultaAgenda;
    @Autowired ServicoConsultaDuplicatas consultaLegada;
    @Autowired ServicoProcessamentoEscrituracao worker;
    @Autowired DuplicataRepository duplicatas;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void limparBancoDescartavel() {
        processamentos.deleteAllInBatch();
        duplicatas.deleteAllInBatch();
        sacadores.deleteAllInBatch();
    }

    @Test
    void salvaEConsultaSacadorComCnpjAlfanumericoPeloJpa() {
        var sacador = new Sacador(UUID.randomUUID(), new Cnpj("12.abc.345/01de-35"), "Sacador JPA",
                ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true);
        sacadores.saveAndFlush(sacador);

        var recuperado = sacadores.findById(sacador.id()).orElseThrow();
        assertThat(recuperado.fotografia()).isEqualTo(sacador.fotografia());
        assertThat(jdbc.sql("SELECT cnpj FROM escrituradora.sacador WHERE id = :id").param("id", sacador.id())
                .query(String.class).single()).isEqualTo("12ABC34501DE35");
    }

    @Test
    void consultaPorJpaJsonGravadoNoFormatoAnteriorSemMigracao() {
        var sacador = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        UUID id = UUID.randomUUID();
        String dadosAnteriores = """
                {"sacado":{"cnpj":"12ABC34501DE35","nome":"Sacado de Teste","domicilio":{
                "logradouro":"Rua de Teste","numero":"10","bairro":"Centro","cep":"01001000",
                "municipioIbge":"3550308","uf":"SP"}},"tipoDuplicata":"MERCANTIL","numeroDuplicata":"DUP-1",
                "numeroFatura":"FAT-1","numeroParcela":1,"dataFaturamento":"2024-01-10",
                "dataVencimento":"2024-02-10","valorFatura":100.00,"valorDuplicata":100.00,
                "documentoFiscal":{"tipo":"NFE","numero":"123","serie":"1"}}
                """;
        String fotografiaAnterior = """
                {"id":"%s","cnpj":{"valor":"11222333000181"},"nome":"Sacador de Teste","domicilio":{
                "logradouro":"Rua de Teste","numero":"10","bairro":"Centro","cep":"01001000",
                "municipioIbge":"3550308","uf":"SP"},"inicioOperacao":"2020-01-01","habilitado":true}
                """.formatted(sacador.id());
        jdbc.sql("""
                INSERT INTO escrituradora.processamento_escrituracao
                    (id, sacador_id, operacao, chave_idempotencia, dados, sacador_no_recebimento,
                     recebido_em, proxima_execucao_em, estado)
                VALUES (:id, :sacador, 'ESCRITURACAO_MANUAL', 'formato-anterior', CAST(:dados AS jsonb),
                    CAST(:fotografia AS jsonb), :admissao, :admissao, 'PENDENTE')
                """).param("id", id).param("sacador", sacador.id()).param("dados", dadosAnteriores)
                .param("fotografia", fotografiaAnterior).param("admissao", ADMISSAO_LEGADA.atOffset(ZoneOffset.UTC)).update();

        var recuperado = processamentos.findByIdAndSacadorId(id, sacador.id()).orElseThrow();
        assertThat(recuperado.dados()).isEqualTo(ExemploEscrituracao.dados());
        assertThat(recuperado.sacadorNoRecebimento()).isEqualTo(sacador.fotografia());
        assertThat(recuperado.recebidoEm()).isEqualTo(ADMISSAO_LEGADA);
        assertThat(recuperado.proximaExecucaoEm()).isEqualTo(ADMISSAO_LEGADA);
        assertThat(recuperado.estado()).isEqualTo(ProcessamentoEscrituracao.Estado.PENDENTE);
        worker.processarProximo();
        var concluido = processamentos.findById(id).orElseThrow();
        assertThat(concluido.estado()).isEqualTo(ProcessamentoEscrituracao.Estado.CONCLUIDO);
        assertThat(concluido.tentativas()).isEqualTo(1);
        assertThat(concluido.escrituradaEm()).isEqualTo(ADMISSAO_LEGADA);
        assertThat(concluido.dados()).isEqualTo(recuperado.dados());
        assertThat(concluido.sacadorNoRecebimento()).isEqualTo(recuperado.sacadorNoRecebimento());
        assertThat(duplicatas.findById(concluido.idDuplicata()).orElseThrow().dados()).isEqualTo(recuperado.dados());
    }

    @Test
    void hidrataIudNoSaveAndFlushEConservaAReferenciaEmOutraTransacao() {
        var sacador = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        var pedido = servico.receber(sacador.fotografia(), new ChaveIdempotencia("iud-jpa"), ExemploEscrituracao.dados());
        var nova = Duplicata.escriturar(pedido, Instant.now());
        assertThat(nova.id()).isNotNull();
        assertThat(nova.iud()).isNull();

        var iud = new TransactionTemplate(transactionManager).execute(status -> {
            var gerenciada = duplicatas.saveAndFlush(nova);
            assertThat(gerenciada.id()).isEqualTo(nova.id());
            assertThat(gerenciada.iud()).matches("0[0-9]{19}");
            return gerenciada.iud();
        });

        assertThat(duplicatas.findById(nova.id()).orElseThrow().iud()).isEqualTo(iud);
        verificarIudInvalido(nova.id(), null, "23502");
        verificarIudInvalido(nova.id(), "1234567890123456789", "23514");
        verificarIudInvalido(nova.id(), "0000000000000000000１", "23514");
        duplicatas.saveAndFlush(nova);
        assertThat(duplicatas.findById(nova.id()).orElseThrow().iud()).isEqualTo(iud);
    }

    @Test
    void forneceFatosDaAgendaNoInstanteDeReferenciaESomenteDoEstabelecimentoSolicitado() {
        var matriz = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        var filial = sacadores.saveAndFlush(new Sacador(UUID.randomUUID(), new Cnpj("11222333000262"),
                "Filial fictícia", matriz.domicilio(), matriz.inicioOperacao(), true));
        var alfanumerico = sacadores.saveAndFlush(new Sacador(UUID.randomUUID(), new Cnpj("12ABC34501DE35"),
                "Alfanumérico fictício", matriz.domicilio(), matriz.inicioOperacao(), true));
        var referencia = Instant.parse("2026-11-12T15:00:00.123456Z");
        var matrizEscriturada = escriturar(matriz, referencia);
        var filialEscriturada = escriturar(filial, referencia);
        var alfaEscriturada = escriturar(alfanumerico, referencia.plusNanos(1_000));
        var dados = matrizEscriturada.dados();

        assertThat(consultaAgenda.consultar(matriz.id(), matriz.cnpj(), referencia.minusNanos(1_000))).isEmpty();
        assertThat(consultaAgenda.consultar(matriz.id(), filial.cnpj(), referencia)).isEmpty();
        assertThat(consultaAgenda.consultar(filial.id(), matriz.cnpj(), referencia)).isEmpty();
        assertThat(consultaAgenda.consultar(matriz.id(), matriz.cnpj(), referencia)).containsExactly(
                new ConsultaEscrituracaoAgenda.FatosDuplicata(matrizEscriturada.id(), matrizEscriturada.iud(),
                        matriz.id(), matriz.cnpj(), new Cnpj(dados.sacado().cnpj()), dados.dataFaturamento(),
                        dados.dataVencimento(), dados.valorDuplicata(), referencia));
        assertThat(consultaAgenda.consultar(filial.id(), filial.cnpj(), referencia))
                .extracting(ConsultaEscrituracaoAgenda.FatosDuplicata::duplicataId).containsExactly(filialEscriturada.id());
        assertThat(consultaAgenda.consultar(alfanumerico.id(), alfanumerico.cnpj(), referencia)).isEmpty();
        assertThat(consultaAgenda.consultar(alfanumerico.id(), alfanumerico.cnpj(), referencia.plusNanos(1_000)))
                .extracting(ConsultaEscrituracaoAgenda.FatosDuplicata::iud).containsExactly(alfaEscriturada.iud());
        assertThat(consultaLegada.consultar(matriz.id(), matriz.cnpj(), 0, 10).getContent())
                .singleElement().satisfies(item -> assertThat(item.idDuplicata()).isEqualTo(matrizEscriturada.id()));
    }

    private Duplicata escriturar(Sacador sacador, Instant instante) {
        var pedido = servico.receber(sacador.fotografia(), new ChaveIdempotencia("projecao-agenda"), ExemploEscrituracao.dados());
        return duplicatas.saveAndFlush(Duplicata.escriturar(pedido, instante));
    }

    private void verificarIudInvalido(UUID id, String iud, String sqlState) {
        var falha = catchThrowableOfType(DataIntegrityViolationException.class, () ->
                jdbc.sql("UPDATE escrituradora.duplicata SET iud = :iud WHERE id = :id")
                        .param("iud", iud, java.sql.Types.VARCHAR).param("id", id).update());
        assertThat(falha).isNotNull();
        assertThat(falha.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                causa -> assertThat(causa.getSQLState()).isEqualTo(sqlState));
    }

    @Test
    void rollbackDesfazCadastroEAdmissaoNativaNaMesmaTransacao() {
        var sacador = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        var transacao = new TransactionTemplate(transactionManager);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        UUID outroSacador = UUID.randomUUID();

        assertThatIllegalStateException().isThrownBy(() -> transacao.executeWithoutResult(status -> {
            sacadores.saveAndFlush(new Sacador(outroSacador, new Cnpj("12ABC34501DE35"), "Outro Sacador",
                    ExemploEscrituracao.endereco(), LocalDate.of(2020, 1, 1), true));
            var processamento = servico.receber(sacador.fotografia(), new ChaveIdempotencia("rollback"),
                    ExemploEscrituracao.dados());
            assertThat(processamento.dados()).isEqualTo(ExemploEscrituracao.dados());
            assertThat(processamento.sacadorNoRecebimento()).isEqualTo(sacador.fotografia());
            assertThat(processamento.recebidoEm()).isEqualTo(ADMISSAO_LEGADA);
            assertThat(processamento.proximaExecucaoEm()).isEqualTo(processamento.recebidoEm());
            assertThat(processamentos.findByIdAndSacadorId(processamento.id(), sacador.id())).isPresent();
            throw new IllegalStateException("Falha simulada antes do commit");
        }));

        assertThat(sacadores.findById(outroSacador)).isEmpty();
        assertThat(sacadores.count()).isEqualTo(1);
        assertThat(processamentos.count()).isZero();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioTeste {
        @Bean
        @Primary
        FonteTempoOperacional tempoFixo() {
            return () -> ADMISSAO_LEGADA;
        }
    }
}
