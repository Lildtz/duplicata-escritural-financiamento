package br.com.duplicataescritural.signataria.registro.agenda.aplicacao;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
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
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.MedidaFinanceira.Motivo;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Diagnostico;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Estado;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda.Reserva;
import br.com.duplicataescritural.worker.registro.agenda.infraestrutura.AgendadorAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Alocacao;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Alvo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Base;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Cobertura;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Consolidado;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Declaracao;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Efeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Escopo;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.TipoEfeito;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaFinanceira.Valor;
import br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura.CatalogoDisponibilidadeSimulado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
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
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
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
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();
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
                + "escrituradora.outbox_escrituracao, escrituradora.duplicata, escrituradora.sacador").update();
        matriz = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
        optIn = aprovar("agenda-principal");
    }

    @Test
    void congelaEvidenciasEAgregaPorMedidaSemPublicarSubtotal() {
        var completo = escriturar(matriz, "completo");
        var incompleto = escriturar(matriz, "incompleto", VENCIMENTO.plusDays(1), "40", "12ABC34501DE35");
        cadastrar(evidencia(completo, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        cadastrar(evidencia(incompleto, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        cadastrarFinanceira(completo, "150.01", List.of(), "0", "0");

        var antiga = solicitar();
        worker.processarProximo();
        var fotografia = financeira(antiga);
        assertThat(fotografia.legada()).isFalse();
        assertThat(fotografia.unidadesRepresentadas()).hasSize(2);
        assertThat(fotografia.unidadesRepresentadas().getFirst().totais().saldoRemanescente().medida().valor())
                .isEqualByComparingTo("150.01");
        assertThat(fotografia.totais().saldoRemanescente()).isEqualTo(new CarteiraFinanceira.Total(
                MedidaFinanceira.desconhecido(Motivo.ITENS_INSUFICIENTES), 1, 1, 0));
        var evidencias = fotografia.unidadesRepresentadas().stream().flatMap(unidade -> unidade.itens().stream()).toList();
        assertThat(evidencias.getFirst().evidencia().proveniencia().duplicata()).isEqualTo(referencia(completo));
        assertThat(evidencias.getLast().evidencia().saldoRemanescente().motivo()).isEqualTo(Motivo.EVIDENCIA_AUSENTE);
        assertThat(servico.consultarCarteiraNominal(FINANCIADOR, antiga.referencias().agenda(), antiga.referencias().carteira())
                .orElseThrow().valorNominalTotal()).isEqualByComparingTo("140");

        cadastrarFinanceira(completo, "160.02", List.of(), "0", "0");
        cadastrarFinanceira(incompleto, "19.01", List.of(), "0", "0");
        var nova = solicitar();
        worker.processarProximo();
        assertThat(financeira(nova).totais().saldoRemanescente().medida().valor()).isEqualByComparingTo("179.03");
        assertThat(financeira(antiga)).isEqualTo(fotografia);
    }

    @Test
    void limitaAlocacoesDaMesmaUnidadeAoAlcanceComprovadoDoEfeito() {
        var primeira = escriturar(matriz, "unidade-1");
        var segunda = escriturar(matriz, "unidade-2");
        var alvo = new Alvo(Escopo.UNIDADE, null, matriz.cnpj().valor(), "12ABC34501DE35", VENCIMENTO);
        for (var duplicata : List.of(primeira, segunda)) {
            cadastrar(evidencia(duplicata, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
            var efeito = new Efeito("efeito-unitario", TipoEfeito.COMPROMETIMENTO, alvo,
                    AGORA.minusSeconds(60), FIM, valor("60"),
                    new Alocacao(duplicata.id(), duplicata.escrituradaEm(), FIM, valor("40")));
            cadastrarFinanceira(duplicata, "100", List.of(efeito), "40", "40");
        }

        var comando = solicitar();
        worker.processarProximo();
        var fotografia = financeira(comando);
        assertThat(fotografia.unidadesRepresentadas()).hasSize(1);
        assertThat(fotografia.totais().saldoRemanescente().medida().valor()).isEqualByComparingTo("200");
        assertThat(fotografia.totais().comprometimento().itensContraditorios()).isEqualTo(2);
        assertThat(fotografia.totais().conjuntoEfeitos().medida().valor()).isNull();
        assertThat(fotografia.unidadesRepresentadas().getFirst().totais()).isEqualTo(fotografia.totais());

        jdbc.sql("""
                UPDATE escrituradora.item_agenda
                SET evidencia_financeira = jsonb_set(jsonb_set(evidencia_financeira,
                    '{comprometimento}', '{"estado":"COMPROVADO","valor":40,"motivo":null}'),
                    '{conjuntoEfeitos}', '{"estado":"COMPROVADO","valor":40,"motivo":null}')
                WHERE processamento_id = :id AND duplicata_id = :duplicata
                """).param("id", comando.id()).param("duplicata", primeira.id()).update();
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "QUITACAO", "PAGAMENTO_CATEGORICO", "EFEITO_CATEGORICO", "CONSOLIDADOS" })
    void rejeitaDocumentoEstruturalmenteValidoComProvasIncompativeis(String caso) {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var alvo = new Alvo(Escopo.DUPLICATA, membro.id(), matriz.cnpj().valor(), null, null);
        var efeitos = List.of(
                new Efeito("gravame-1", TipoEfeito.COMPROMETIMENTO, alvo, membro.escrituradaEm(), FIM, valor("30"),
                        new Alocacao(membro.id(), membro.escrituradaEm(), FIM, valor("30"))),
                new Efeito("gravame-2", TipoEfeito.COMPROMETIMENTO, alvo, membro.escrituradaEm(), FIM, valor("25"),
                        new Alocacao(membro.id(), membro.escrituradaEm(), FIM, valor("25"))));
        cadastrarFinanceira(membro, "100", efeitos, "40", "40");
        var comando = solicitar();
        worker.processarProximo();
        assertThat(financeira(comando).totais().conjuntoEfeitos().medida().valor()).isEqualByComparingTo("40");

        var alteracao = switch (caso) {
            case "QUITACAO" -> """
                    evidencia_financeira = jsonb_set(evidencia_financeira, '{pagamento}', '"LIQUIDADA"')
                    """;
            case "PAGAMENTO_CATEGORICO" -> """
                    evidencia_financeira = jsonb_set(evidencia_financeira, '{pagamento}', '"PARCIALMENTE_LIQUIDADA"')
                    """;
            case "EFEITO_CATEGORICO" -> "evidencia_comprometimento = 'SEM_COMPROMETIMENTO'";
            case "CONSOLIDADOS" -> """
                    evidencia_financeira = jsonb_set(evidencia_financeira, '{conjuntoEfeitos,valor}', '40.01')
                    """;
            default -> throw new AssertionError(caso);
        };
        assertThat(jdbc.sql("UPDATE escrituradora.item_agenda SET " + alteracao + " WHERE processamento_id = :id")
                .param("id", comando.id()).update()).isOne();
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void preservaPagamentoContraditorioQueNaoAlteraPertenca() {
        var membro = escriturar(matriz, "membro");
        var categoria = evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO);
        cadastrar(categoria);
        var declaracao = new Declaracao("parcial", membro.escrituradaEm(), FIM, null,
                SituacaoPagamento.PARCIALMENTE_LIQUIDADA, valor("75"), null, List.of(), null, null);
        doReturn(Optional.of(new EvidenciaFinanceira(categoria.duplicata(), catalogo.fonte(), declaracao)))
                .when(catalogo).buscarFinanceira(categoria.duplicata());
        var comando = solicitar();
        worker.processarProximo();

        var totais = financeira(comando).totais();
        assertThat(totais.saldoRemanescente().itensContraditorios()).isOne();
        assertThat(totais.pagoAcumulado().itensContraditorios()).isOne();
        assertThat(totais.conjuntoEfeitos().itensDesconhecidos()).isOne();
    }

    @Test
    void distingueFotografiaVaziaNovaDeVersaoLegadaOuIncompativel() {
        var comando = solicitar();
        worker.processarProximo();
        var vazia = financeira(comando);
        assertThat(vazia.legada()).isFalse();
        assertThat(vazia.unidadesRepresentadas()).isEmpty();
        assertThat(vazia.totais().saldoRemanescente().medida()).isEqualTo(MedidaFinanceira.comprovado(MedidaFinanceira.ZERO));

        jdbc.sql("UPDATE escrituradora.processamento_agenda SET versao_financeira = NULL WHERE id = :id")
                .param("id", comando.id()).update();
        var legada = financeira(comando);
        assertThat(legada.legada()).isTrue();
        assertThat(legada.totais().saldoRemanescente().medida().motivo()).isEqualTo(Motivo.FOTOGRAFIA_LEGADA);

        jdbc.sql("UPDATE escrituradora.processamento_agenda SET versao_financeira = 99 WHERE id = :id")
                .param("id", comando.id()).update();
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("Versão financeira");
    }

    @ParameterizedTest
    @CsvSource({ "true,divergente", "false,persistido inválido" })
    void documentoNovoAusenteOuIncompativelNaoViraDesconhecido(boolean ausente, String mensagem) {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        worker.processarProximo();
        assertThat(financeira(comando).totais().saldoRemanescente().itensDesconhecidos()).isOne();

        jdbc.sql("""
                UPDATE escrituradora.item_agenda SET evidencia_financeira = CAST(:documento AS jsonb)
                WHERE processamento_id = :id
                """).param("documento", ausente ? null : "{}").param("id", comando.id()).update();
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(mensagem);
    }

    @Test
    void reconheceItemLegadoEPreservaAProjecaoNominal() {
        var membro = escriturar(matriz, "membro");
        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO));
        var comando = solicitar();
        worker.processarProximo();
        jdbc.sql("UPDATE escrituradora.processamento_agenda SET versao_financeira = NULL WHERE id = :id")
                .param("id", comando.id()).update();
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("divergente");

        jdbc.sql("UPDATE escrituradora.item_agenda SET evidencia_financeira = NULL WHERE processamento_id = :id")
                .param("id", comando.id()).update();
        var legada = financeira(comando);
        assertThat(legada.legada()).isTrue();
        assertThat(legada.totais().saldoRemanescente().itensDesconhecidos()).isOne();
        assertThat(legada.unidadesRepresentadas()).hasSize(1);
        assertThat(servico.consultarCarteiraNominal(FINANCIADOR, comando.referencias().agenda(), comando.referencias().carteira())
                .orElseThrow().unidades()).hasSize(1);
    }

    @Test
    void rejeitaConclusaoQuandoEvidenciaFinanceiraContradizFatoDePertenca() {
        var membro = escriturar(matriz, "membro");
        var categoria = evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.EM_ABERTO);
        cadastrar(categoria);
        var quitacao = new Declaracao("quitacao", membro.escrituradaEm(), FIM, SituacaoDuplicata.ATIVA,
                SituacaoPagamento.LIQUIDADA, valor("0"), null, List.of(), null, null);
        doReturn(Optional.of(new EvidenciaFinanceira(categoria.duplicata(), catalogo.fonte(), quitacao)))
                .when(catalogo).buscarFinanceira(categoria.duplicata());

        var comando = solicitar();
        worker.processarProximo();
        exigir(comando, Estado.REJEITADO, Diagnostico.PERTENCA_INDETERMINADA, 0);
        assertThat(versaoFinanceira(comando)).isNull();

        cadastrar(evidencia(membro, SituacaoDuplicata.ATIVA, SituacaoPagamento.LIQUIDADA));
        var nova = solicitar();
        worker.processarProximo();
        exigir(nova, Estado.CONCLUIDO, null, 0);
        assertThat(financeira(nova).unidadesRepresentadas()).isEmpty();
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
            assertThat(versaoFinanceira(comando)).isEqualTo(1);
            RELOGIO.set(expira);
            return null;
        }).when(alvoRepositorio()).concluir(eq(reserva), any(), any(), any(), any());
        worker.executar(reserva);
        assertThat(exigir(comando, Estado.EM_EXECUCAO, null, 0).tentativaIniciadaEm()).isNull();
        assertThat(versaoFinanceira(comando)).isNull();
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
        cadastrarFinanceira(membro, "100", List.of(), "0", "0");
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
            assertThat(versaoFinanceira(comando)).isEqualTo(1);
            assertThat(jdbc.sql("SELECT count(*) FROM escrituradora.item_agenda WHERE processamento_id = :id "
                    + "AND evidencia_financeira IS NOT NULL").param("id", comando.id()).query(Long.class).single()).isOne();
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
        assertThatThrownBy(() -> financeira(comando)).isInstanceOf(AcessoOptIn.class);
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
        try (var reiniciado = new SpringApplicationBuilder(SignatariaApplication.class, ConfiguracaoRelogio.class,
                AgendadorAgenda.class)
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

    private void cadastrarFinanceira(Duplicata duplicata, String saldo, List<Efeito> efeitos, String comprometido,
            String conjunto) {
        var identidade = referencia(duplicata);
        var dados = new Declaracao("financeira-" + duplicata.iud(), duplicata.escrituradaEm(), FIM,
                null, null, valor(saldo), null, efeitos, new Consolidado(Cobertura.COMPLETA, valor(comprometido)),
                new Consolidado(Cobertura.COMPLETA, valor(conjunto)));
        doReturn(Optional.of(new EvidenciaFinanceira(identidade, catalogo.fonte(), dados)))
                .when(catalogo).buscarFinanceira(identidade);
    }

    private static Valor valor(String valor) {
        return new Valor("BRL", Base.PRINCIPAL_REMANESCENTE, new BigDecimal(valor));
    }

    private CarteiraFinanceira financeira(ProcessamentoAgenda comando) {
        return servico.consultarCarteiraFinanceira(FINANCIADOR, comando.referencias().agenda(),
                comando.referencias().carteira()).orElseThrow();
    }

    private Object versaoFinanceira(ProcessamentoAgenda comando) {
        return jdbc.sql("SELECT versao_financeira FROM escrituradora.processamento_agenda WHERE id = :id")
                .param("id", comando.id()).query().singleRow().get("versao_financeira");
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
        @Bean
        @Primary
        FonteTempoOperacional tempoControlavel(Clock relogio) {
            return relogio::instant;
        }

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
