package br.com.duplicataescritural.worker.registro.optin.infraestrutura;

import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.ConfiguracaoProcessamentoOptIn;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteAnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.FonteImpedimentoOptOut;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.PoliticaProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoProcessamentoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class ConfiguracaoInformeOptInTests {
    private static final String PREFIXO_POLITICA = "signataria.opt-in.processamento.";
    private static final String PREFIXO_ANUENCIAS = "signataria.opt-in.anuencias";
    private static final Financiador FINANCIADOR = new Financiador(UUID.randomUUID(), new Cnpj("11222333000181"));
    private static final Sacador SACADOR = new Sacador(UUID.randomUUID(), new Cnpj("12.abc.345/01de-35"));
    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracaoProcessamentoOptIn.class, AgendadorProcessamentoOptIn.class);
    private final ApplicationContextRunner local = contexto.withPropertyValues("spring.profiles.active=local");

    @Test
    void foraDoPerfilLocalNaoHabilitaFonteNemWorker() {
        contexto.withPropertyValues(PREFIXO_POLITICA + "habilitado=true")
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(FonteAnuenciaOptIn.class)
                        .doesNotHaveBean(FonteImpedimentoOptOut.class)
                        .doesNotHaveBean(AgendadorProcessamentoOptIn.class));
    }

    @Test
    void localAceitaCatalogoVazioEPoliticaPadraoComWorkerDesabilitado() {
        local.run(ctx -> {
            assertThat(ctx).hasNotFailed().doesNotHaveBean(AgendadorProcessamentoOptIn.class);
            assertThat(ctx.getBean(FonteAnuenciaOptIn.class).buscar(FINANCIADOR, SACADOR, "codigo")).isEmpty();
            assertThat(ctx.getBean(FonteImpedimentoOptOut.class)
                    .avaliar(FINANCIADOR, "12ABC345", Instant.EPOCH)).isEmpty();
            var politica = ctx.getBean(PoliticaProcessamentoOptIn.class);
            assertThat(politica.polling()).isEqualTo(Duration.ofSeconds(1));
            assertThat(politica.maximoTentativas()).isEqualTo(3);
            assertThat(politica.duracaoReserva()).isEqualTo(Duration.ofSeconds(60));
            assertThat(politica.timeoutExecucao()).isEqualTo(Duration.ofSeconds(10));
            assertThat(politica.esperaApos(1)).isEqualTo(Duration.ofSeconds(5));
            assertThat(politica.esperaApos(2)).isEqualTo(Duration.ofSeconds(30));
        });
    }

    @Test
    void habilitacaoLocalChamaServicoPeloAgendador() {
        var chamado = new CountDownLatch(1);
        var servico = mock(ServicoProcessamentoOptIn.class);
        doAnswer(invocacao -> {
            chamado.countDown();
            return null;
        }).when(servico).processarProximo();
        local.withBean(ServicoProcessamentoOptIn.class, () -> servico)
                .withPropertyValues(PREFIXO_POLITICA + "habilitado=true", PREFIXO_POLITICA + "polling=1h")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed().hasSingleBean(AgendadorProcessamentoOptIn.class);
                    assertThat(chamado.await(5, TimeUnit.SECONDS)).isTrue();
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"polling=0ms", "maximo-tentativas=4", "espera-segunda-tentativa=0s",
            "espera-terceira-tentativa=1ns", "timeout-execucao=1ms", "duracao-reserva=10s"})
    void rejeitaConfiguracaoOperacionalInvalida(String propriedade) {
        local.withPropertyValues(PREFIXO_POLITICA + propriedade).run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void fonteProvisionadaNormalizaVigenciaEIsolaPorUuidECnpj() {
        local.withPropertyValues(evidencia(0, "12.abc.345/01de-35")).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var fonte = ctx.getBean(FonteAnuenciaOptIn.class);
            var anuencia = fonte.buscar(FINANCIADOR, SACADOR, "codigo").orElseThrow();
            assertThat(anuencia.dataAutorizacao()).isEqualTo(LocalDate.of(2026, 11, 12));
            assertThat(anuencia.parametrosAutorizados().abrangencia()).isEqualTo(Abrangencia.AGENDA_ATIVA);
            assertThat(anuencia.parametrosAutorizados().inicioVigencia()).isEqualTo(Instant.parse("2026-11-12T10:00:00.123456Z"));
            assertThat(fonte.buscar(FINANCIADOR, new Sacador(SACADOR.id(), new Cnpj("12ABC34501DF16")), "codigo")).isEmpty();
            assertThat(fonte.buscar(new Financiador(UUID.randomUUID(), FINANCIADOR.documento()), SACADOR, "codigo")).isEmpty();
        });
    }

    @Test
    void rejeitaChaveDeAnuenciaDuplicadaDepoisDaCanonicalizacao() {
        local.withPropertyValues(evidencia(0, "12ABC34501DE35")).withPropertyValues(evidencia(1, "12.abc.345/01de-35"))
                .run(ctx -> assertThat(ctx).hasFailed().getFailure()
                        .hasRootCauseMessage("Anuência local duplicada para as partes e o código de autorização"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUSENCIA_COMPROVADA", "IMPEDIMENTO_COMPROVADO", "INDETERMINADA"})
    void fontePorRaizConsideraFatoDeOutraFilialSomenteNoIntervaloProvisionado(String situacao) {
        var prefixo = "signataria.opt-in.impedimentos[0].";
        var inicio = Instant.parse("2026-11-12T10:00:00.123456Z");
        var fim = inicio.plusSeconds(1);
        local.withPropertyValues(prefixo + "financiador-id=" + FINANCIADOR.id(),
                prefixo + "financiador-cnpj=" + FINANCIADOR.documento().valor(),
                prefixo + "sacador-cnpj-origem=12ABC34501DF16", prefixo + "situacao=" + situacao,
                prefixo + "referencia=filial-ficticia", prefixo + "valido-desde=" + inicio, prefixo + "valido-ate=" + fim)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    var fonte = ctx.getBean(FonteImpedimentoOptOut.class);
                    var raiz = SACADOR.cnpj().valor().substring(0, 8);
                    assertThat(fonte.avaliar(FINANCIADOR, raiz, inicio.minusNanos(1000))).isEmpty();
                    var evidencia = fonte.avaliar(FINANCIADOR, raiz, inicio).orElseThrow();
                    assertThat(evidencia.impedimento().situacao()).isEqualTo(Situacao.valueOf(situacao));
                    assertThat(evidencia.impedimento().referenciaEm()).isEqualTo(inicio);
                    assertThat(evidencia.origem()).isEqualTo("catalogo-local:filial-ficticia");
                    assertThat(fonte.avaliar(FINANCIADOR, raiz, fim)).isEmpty();
                    assertThat(fonte.avaliar(FINANCIADOR, "11222333", inicio)).isEmpty();
                    assertThat(fonte.avaliar(new Financiador(UUID.randomUUID(), FINANCIADOR.documento()), raiz, inicio)).isEmpty();
                });
    }

    private static String[] evidencia(int indice, String cnpjSacador) {
        var prefixo = PREFIXO_ANUENCIAS + "[" + indice + "].";
        return new String[]{prefixo + "financiador-id=" + FINANCIADOR.id(),
                prefixo + "financiador-cnpj=" + FINANCIADOR.documento().valor(),
                prefixo + "sacador-id=" + SACADOR.id(), prefixo + "sacador-cnpj=" + cnpjSacador,
                prefixo + "codigo-autorizacao=codigo", prefixo + "data-autorizacao=2026-11-12",
                prefixo + "abrangencia=AGENDA_ATIVA", prefixo + "inicio-vigencia=2026-11-12T10:00:00.123456789Z",
                prefixo + "fim-vigencia=2026-11-14T10:00:00.123456Z"};
    }
}
