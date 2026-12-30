package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import javax.sql.DataSource;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Paginacao;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Bloqueio;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Motivo;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Operador;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.PlanejamentoFixture;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento;
import br.com.duplicataescritural.financiamento.planejamento.aplicacao.ServicoPlanejamentoFinanciamento.Pedido;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof.REGIME_GERAL_PJ;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("local")
class RegistroIntencaoPostgresTests {
    private static final Operador AUTOR = new Operador("https://identidade.example", "operador");
    private static final Operador OUTRO = new Operador(AUTOR.emissor(), "outro");
    private static final String FINANCIADOR = "00BANC00000100";
    private static final String SACADOR = "00TESTE0000100";
    private static final String RECIBO = "P".repeat(20);
    private static final String AGENDA = "piloto";
    private static final Paginacao PRIMEIRA = new Paginacao(1, 25);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registro) {
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("financiamento.signataria.token", () -> "t".repeat(43));
        registro.add("financiamento.signataria.cnpj-financiador", () -> FINANCIADOR);
        registro.add("financiamento.intencao.habilitada", () -> "true");
        for (int i = 0; i < 2; i++) {
            var prefixo = "financiamento.intencao.vinculos[" + i + "].";
            var operador = i == 0 ? AUTOR : OUTRO;
            registro.add(prefixo + "emissor", operador::emissor);
            registro.add(prefixo + "sujeito", operador::sujeito);
            registro.add(prefixo + "referencia-agenda", () -> AGENDA);
            registro.add(prefixo + "cnpj-financiador", () -> FINANCIADOR);
            registro.add(prefixo + "cnpj-sacador", () -> SACADOR);
            registro.add(prefixo + "id-processamento", () -> RECIBO);
        }
    }

    @Autowired ServicoRegistroIntencao servico;
    @Autowired DataSource datasource;
    @MockitoBean GatewayRde gateway;
    JdbcTemplate banco;

    @BeforeEach
    void prepararBase() {
        banco = new JdbcTemplate(datasource);
        banco.update("delete from revisao_intencao_financiamento");
        PlanejamentoFixture.configurarPainel(gateway, RECIBO, SACADOR, false);
    }

    @Test
    void registraUmaVezERecuperaAposReiniciarSemConsultarRde() {
        var revisao = servico.preparar(AUTOR, AGENDA, PlanejamentoFixture.iudsPainel(), pedido("380"));
        assertThat(revisao.conteudo().totais().moeda()).isEqualTo("BRL");
        var confirmacao = servico.confirmar(AUTOR, AGENDA, revisao.id());
        assertThat(confirmacao.jaRegistrada()).isFalse();
        var duplicada = new ServicoRegistroIntencao.Confirmacao(confirmacao.protocolo(), true);
        clearInvocations(gateway);
        assertThat(servico.confirmar(AUTOR, AGENDA, revisao.id())).isEqualTo(duplicada);
        verifyNoInteractions(gateway);

        try (var reiniciado = reiniciar(FINANCIADOR, SACADOR)) {
            var retomado = reiniciado.getBean(ServicoRegistroIntencao.class);
            assertThat(retomado.confirmar(AUTOR, AGENDA, revisao.id())).isEqualTo(duplicada);
            assertThat(retomado.recuperar(AUTOR, AGENDA, revisao.id())).contains(confirmacao.protocolo());
        }
        assertThat(registradas()).isEqualTo(1);
    }

    @Test
    void recusasAntesDaConsultaPreservamIsolamentoPorOperadorEReferencia() {
        var id = preparar();
        clearInvocations(gateway);
        bloqueia(() -> servico.confirmar(OUTRO, AGENDA, id), Motivo.RECURSO_INACESSIVEL);
        bloqueia(() -> servico.recuperar(AUTOR, "alheia", id), Motivo.RECURSO_INACESSIVEL);
        bloqueia(() -> servico.cancelar(AUTOR, AGENDA, UUID.randomUUID()), Motivo.RECURSO_INACESSIVEL);
        bloqueia(() -> servico.confirmar(new Operador("https://outro.example", AUTOR.sujeito()), AGENDA, id),
                Motivo.RECURSO_INACESSIVEL);
        verifyNoInteractions(gateway);
        assertThat(registradas()).isZero();
    }

    @Test
    void bloqueiaReaproveitamentoDaReferenciaComOutroFinanciadorOuFilialDoSacador() {
        var id = preparar();
        try (var alterado = reiniciar("00BANC00000200", SACADOR)) {
            var servicoAlterado = alterado.getBean(ServicoRegistroIntencao.class);
            bloqueia(() -> servicoAlterado.confirmar(AUTOR, AGENDA, id), Motivo.RECURSO_INACESSIVEL);
        }
        try (var alterado = reiniciar(FINANCIADOR, "00TESTE0000200")) {
            var servicoAlterado = alterado.getBean(ServicoRegistroIntencao.class);
            bloqueia(() -> servicoAlterado.confirmar(AUTOR, AGENDA, id), Motivo.RECURSO_INACESSIVEL);
        }
        assertThat(registradas()).isZero();
    }

    @Test
    void insuficienciaEIndeterminacaoNaoCriamRevisao() {
        bloqueia(() -> servico.preparar(AUTOR, AGENDA, PlanejamentoFixture.iudsPainel(), pedido("9999")),
                Motivo.INSUFICIENTE_NO_RECORTE);
        PlanejamentoFixture.configurarPainel(gateway, RECIBO, SACADOR, true);
        bloqueia(() -> servico.preparar(AUTOR, AGENDA, PlanejamentoFixture.iudsPainel(), pedido("380")),
                Motivo.INDETERMINADO);
        assertThat(banco.queryForObject("select count(*) from revisao_intencao_financiamento", Long.class)).isZero();
    }

    @Test
    void recusaOuDivergenciaNaRevalidacaoNaoRegistra() {
        var id = preparar();
        var paginaOriginal = gateway.listarAgendas(PRIMEIRA);
        when(gateway.listarAgendas(PRIMEIRA)).thenReturn(new GatewayRde.Pagina<>(
                List.of(), PRIMEIRA, 0, 0, paginaOriginal.consultadaEm()));
        bloqueia(() -> servico.confirmar(AUTOR, AGENDA, id), Motivo.RECURSO_INACESSIVEL);
        when(gateway.listarAgendas(PRIMEIRA))
                .thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO));
        bloqueia(() -> servico.confirmar(AUTOR, AGENDA, id), Motivo.RECURSO_INACESSIVEL);
        doReturn(paginaOriginal).when(gateway).listarAgendas(PRIMEIRA);
        banco.update("""
                update revisao_intencao_financiamento
                set conteudo = jsonb_set(conteudo, '{totais,liquidoEstimado}', '"380"'::jsonb)
                where id = ?
                """, id);
        bloqueia(() -> servico.confirmar(AUTOR, AGENDA, id), Motivo.REVISAO_DIVERGENTE);
        when(gateway.listarAgendas(PRIMEIRA)).thenThrow(new FalhaRegistradora(FalhaRegistradora.Motivo.TIMEOUT));
        assertThatThrownBy(() -> servico.confirmar(AUTOR, AGENDA, id)).isInstanceOfSatisfying(FalhaRegistradora.class,
                falha -> assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.TIMEOUT));
        assertThat(registradas()).isZero();
    }

    @Test
    void expiracaoAposConsultaImpedeRegistroNoLimite() {
        var id = preparar();
        var pagina = gateway.listarAgendas(PRIMEIRA);
        when(gateway.listarAgendas(PRIMEIRA)).thenAnswer(chamada -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            banco.update("""
                    update revisao_intencao_financiamento
                    set criada_em = clock_timestamp() - interval '15 minutes', expira_em = clock_timestamp()
                    where id = ?
                    """, id);
            return pagina;
        });
        bloqueia(() -> servico.confirmar(AUTOR, AGENDA, id), Motivo.EXPIRADA);
        assertThat(registradas()).isZero();
    }

    @Test
    void duasConfirmacoesConcorrentesDevolvemMesmoProtocolo() throws Exception {
        var id = preparar();
        var pagina = gateway.listarAgendas(PRIMEIRA);
        var consultas = new CyclicBarrier(2);
        when(gateway.listarAgendas(PRIMEIRA)).thenAnswer(chamada -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            consultas.await(5, SECONDS);
            return pagina;
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var primeira = executor.submit(() -> servico.confirmar(AUTOR, AGENDA, id));
            var segunda = executor.submit(() -> servico.confirmar(AUTOR, AGENDA, id));
            var uma = primeira.get(10, SECONDS);
            var outra = segunda.get(10, SECONDS);
            assertThat(uma.protocolo()).isEqualTo(outra.protocolo());
            assertThat(uma.jaRegistrada()).isNotEqualTo(outra.jaRegistrada());
        }
        assertThat(registradas()).isEqualTo(1);
    }

    @Test
    void cancelamentoPodeConcluirEnquantoConfirmacaoAguardaRde() throws Exception {
        var id = preparar();
        var pagina = gateway.listarAgendas(PRIMEIRA);
        var consultando = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        when(gateway.listarAgendas(PRIMEIRA)).thenAnswer(chamada -> {
            consultando.countDown();
            assertThat(liberar.await(5, SECONDS)).isTrue();
            return pagina;
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var confirmacao = executor.submit(() ->
                    bloqueia(() -> servico.confirmar(AUTOR, AGENDA, id), Motivo.CANCELADA));
            try {
                assertThat(consultando.await(5, SECONDS)).isTrue();
                servico.cancelar(AUTOR, AGENDA, id);
            } finally {
                liberar.countDown();
            }
            confirmacao.get(10, SECONDS);
        }
        assertThat(registradas()).isZero();
    }

    @Test
    void rollbackNaoPublicaProtocoloEPermiteNovaConfirmacao() {
        var id = preparar();
        banco.execute("""
                alter table revisao_intencao_financiamento add constraint teste_falha_commit
                check (estado <> 'REGISTRADA')
                """);
        try {
            assertThatThrownBy(() -> servico.confirmar(AUTOR, AGENDA, id)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(servico.recuperar(AUTOR, AGENDA, id)).isEmpty();
        } finally {
            banco.execute("alter table revisao_intencao_financiamento drop constraint teste_falha_commit");
        }
        assertThat(servico.confirmar(AUTOR, AGENDA, id).jaRegistrada()).isFalse();
    }

    private static ConfigurableApplicationContext reiniciar(String financiador, String sacador) {
        return new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE)
                .profiles("local").run("--financiamento.intencao.habilitada=true", "--financiamento.mcp.habilitado=false",
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword(),
                        "--financiamento.signataria.token=" + "t".repeat(43),
                        "--financiamento.signataria.cnpj-financiador=" + financiador,
                        "--financiamento.intencao.vinculos[0].emissor=" + AUTOR.emissor(),
                        "--financiamento.intencao.vinculos[0].sujeito=" + AUTOR.sujeito(),
                        "--financiamento.intencao.vinculos[0].referencia-agenda=" + AGENDA,
                        "--financiamento.intencao.vinculos[0].cnpj-financiador=" + financiador,
                        "--financiamento.intencao.vinculos[0].cnpj-sacador=" + sacador,
                        "--financiamento.intencao.vinculos[0].id-processamento=" + RECIBO);
    }

    private UUID preparar() {
        return servico.preparar(AUTOR, AGENDA, PlanejamentoFixture.iudsPainel(), pedido("380")).id();
    }

    private long registradas() {
        return banco.queryForObject("select count(*) from revisao_intencao_financiamento where estado = 'REGISTRADA'",
                Long.class);
    }

    private static Pedido pedido(String valor) {
        return new Pedido(new BigDecimal(valor), BigDecimal.ZERO,
                new PremissasCustos(REGIME_GERAL_PJ, Optional.of(BigDecimal.TEN)),
                Optional.of(new BigDecimal("60")), OptionalInt.of(30));
    }

    private static void bloqueia(Runnable comando, Motivo motivo) {
        assertThatThrownBy(comando::run).isInstanceOfSatisfying(Bloqueio.class,
                falha -> assertThat(falha.motivo()).isEqualTo(motivo));
    }
}
