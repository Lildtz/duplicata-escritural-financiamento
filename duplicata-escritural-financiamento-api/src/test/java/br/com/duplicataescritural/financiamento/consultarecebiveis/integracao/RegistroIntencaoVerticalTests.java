package br.com.duplicataescritural.financiamento.consultarecebiveis.integracao;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import br.com.duplicataescritural.agente.SessaoAgenteFixture;
import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.InformeOptIn;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.SolicitacaoAgenda;
import br.com.duplicataescritural.financiamento.mcp.IdentidadeMcpFixture;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.EstadoAcompanhamento.TERMINAL;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.EstadoComandoOptIn.CONCLUIDO;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.integracao.FluxoJornadaRdeVerticalTests.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.integracao.SignatariaReal.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
class RegistroIntencaoVerticalTests {
    private static final String RAIZ = "/intencoes";
    private static final String USUARIO = "analista";
    private static final String OUTRO_USUARIO = "outro-analista";
    private static final String AGENDA = "Carteira-piloto";
    private static final String INDISPONIVEL = "Agenda indisponível para esta solicitação";
    private static final String LIQUIDO = "19.745,08";
    private static final Duration TEMPO_CAPTURA = Duration.ofSeconds(45);

    private final String senha = UUID.randomUUID().toString();
    private final String senhaMetricas = UUID.randomUUID().toString();
    private final AtomicInteger leituras = new AtomicInteger();
    private final AtomicReference<HttpSession> ultimaSessao = new AtomicReference<>();

    @Container final PostgreSQLContainer postgresSignataria = new PostgreSQLContainer("postgres:18-alpine");
    @Container final PostgreSQLContainer postgresBanco = new PostgreSQLContainer("postgres:18-alpine");
    @TempDir Path temporario;

    @Test
    void confirmaRepeteEBloqueiaAposOptOutNaInterfaceReal() throws Exception {
        var hoje = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        var dataAutorizacao = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        try (var otlp = new ReceptorOtlp(); var signataria = new SignatariaReal(temporario.resolve("signataria-intencao.log"))) {
            signataria.iniciar(postgresSignataria, otlp.endpoint());
            var primeira = escriturar(signataria, "DUP-INT-1", OUTRO_CNPJ, new BigDecimal("12000.00"), hoje.plusDays(15));
            var segunda = escriturar(signataria, "DUP-INT-2", CNPJ_SEM_TITULOS, new BigDecimal("8000.00"), hoje.plusDays(15));
            var iuds = List.of(signataria.iudDaFixture(postgresSignataria, primeira.id()),
                    signataria.iudDaFixture(postgresSignataria, segunda.id()));
            signataria.reiniciar(postgresSignataria, otlp.endpoint(), identidadesRde(),
                    configuracaoRde(hoje, dataAutorizacao, List.of(primeira, segunda)));
            try (var provedor = banco(signataria.url, TOKEN_FINANCIADOR)) {
                var jornada = provedor.getBean(ServicoJornadaRde.class);
                var informe = jornada.informarOptIn(new InformeOptIn(CNPJ_FINANCIADOR, CNPJ, CODIGO_AUTORIZACAO,
                        dataAutorizacao, hoje.minusDays(1), hoje.plusDays(1)));
                var optIn = jornada.acompanharOptIn(informe, LIMITES);
                assertThat(optIn.estado()).isEqualTo(TERMINAL);
                assertThat(optIn.processamento().estado()).isEqualTo(CONCLUIDO);
                var idOptIn = optIn.processamento().idOptIn();
                aceitarComoSacador(signataria, idOptIn);
                var agenda = agendaConcluida(jornada, new SolicitacaoAgenda(idOptIn, CNPJ, "Carteira piloto",
                        true, null, null, null, null));
                var identidade = new IdentidadeMcpFixture(temporario.resolve("tls"));
                try (var web = abrirInterface(identidade, signataria.url, agenda.idProcessamento())) {
                    var banco = new JdbcTemplate(web.getBean(DataSource.class));
                    var cliente = verificarSeguranca(identidade, iuds, banco);
                    Runnable revogar = () -> {
                        var optOut = jornada.acompanharOptOut(jornada.solicitarOptOut(idOptIn), idOptIn, LIMITES);
                        assertThat(optOut.estado()).isEqualTo(TERMINAL);
                        assertThat(optOut.processamento().estado()).isEqualTo(CONCLUIDO);
                    };
                    var saida = System.getenv("INTENCAO_EVIDENCIAS_DIR");
                    var integrada = System.getenv("CONVERSA_REGISTRO_EVIDENCIAS_DIR");
                    if (integrada != null && !integrada.isBlank()) {
                        var identidadeAgente = new IdentidadeMcpFixture(temporario.resolve("tls-agente"));
                        var senhaAgente = UUID.randomUUID().toString();
                        var pedido = "Planeje R$ 18.500 líquidos na Agenda " + AGENDA + " com os IUDs "
                                + String.join(", ", iuds) + ", taxa de 1,35% ao mês, IOF do regime geral PJ, "
                                + "tarifa de R$ 20, teto de 65% por Sacado e prazo de até 30 dias por Duplicata.";
                        try (var agente = abrirAgente(identidade, identidadeAgente, senhaAgente, pedido, iuds)) {
                            var origemAgente = "https://127.0.0.1:"
                                    + agente.getEnvironment().getRequiredProperty("local.server.port");
                            capturar(Path.of(integrada), identidade, iuds, banco, revogar,
                                    List.of(origemAgente, identidadeAgente.impressaoChaveTls, pedido), senhaAgente);
                        }
                    } else if (saida == null || saida.isBlank()) {
                        verificarJornada(cliente, identidade, iuds, banco, revogar);
                    } else {
                        capturar(Path.of(saida), identidade, iuds, banco, revogar, List.of(), null);
                    }
                }
            }
        }
    }

    private ConfigurableApplicationContext abrirAgente(IdentidadeMcpFixture identidade, IdentidadeMcpFixture https,
            String senhaAgente, String pedido, List<String> iuds) throws Exception {
        var propriedades = new HashMap<String, Object>();
        https.propriedades().forEach((chave, valor) -> {
            if (chave.startsWith("server.")) {
                propriedades.put(chave, valor);
            }
        });
        propriedades.putAll(Map.of(
                "server.port", 0,
                "spring.autoconfigure.exclude", "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
                "agente.mcp.recurso", identidade.recurso,
                "AGENTE_WEB_MCP_ACCESS_TOKEN", identidade.assinar(IdentidadeMcpFixture.EMISSOR, identidade.recurso,
                        Instant.now().plusSeconds(600), "financiamento.planejar_financiamento", "financiador-fixture"),
                "AGENTE_WEB_USUARIO", "operador-conversa",
                "AGENTE_WEB_SENHA_HASH", new BCryptPasswordEncoder(10).encode(senhaAgente)));
        var argumentos = new JsonMapper().writeValueAsString(Map.of(
                "referenciaAgenda", AGENDA, "iuds", iuds, "valorAlvoLiquido", "18500.00", "taxaDescontoMensal", "0.0135",
                "enquadramentoIof", "REGIME_GERAL_PJ", "tarifa", "20.00",
                "concentracaoNominalMaximaPorSacado", "65", "prazoMaximoDiasCorridos", 30));
        var chamada = new AssistantMessage.ToolCall("fixture", "function", "planejar_financiamento", argumentos);
        return SessaoAgenteFixture.iniciarWeb(propriedades, prompt -> {
            assertThat(prompt.getUserMessage().getText()).isEqualTo(pedido);
            return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(chamada)).build())),
                    ChatResponseMetadata.builder().usage(new DefaultUsage(480, 32)).build());
        }, identidade.tls);
    }

    private ConfigurableApplicationContext abrirInterface(IdentidadeMcpFixture identidade, String url, String recibo) {
        var propriedades = new HashMap<>(identidade.propriedades());
        var hash = new BCryptPasswordEncoder(10).encode(senha);
        propriedades.putAll(Map.ofEntries(
                Map.entry("financiamento.monitoramento.usuario", "coletor"),
                Map.entry("financiamento.monitoramento.senha-hash", new BCryptPasswordEncoder(10).encode(senhaMetricas)),
                Map.entry("financiamento.mcp.financiadores[0].sujeito", "financiador-fixture"),
                Map.entry("financiamento.mcp.financiadores[0].cnpj-financiador", CNPJ_FINANCIADOR),
                Map.entry("financiamento.mcp.financiadores[0].agendas[0].referencia", AGENDA),
                Map.entry("financiamento.mcp.financiadores[0].agendas[0].cnpj-sacador", CNPJ),
                Map.entry("financiamento.mcp.financiadores[0].agendas[0].id-processamento", recibo),
                Map.entry("financiamento.signataria.url-base", url),
                Map.entry("financiamento.signataria.token", TOKEN_FINANCIADOR),
                Map.entry("financiamento.signataria.cnpj-financiador", CNPJ_FINANCIADOR),
                Map.entry("spring.datasource.url", postgresBanco.getJdbcUrl()),
                Map.entry("spring.datasource.username", postgresBanco.getUsername()),
                Map.entry("spring.datasource.password", postgresBanco.getPassword()),
                Map.entry("financiamento.intencao.habilitada", true),
                Map.entry("financiamento.intencao.interface-habilitada", true),
                Map.entry("management.opentelemetry.tracing.export.otlp.enabled", false),
                Map.entry("spring.thymeleaf.cache", false)));
        var usuarios = List.of(USUARIO, OUTRO_USUARIO);
        for (int i = 0; i < usuarios.size(); i++) {
            var conta = "financiamento.intencao.contas[" + i + "].";
            var vinculo = "financiamento.intencao.vinculos[" + i + "].";
            propriedades.put(conta + "usuario", usuarios.get(i));
            propriedades.put(conta + "sujeito", usuarios.get(i));
            propriedades.put(conta + "senha-hash", hash);
            propriedades.put(vinculo + "emissor", "urn:banco-dup:operadores-locais");
            propriedades.put(vinculo + "sujeito", usuarios.get(i));
            propriedades.put(vinculo + "referencia-agenda", AGENDA);
            propriedades.put(vinculo + "cnpj-financiador", CNPJ_FINANCIADOR);
            propriedades.put(vinculo + "cnpj-sacador", CNPJ);
            propriedades.put(vinculo + "id-processamento", recibo);
        }
        return new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.SERVLET).profiles("local", "monitoramento")
                .initializers((GenericApplicationContext contexto) -> {
                    contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource("vertical-intencao", propriedades));
                    contexto.registerBean(ServletContextInitializer.class, () -> servlet -> servlet.addListener(new HttpSessionListener() {
                        @Override public void sessionCreated(HttpSessionEvent evento) {
                            ultimaSessao.set(evento.getSession());
                        }
                    }));
                    contexto.registerBean(RestClientCustomizer.class, () -> builder -> builder.requestInterceptor(
                            (req, body, next) -> {
                                if (req.getMethod() == HttpMethod.GET && req.getURI().getPath().startsWith("/agnd/")) {
                                    leituras.incrementAndGet();
                                }
                                return next.execute(req, body);
                            }));
                })
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR").run();
    }

    private Navegacao verificarSeguranca(IdentidadeMcpFixture identidade, List<String> iuds, JdbcTemplate banco) throws Exception {
        var visitante = new Navegacao(identidade);
        assertThat(visitante.get(RAIZ).statusCode()).isEqualTo(302);
        assertThat(visitante.enviar(RAIZ, Map.of(), "Bearer " + TOKEN_FINANCIADOR).statusCode()).isEqualTo(302);
        assertThat(visitante.enviar(RAIZ, Map.of(), "Bearer " + identidade.token("financiador-fixture")).statusCode())
                .isEqualTo(302);
        var basic = "Basic " + Base64.getEncoder().encodeToString(("coletor:" + senhaMetricas).getBytes(UTF_8));
        assertThat(visitante.enviar(RAIZ, Map.of(), basic).statusCode()).isEqualTo(302);
        assertThat(visitante.enviar("/actuator/prometheus", Map.of(), basic).statusCode()).isEqualTo(200);
        // O TLS do cliente Java confia somente no certificado gerado pela fixture.
        var cookie = visitante.entrar(USUARIO);
        assertThat(cookie).containsIgnoringCase("Secure").containsIgnoringCase("HttpOnly")
                .containsIgnoringCase("SameSite=Strict").contains("Path=/intencoes");
        var preparo = visitante.get(RAIZ);
        assertThat(preparo.statusCode()).isEqualTo(200);
        assertThat(preparo.headers().firstValue("Cache-Control")).hasValueSatisfying(valor -> assertThat(valor).contains("no-store"));
        assertThat(visitante.get("/mcp").statusCode()).isEqualTo(401);
        assertThat(visitante.get("/actuator/prometheus").statusCode()).isEqualTo(401);
        assertThat(visitante.enviar(RAIZ + "/preparar", Map.of("agenda", AGENDA), null).statusCode()).isEqualTo(403);

        var entrada = new HashMap<>(entrada(preparo.body(), iuds));
        var iudsDemais = IntStream.range(0, 11).mapToObj(i -> String.format(java.util.Locale.ROOT, "%020d", i))
                .collect(Collectors.joining("\n"));
        for (var invalido : List.of(Map.entry("iuds", iuds.getFirst() + "\n" + iuds.getFirst()),
                Map.entry("iuds", "123"), Map.entry("iuds", iudsDemais),
                Map.entry("meta", "1,001"), Map.entry("meta", "0"), Map.entry("taxa", "1e2"),
                Map.entry("taxa", "-1"), Map.entry("tarifa", "1.001"), Map.entry("regime", "INDETERMINADO"),
                Map.entry("concentracao", "100,01"), Map.entry("concentracao", "0"), Map.entry("prazo", "0"),
                Map.entry("prazo", "2147483648"), Map.entry("prazo", "1,1"))) {
            var alterada = new HashMap<>(entrada);
            alterada.put(invalido.getKey(), invalido.getValue());
            assertThat(visitante.enviar(RAIZ + "/preparar", alterada, null).statusCode())
                    .as("campo inválido %s", invalido.getKey()).isEqualTo(400);
        }
        assertThat(visitante.enviar(RAIZ + "/preparar", entrada, null, "https://outra.example").statusCode()).isEqualTo(403);

        assertThat(leituras).hasValue(0);
        assertThat(revisoes(banco)).isZero();
        assertThat(visitante.enviar(RAIZ + "/sair", Map.of("_csrf", campo(visitante.get(RAIZ).body(), "_csrf")), null)
                .statusCode()).isEqualTo(302);
        assertThat(visitante.get(RAIZ).statusCode()).isEqualTo(302);
        visitante.entrar(USUARIO);
        assertThat(ultimaSessao.get().getMaxInactiveInterval()).isEqualTo(900);
        var antesDeExpirar = entrada(visitante.get(RAIZ).body(), iuds);
        ultimaSessao.get().setMaxInactiveInterval(1);
        Thread.sleep(1500);
        assertThat(visitante.enviar(RAIZ + "/preparar", antesDeExpirar, null).statusCode()).isEqualTo(403);
        assertThat(leituras).hasValue(0);
        assertThat(revisoes(banco)).isZero();
        visitante.entrar(USUARIO);
        return visitante;
    }

    private void verificarJornada(Navegacao cliente, IdentidadeMcpFixture identidade, List<String> iuds,
            JdbcTemplate banco, Runnable revogar) throws Exception {
        var entrada = new HashMap<>(entrada(cliente.get(RAIZ).body(), iuds));
        entrada.put("meta", "30000,00");
        var insuficiente = cliente.enviar(RAIZ + "/preparar", entrada, null);
        assertThat(insuficiente.statusCode()).isEqualTo(422);
        assertThat(insuficiente.body()).contains("A meta não foi atingida", "30000,00");
        assertThat(revisoes(banco)).isZero();
        var revisao = preparar(cliente, iuds);
        assertThat(revisao.body()).contains(LIQUIDO);
        assertThat(registradas(banco)).isZero();
        var acao = acao(revisao.body());
        var outro = new Navegacao(identidade);
        outro.entrar(OUTRO_USUARIO);
        var leiturasAntes = leituras.get();
        var alheia = outro.enviar(RAIZ + "/confirmar", comCsrf(acao, outro.get(RAIZ).body()), null);
        var inexistente = outro.enviar(RAIZ + "/confirmar", comCsrf(Map.of("agenda", AGENDA,
                "revisao", UUID.randomUUID().toString()), outro.get(RAIZ).body()), null);
        for (var recusada : List.of(alheia, inexistente)) {
            assertThat(recusada.statusCode()).isEqualTo(404);
            assertThat(recusada.body()).contains(INDISPONIVEL).doesNotContain("id=\"protocolo\"");
        }
        var formulario = cliente.get(RAIZ + "/recuperar");
        var pendenteConsulta = comCsrf(acao, formulario.body());
        var desconhecida = comCsrf(Map.of("agenda", AGENDA, "revisao", UUID.randomUUID().toString()), formulario.body());
        for (var recusada : List.of(cliente.enviar(RAIZ + "/recuperar", pendenteConsulta, null),
                cliente.enviar(RAIZ + "/recuperar", desconhecida, null),
                outro.enviar(RAIZ + "/recuperar", comCsrf(acao, outro.get(RAIZ + "/recuperar").body()), null))) {
            assertThat(recusada.statusCode()).isEqualTo(404);
            assertThat(recusada.body()).contains("Protocolo indisponível").doesNotContain("id=\"protocolo\"", acao.get("revisao"));
        }
        assertThat(cliente.enviar(RAIZ + "/recuperar", Map.of("agenda", AGENDA, "revisao", acao.get("revisao")), null)
                .statusCode()).isEqualTo(403);
        assertThat(new Navegacao(identidade).get(RAIZ + "/recuperar").statusCode()).isEqualTo(302);
        assertThat(registradas(banco)).isZero();
        assertThat(revisoes(banco)).isEqualTo(1);
        var adulterada = new HashMap<>(acao);
        adulterada.put("meta", "1");
        assertThat(cliente.enviar(RAIZ + "/confirmar", adulterada, null).statusCode()).isEqualTo(400);
        assertThat(leituras).hasValue(leiturasAntes);
        var sucesso = cliente.enviar(RAIZ + "/confirmar", acao, null);
        assertThat(sucesso.statusCode()).isEqualTo(200);
        assertThat(sucesso.body()).contains("Interesse no financiamento registrado", "id=\"protocolo\"", acao.get("revisao"));
        assertThat(registradas(banco)).isEqualTo(1);
        var depoisDaConfirmacao = leituras.get();
        var replay = cliente.enviar(RAIZ + "/confirmar", acao, null);
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(replay.body()).contains("Interesse no financiamento já registrado", acao.get("revisao"));
        assertThat(leituras).hasValue(depoisDaConfirmacao);
        var novaSessao = new Navegacao(identidade);
        novaSessao.entrar(USUARIO);
        var leitura = novaSessao.enviar(RAIZ + "/recuperar", comCsrf(acao, novaSessao.get(RAIZ + "/recuperar").body()), null);
        assertThat(leitura.statusCode()).isEqualTo(200);
        assertThat(leitura.body()).contains("Protocolo recuperado", "id=\"protocolo\"", acao.get("revisao"));
        assertThat(outro.enviar(RAIZ + "/recuperar", comCsrf(acao, outro.get(RAIZ + "/recuperar").body()), null).statusCode())
                .isEqualTo(404);
        assertThat(leituras).hasValue(depoisDaConfirmacao);
        assertThat(registradas(banco)).isEqualTo(1);
        assertThat(revisoes(banco)).isEqualTo(1);
        var cancelar = acao(preparar(cliente, iuds).body());
        assertThat(cliente.enviar(RAIZ + "/cancelar", cancelar, null).body()).contains("Revisão cancelada");
        assertThat(cliente.enviar(RAIZ + "/confirmar", cancelar, null).statusCode()).isEqualTo(409);
        var pendente = acao(preparar(cliente, iuds).body());
        revogar.run();
        var antesDoBloqueio = leituras.get();
        var bloqueio = cliente.enviar(RAIZ + "/confirmar", pendente, null);
        assertThat(bloqueio.statusCode()).isEqualTo(404);
        assertThat(bloqueio.body()).contains(INDISPONIVEL).doesNotContain("id=\"protocolo\"", LIQUIDO);
        assertThat(leituras.get()).isGreaterThan(antesDoBloqueio);
        assertThat(registradas(banco)).isEqualTo(1);
    }

    private void capturar(Path saida, IdentidadeMcpFixture identidade, List<String> iuds, JdbcTemplate banco,
            Runnable revogar, List<String> argumentosAgente, String senhaAgente) throws Exception {
        var diretorio = Files.createDirectory(temporario.resolve("navegador"));
        var script = Path.of("..", "docs", "evidencias", "registro-intencao-financiamento", "capturar.mjs").toAbsolutePath();
        var builder = new ProcessBuilder("node", script.toString(), diretorio.toString(), identidade.origem,
                identidade.impressaoChaveTls, String.join(",", iuds), LIQUIDO).redirectErrorStream(true)
                .redirectOutput(diretorio.resolve("navegador.log").toFile());
        builder.environment().put("INTENCAO_FIXTURE_SENHA", senha);
        if (!argumentosAgente.isEmpty()) {
            builder.command().addAll(argumentosAgente);
            builder.environment().put("CONVERSA_FIXTURE_SENHA", senhaAgente);
        }
        var processo = builder.start();
        try {
            if (!argumentosAgente.isEmpty()) {
                esperarEtapa(diretorio, processo, "planejada");
                assertThat(registradas(banco)).isZero();
                assertThat(revisoes(banco)).isZero();
                var aposPlanejamento = leituras.get();
                Files.createFile(diretorio.resolve("planejada-ok"));
                esperarEtapa(diretorio, processo, "chegada");
                assertThat(registradas(banco)).isZero();
                assertThat(revisoes(banco)).isZero();
                assertThat(leituras).hasValue(aposPlanejamento);
                Files.createFile(diretorio.resolve("chegada-ok"));
            }
            esperarEtapa(diretorio, processo, "revisao");
            assertThat(registradas(banco)).isZero();
            assertThat(revisoes(banco)).isEqualTo(1);
            Files.createFile(diretorio.resolve("revisao-ok"));
            esperarEtapa(diretorio, processo, "registro");
            assertThat(registradas(banco)).isEqualTo(1);
            var aposRegistro = leituras.get();
            Files.createFile(diretorio.resolve("registro-ok"));
            esperarEtapa(diretorio, processo, "replay");
            assertThat(registradas(banco)).isEqualTo(1);
            assertThat(leituras).hasValue(aposRegistro);
            Files.createFile(diretorio.resolve("replay-ok"));
            esperarEtapa(diretorio, processo, "recuperacao");
            assertThat(registradas(banco)).isEqualTo(1);
            assertThat(revisoes(banco)).isEqualTo(1);
            assertThat(leituras).hasValue(aposRegistro);
            Files.createFile(diretorio.resolve("recuperacao-ok"));
            esperarEtapa(diretorio, processo, "revogar");
            assertThat(revisoes(banco)).isEqualTo(2);
            revogar.run();
            var antesDoBloqueio = leituras.get();
            Files.createFile(diretorio.resolve("revogado"));
            assertThat(processo.waitFor(45, TimeUnit.SECONDS)).isTrue();
            assertThat(processo.exitValue()).withFailMessage(() -> log(diretorio)).isZero();
            assertThat(registradas(banco)).isEqualTo(1);
            assertThat(revisoes(banco)).isEqualTo(2);
            assertThat(leituras.get()).isGreaterThan(antesDoBloqueio);
            Files.createDirectories(saida);
            for (var nome : List.of("preparacao.png", "revisao.png", "confirmada.png", "duplicidade.png", "bloqueio.png", "recuperacao.png")) {
                Files.copy(diretorio.resolve(nome), saida.resolve(nome));
            }
            if (!argumentosAgente.isEmpty()) {
                for (var nome : List.of("pedido-conversacional.png", "planejamento-conversacional.png", "login-banco.png",
                        "revisao-antes-opt-out.png")) {
                    Files.copy(diretorio.resolve(nome), saida.resolve(nome));
                }
            }
        } finally {
            if (processo.isAlive()) {
                processo.descendants().forEach(ProcessHandle::destroy);
                processo.destroy();
            }
        }
    }

    private static void esperarEtapa(Path diretorio, Process processo, String nome) {
        var marcador = diretorio.resolve(nome);
        await().atMost(TEMPO_CAPTURA).until(() -> Files.exists(marcador) || !processo.isAlive());
        assertThat(marcador).withFailMessage(() -> log(diretorio)).exists();
    }

    private static String log(Path diretorio) {
        try {
            return Files.readString(diretorio.resolve("navegador.log"));
        } catch (java.io.IOException falha) {
            return "Log de captura indisponível.";
        }
    }

    private static long registradas(JdbcTemplate banco) {
        return banco.queryForObject("select count(*) from revisao_intencao_financiamento where estado = 'REGISTRADA'", Long.class);
    }

    private static long revisoes(JdbcTemplate banco) {
        return banco.queryForObject("select count(*) from revisao_intencao_financiamento", Long.class);
    }

    private static Map<String, String> entrada(String pagina, List<String> iuds) {
        return Map.of("_csrf", campo(pagina, "_csrf"), "agenda", AGENDA, "iuds", String.join("\n", iuds),
                "meta", "18500,00", "taxa", "1,35", "regime", "REGIME_GERAL_PJ", "tarifa", "20,00",
                "concentracao", "65", "prazo", "30");
    }

    private static HttpResponse<String> preparar(Navegacao cliente, List<String> iuds) throws Exception {
        var revisao = cliente.enviar(RAIZ + "/preparar", entrada(cliente.get(RAIZ).body(), iuds), null);
        assertThat(revisao.statusCode()).withFailMessage(revisao.body()).isEqualTo(200);
        assertThat(revisao.body()).contains("Revisar composição");
        return revisao;
    }

    private static Map<String, String> acao(String pagina) {
        return Map.of("_csrf", campo(pagina, "_csrf"), "agenda", AGENDA, "revisao", campo(pagina, "revisao"));
    }

    private static Map<String, String> comCsrf(Map<String, String> acao, String pagina) {
        var resultado = new HashMap<>(acao);
        resultado.put("_csrf", campo(pagina, "_csrf"));
        return resultado;
    }

    private static String campo(String html, String nome) {
        var campo = Pattern.compile("name=\"" + Pattern.quote(nome) + "\" value=\"([^\"]+)\"").matcher(html);
        assertThat(campo.find()).as("campo %s", nome).isTrue();
        return campo.group(1);
    }

    private final class Navegacao {
        private final String origem;
        private final HttpClient http;
        private final CookieManager cookies = new CookieManager();

        Navegacao(IdentidadeMcpFixture identidade) {
            origem = identidade.origem;
            http = HttpClient.newBuilder().sslContext(identidade.tls).cookieHandler(cookies)
                    .connectTimeout(Duration.ofSeconds(5)).build();
        }

        String entrar(String usuario) throws Exception {
            var login = get(RAIZ + "/entrar");
            var anterior = cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> cookie.getName().equals("DUPINTENCAO")).findFirst().orElseThrow().getValue();
            var entrada = enviar(RAIZ + "/entrar", Map.of("_csrf", campo(login.body(), "_csrf"),
                    "username", usuario, "password", senha), null);
            assertThat(entrada.statusCode()).isEqualTo(302);
            assertThat(entrada.headers().firstValue("Location")).hasValue(origem + RAIZ);
            var novo = entrada.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(novo).doesNotStartWith("DUPINTENCAO=" + anterior + ";");
            return novo;
        }

        HttpResponse<String> get(String rota) throws Exception {
            return enviar(rota, Map.of(), null);
        }

        HttpResponse<String> enviar(String rota, Map<String, String> campos, String autenticacao) throws Exception {
            return enviar(rota, campos, autenticacao, null);
        }

        HttpResponse<String> enviar(String rota, Map<String, String> campos, String autenticacao, String origemCabecalho)
                throws Exception {
            var pedido = HttpRequest.newBuilder(URI.create(origem + rota)).timeout(Duration.ofSeconds(30));
            if (!campos.isEmpty()) {
                var corpo = campos.entrySet().stream().map(entrada -> URLEncoder.encode(entrada.getKey(), UTF_8)
                        + "=" + URLEncoder.encode(entrada.getValue(), UTF_8)).collect(Collectors.joining("&"));
                pedido.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(corpo));
            }
            if (autenticacao != null) {
                pedido.header("Authorization", autenticacao);
            }
            if (origemCabecalho != null) {
                pedido.header("Origin", origemCabecalho);
            }
            return http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
