package br.com.duplicataescritural.financiamento.consultarecebiveis.integracao;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.financiamento.FinanciamentoApplication;
import br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora;
import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoElegibilidadeRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Calculada;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Exclusao;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.MotivoExclusao;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.SelecaoNominal;
import br.com.duplicataescritural.financiamento.elegibilidade.aplicacao.ServicoSelecaoNominalRde.Selecionada;
import br.com.duplicataescritural.financiamento.elegibilidade.dominio.AvaliacaoElegibilidade.Resultado;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde;
import br.com.duplicataescritural.financiamento.simulacao.aplicacao.ServicoSimulacaoDescontoRde.ResultadoComCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.EnquadramentoIof;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.IofCalculado;
import br.com.duplicataescritural.financiamento.simulacao.dominio.CalculoCustosDesconto.PremissasCustos;
import br.com.duplicataescritural.financiamento.simulacao.dominio.MotorSimulacaoDescontoDuplicatas.DescontoPorDuplicata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.aplicacao.ServicoJornadaRde.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.*;
import static br.com.duplicataescritural.financiamento.consultarecebiveis.integracao.SignatariaReal.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Testcontainers
class FluxoJornadaRdeVerticalTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final UUID FINANCIADOR_RDE = UUID.randomUUID();
    private static final String CNPJ_FINANCIADOR = OUTRO_CNPJ;
    private static final String CODIGO_AUTORIZACAO = "JORNADA-RDE";
    private static final String IUD_AUSENTE = "00000000000000000000";
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final Limites LIMITES = new Limites(Duration.ofSeconds(20), Duration.ofMillis(100), 60, 1);
    private static final Limites LIMITES_SIMULACAO = new Limites(LIMITES.prazo(), LIMITES.intervalo(), LIMITES.maxConsultas(), 10);

    @TempDir Path temporario;

    @Test
    void simulaDescontoComIofETarifaPorHttpEInterrompeComOptOutDuranteOLote() throws Exception {
        var hoje = LocalDate.now(SAO_PAULO);
        var vencimento = hoje.plusDays(15);
        var dataAutorizacao = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        try (var otlp = new ReceptorOtlp(); var signataria = new SignatariaReal(temporario.resolve("signataria-rde.log"))) {
            signataria.iniciar(POSTGRES, otlp.endpoint());
            var primeira = escriturar(signataria, "DUP-RDE-1", OUTRO_CNPJ, new BigDecimal("100.01"), vencimento);
            var segunda = escriturar(signataria, "DUP-RDE-2", OUTRO_CNPJ, new BigDecimal("200.02"), vencimento);
            var terceira = escriturar(signataria, "DUP-RDE-3", CNPJ_SEM_TITULOS, new BigDecimal("300.03"),
                    vencimento.minusDays(1));
            var iud = signataria.iudDaFixture(POSTGRES, primeira.id());
            var iudForaDaLista = signataria.iudDaFixture(POSTGRES, segunda.id());
            var iudTerceira = signataria.iudDaFixture(POSTGRES, terceira.id());
            signataria.reiniciar(POSTGRES, otlp.endpoint(), identidadesRde(),
                    configuracaoRde(hoje, dataAutorizacao, List.of(primeira, segunda, terceira)));
            var leituras = new LeiturasRde();
            try (var banco = banco(signataria.url, TOKEN_FINANCIADOR, leituras);
                    var outroBanco = banco(signataria.url, TOKEN_OUTRO_FINANCIADOR)) {
                var jornada = banco.getBean(ServicoJornadaRde.class);
                var outro = outroBanco.getBean(ServicoJornadaRde.class);
                var triagem = banco.getBean(ServicoElegibilidadeRde.class);
                var triagemOutroBanco = outroBanco.getBean(ServicoElegibilidadeRde.class);

                var informe = jornada.informarOptIn(new InformeOptIn(CNPJ_FINANCIADOR, CNPJ, CODIGO_AUTORIZACAO,
                        dataAutorizacao, hoje.minusDays(1), hoje.plusDays(1)));
                var optIn = jornada.acompanharOptIn(informe, LIMITES);
                assertThat(optIn.estado()).isEqualTo(EstadoAcompanhamento.TERMINAL);
                assertThat(optIn.processamento().estado()).isEqualTo(EstadoComandoOptIn.CONCLUIDO);
                var idOptIn = optIn.processamento().idOptIn();
                assertThat(jornada.localizarOptIn(CNPJ_FINANCIADOR, CNPJ, idOptIn, LIMITES).valor().estado())
                        .isEqualTo(EstadoOptIn.PENDENTE_APROVACAO);
                exigir404(() -> outro.acompanharOptIn(informe, LIMITES));
                aceitarComoSacador(signataria, idOptIn);
                assertThat(jornada.localizarOptIn(CNPJ_FINANCIADOR, CNPJ, idOptIn, LIMITES).valor().estado())
                        .isEqualTo(EstadoOptIn.APROVADO_SACADOR);

                var solicitacao = new SolicitacaoAgenda(idOptIn, CNPJ, "Agenda RDE", true, null, null, null, null);
                var agenda = agendaConcluida(jornada, solicitacao);
                var outraAgenda = agendaConcluida(jornada, solicitacao);
                assertThat(outraAgenda).isNotEqualTo(agenda);
                var somentePrimeiraPagina = new Limites(LIMITES.prazo(), LIMITES.intervalo(), 1, 1);
                assertThat(triagem.avaliar(agenda, CNPJ, iud, vencimento, somentePrimeiraPagina).estado())
                        .isEqualTo(EstadoBusca.LIMITE_ATINGIDO);

                var resultado = triagem.avaliar(agenda, CNPJ, iud, vencimento, LIMITES);
                assertThat(resultado.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
                var carteira = resultado.valor().fotografia().carteira();
                var busca = resultado.valor().fotografia().duplicata();
                var duplicata = busca.duplicatas().itens().getFirst();
                var avaliacao = resultado.valor().avaliacaoNominal().orElseThrow();
                assertThat(avaliacao.resultado()).isEqualTo(Resultado.ELEGIVEL);
                assertThat(avaliacao.motivos()).isEmpty();
                assertThat(avaliacao.dataReferencia())
                        .isEqualTo(carteira.fotografia().referenciaEm().atZone(SAO_PAULO).toLocalDate());
                assertThat(carteira.quantidadeDuplicatas()).isEqualTo(3);
                assertThat(carteira.valorNominalTotal()).isEqualByComparingTo("600.06");
                assertThat(carteira.medidas().saldoRemanescente().valor()).isEqualByComparingTo("600.06");
                assertThat(carteira.medidas().principalComprometido()).isEqualTo(new Medida(EstadoMedida.DESCONHECIDO, null));
                assertThat(carteira.fotografia().versao()).isEqualTo(VersaoFotografia.VERSIONADA);
                assertThat(busca.fotografia().referenciaEm()).isEqualTo(carteira.fotografia().referenciaEm());
                assertThat(duplicata.iud()).isEqualTo(iud);
                assertThat(duplicata.valorFace()).isEqualByComparingTo("100.01");
                assertThat(duplicata.unidade().valorNominalTotal()).isEqualByComparingTo("300.03");
                assertThat(duplicata.medidas().principalPago().valor()).isEqualByComparingTo("0.00");
                var buscaVazia = triagem.avaliar(agenda, CNPJ, iud, vencimento.plusDays(1), LIMITES);
                assertThat(buscaVazia.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
                assertThat(buscaVazia.valor().avaliacaoNominal()).isEmpty();
                assertThat(buscaVazia.valor().fotografia().duplicata().duplicatas().totalRegistros()).isZero();
                var leituraAlheia = triagemOutroBanco.avaliar(agenda, CNPJ, iud, vencimento, LIMITES);
                assertThat(leituraAlheia.estado()).isEqualTo(EstadoBusca.NAO_ENCONTRADO);
                assertThat(leituraAlheia.valor()).isNull();
                exigir404(() -> outroBanco.getBean(GatewayRde.class).consultarCarteira(carteira.idAgenda(), carteira.idCarteira()));

                var selecao = banco.getBean(ServicoSelecaoNominalRde.class);
                var iuds = List.of(iud, iudTerceira, IUD_AUSENTE);
                verificarSelecao(selecao.selecionar(agenda, CNPJ, iuds, LIMITES), carteira, iuds, iudForaDaLista);

                var simulacao = banco.getBean(ServicoSimulacaoDescontoRde.class);
                var taxa = new BigDecimal("0.03");
                var premissas = new PremissasCustos(EnquadramentoIof.REGIME_GERAL_PJ, Optional.of(new BigDecimal("10.00")));
                var rotaAgenda = "/agnd/v1/agenda/" + carteira.idAgenda();
                var rotaCarteira = rotaAgenda + "/carteira/" + carteira.idCarteira();
                var rotaIud = rotaCarteira + "/duplicatas";
                var listaAgendas = get("/agnd/v1/agenda", null, 200);
                var detalheAgenda = get(rotaAgenda, null, 200);
                var resumoCarteira = get(rotaCarteira, null, 200);
                var primeiraLeitura = get(rotaIud, iud, 200);
                leituras.registrarLeituras();
                var tentativa = simulacao.simularComCustos(agenda, CNPJ, iuds, taxa, premissas, LIMITES_SIMULACAO);
                assertThat(tentativa.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
                verificarSimulacaoCompleta(tentativa.valor(), carteira, iuds, iudForaDaLista, avaliacao.dataReferencia(), vencimento);
                assertThat(leituras.encerrarCaptura()).containsExactly(listaAgendas, detalheAgenda, resumoCarteira,
                        primeiraLeitura, get(rotaIud, iudTerceira, 200), get(rotaIud, IUD_AUSENTE, 200));

                leituras.revogarAntesDaSegunda(() -> {
                    var reciboOptOut = jornada.solicitarOptOut(idOptIn);
                    var optOut = jornada.acompanharOptOut(reciboOptOut, idOptIn, LIMITES);
                    assertThat(optOut.estado()).isEqualTo(EstadoAcompanhamento.TERMINAL);
                    assertThat(optOut.processamento().estado()).isEqualTo(EstadoComandoOptIn.CONCLUIDO);
                });
                exigir404(() -> simulacao.simularComCustos(agenda, CNPJ, iuds, taxa, premissas, LIMITES_SIMULACAO));
                assertThat(leituras.encerrarCaptura()).containsExactly(listaAgendas, detalheAgenda, resumoCarteira,
                        primeiraLeitura, get(rotaIud, iudTerceira, 404));

                assertThat(jornada.acompanharAgenda(agenda, LIMITES).processamento().estado())
                        .isEqualTo(EstadoProcessamentoAgenda.CONCLUIDO);
                var leituraRevogada = triagem.avaliar(agenda, CNPJ, iud, vencimento, LIMITES);
                assertThat(leituraRevogada.estado()).isEqualTo(EstadoBusca.NAO_ENCONTRADO);
                assertThat(leituraRevogada.valor()).isNull();
                exigir404(() -> banco.getBean(GatewayRde.class).consultarCarteira(carteira.idAgenda(), carteira.idCarteira()));
            }
        }
    }

    private static void verificarSimulacaoCompleta(ResultadoComCustos resultado, ResumoCarteira carteira,
            List<String> iuds, String iudForaDaLista, LocalDate dataComercial, LocalDate vencimento) {
        assertThat(resultado.simulacao()).isInstanceOfSatisfying(ServicoSimulacaoDescontoRde.Calculada.class, calculada -> {
            verificarSelecao(new Busca<>(EstadoBusca.ENCONTRADO, calculada.selecao()), carteira, iuds, iudForaDaLista);
            var desconto = calculada.desconto();
            assertThat(desconto.dataAntecipacao()).isEqualTo(dataComercial);
            // A fotografia pode ser materializada após a meia-noite comercial da emissão da fixture.
            long diasPrimeira = ChronoUnit.DAYS.between(dataComercial, vencimento);
            assertThat(diasPrimeira).isBetween(14L, 15L);
            boolean mesmoDia = diasPrimeira == 15;
            assertThat(desconto.duplicatas()).containsExactly(
                    new DescontoPorDuplicata(iuds.get(1), vencimento.minusDays(1), diasPrimeira - 1,
                            new BigDecimal("300.03"), new BigDecimal(mesmoDia ? "4.20" : "3.90"),
                            new BigDecimal(mesmoDia ? "295.83" : "296.13")),
                    new DescontoPorDuplicata(iuds.getFirst(), vencimento, diasPrimeira,
                            new BigDecimal("100.01"), new BigDecimal(mesmoDia ? "1.50" : "1.40"),
                            new BigDecimal(mesmoDia ? "98.51" : "98.61")));
            assertThat(desconto.saldoRemanescenteTotal()).isEqualTo(new BigDecimal("400.04"));
            assertThat(desconto.encargoFinanceiroTotal()).isEqualTo(new BigDecimal(mesmoDia ? "5.70" : "5.30"));
            assertThat(desconto.valorAntecipadoTotalAntesDeTributosETarifas())
                    .isEqualTo(new BigDecimal(mesmoDia ? "394.34" : "394.74"));

            assertThat(resultado.custos()).hasValueSatisfying(custos -> {
                assertThat(custos.iof()).isEqualTo(new IofCalculado("DESCONTO_PJ_DECRETO_12499_2025", dataComercial,
                        new BigDecimal(mesmoDia ? "394.34" : "394.74"), new BigDecimal("0.000082"), new BigDecimal("0.0038"),
                        new BigDecimal(mesmoDia ? "0.46" : "0.43"), new BigDecimal("1.50")));
                assertThat(custos.premissas().tarifa()).contains(new BigDecimal("10.00"));
                assertThat(custos.valorAposIofAntesDeTarifa()).contains(new BigDecimal(mesmoDia ? "392.38" : "392.81"));
                assertThat(custos.valorLiquidoEstimado()).contains(new BigDecimal(mesmoDia ? "382.38" : "382.81"));
                assertThat(custos.motivosSemLiquido()).isEmpty();
            });
        });
    }

    private static void verificarSelecao(Busca<SelecaoNominal> busca, ResumoCarteira carteira,
            List<String> iuds, String iudForaDaLista) {
        assertThat(busca.estado()).isEqualTo(EstadoBusca.ENCONTRADO);
        assertThat(busca.valor()).isInstanceOfSatisfying(Calculada.class, resultado -> {
            assertThat(resultado.escopo().idCarteira()).isEqualTo(carteira.idCarteira());
            assertThat(resultado.escopo().referenciaEm()).isEqualTo(carteira.fotografia().referenciaEm());
            assertThat(resultado.escopo().iudsSolicitados()).containsExactlyElementsOf(iuds.stream().sorted().toList())
                    .doesNotContain(iudForaDaLista);
            assertThat(resultado.escopo().quantidadeEncontrada()).isEqualTo(2);
            assertThat(resultado.escopo().quantidadeNaCarteira()).isEqualTo(3);
            assertThat(resultado.selecionadas()).extracting(Selecionada::iud).containsExactly(iuds.get(1), iuds.getFirst());
            assertThat(resultado.exclusoes()).containsExactly(
                    new Exclusao(IUD_AUSENTE, MotivoExclusao.AUSENTE_NA_FOTOGRAFIA, List.of()));
            assertThat(resultado.concentracao().totalNominalConsiderado()).isEqualByComparingTo("400.04");
            assertThat(resultado.concentracao().grupos()).satisfiesExactly(grupo -> {
                assertThat(grupo.cnpjSacado()).isEqualTo(CNPJ_SEM_TITULOS);
                assertThat(grupo.totalNominal()).isEqualByComparingTo("300.03");
                assertThat(grupo.participacaoPercentual()).isEqualByComparingTo("75.00");
            }, grupo -> {
                assertThat(grupo.cnpjSacado()).isEqualTo(OUTRO_CNPJ);
                assertThat(grupo.totalNominal()).isEqualByComparingTo("100.01");
                assertThat(grupo.participacaoPercentual()).isEqualByComparingTo("25.00");
            });
        });
    }

    private static Recibo agendaConcluida(ServicoJornadaRde jornada, SolicitacaoAgenda solicitacao) {
        var recibo = jornada.solicitarAgenda(solicitacao);
        var acompanhamento = jornada.acompanharAgenda(recibo, LIMITES);
        assertThat(acompanhamento.estado()).isEqualTo(EstadoAcompanhamento.TERMINAL);
        assertThat(acompanhamento.processamento().estado()).isEqualTo(EstadoProcessamentoAgenda.CONCLUIDO);
        return recibo;
    }

    private static void exigir404(Runnable consulta) {
        assertThatThrownBy(consulta::run)
                .isInstanceOfSatisfying(FalhaRegistradora.class,
                        falha -> assertThat(falha.motivo()).isEqualTo(FalhaRegistradora.Motivo.RECURSO_NAO_ENCONTRADO));
    }

    private static void aceitarComoSacador(SignatariaReal signataria, String idOptIn) throws Exception {
        var resposta = signataria.enviar(TOKEN_SACADOR, "PATCH", "/sacador/v1/sacador/opt-in/" + idOptIn + "/aceite",
                Map.of("data", Map.of("aceiteRecusaOptin", "ACEITAR")), null);
        assertThat(resposta.statusCode()).isEqualTo(202);
        String caminho = resposta.headers().firstValue("Location").orElseThrow();
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            var leitura = signataria.enviar(TOKEN_SACADOR, "GET", caminho, null, null);
            assertThat(leitura.statusCode()).isEqualTo(200);
            var processo = signataria.json.readTree(leitura.body()).path("data").path(0);
            assertThat(processo.path("status").asString()).isEqualTo("4");
            assertThat(processo.path("idUnicosolicitacao").asString()).isEqualTo(idOptIn);
        });
    }

    private static Escriturada escriturar(SignatariaReal signataria, String numero, String cnpjSacado, BigDecimal valor,
            LocalDate vencimento) throws Exception {
        var entrada = signataria.json.readTree("""
                {"sacado":{"cnpj":"%s","nome":"Sacado fictício",
                  "domicilio":{"logradouro":"Rua Teste","numero":"1","bairro":"Centro","cep":"01001000",
                    "municipioIbge":"3550308","uf":"SP"}},
                 "tipoDuplicata":"MERCANTIL","numeroDuplicata":"%s","numeroFatura":"FAT-%s","numeroParcela":1,
                 "dataFaturamento":"2024-01-10","dataVencimento":"%s","valorFatura":%s,"valorDuplicata":%s,
                 "documentoFiscal":{"tipo":"NFE","numero":"123","serie":"1"}}
                """.formatted(cnpjSacado, numero, numero, vencimento, valor, valor));
        var recebido = signataria.enviar(TOKEN_SACADOR, "POST", "/api/v1/escrituracoes/manuais", entrada, "emissao-" + numero);
        assertThat(recebido.statusCode()).isEqualTo(202);
        var caminho = recebido.headers().firstValue("Location").orElseThrow();
        var escriturada = await().atMost(Duration.ofSeconds(20)).until(
                () -> {
                    var resposta = signataria.enviar(TOKEN_SACADOR, "GET", caminho, null, null);
                    assertThat(resposta.statusCode()).isEqualTo(200);
                    return signataria.json.readTree(resposta.body());
                }, corpo -> corpo.path("status").asString().equals("CONCLUIDO"));
        return new Escriturada(UUID.fromString(escriturada.path("idDuplicata").asString()),
                Instant.parse(escriturada.path("escrituradaEm").asString()), valor);
    }

    private static List<Map<String, Object>> identidadesRde() throws Exception {
        return List.of(Map.of("sha256", digest(TOKEN_SACADOR), "sacador-id", SACADOR),
                Map.of("sha256", digest(TOKEN_FINANCIADOR), "financiador-id", FINANCIADOR_RDE,
                        "financiador-cnpj", CNPJ_FINANCIADOR),
                Map.of("sha256", digest(TOKEN_OUTRO_FINANCIADOR), "financiador-id", OUTRO_FINANCIADOR,
                        "financiador-cnpj", CNPJ_SEM_TITULOS));
    }

    private static Map<String, Object> configuracaoRde(LocalDate hoje, LocalDate autorizacao,
            List<Escriturada> duplicatas) {
        return Map.of(
                "signataria.opt-in.anuencias", List.of(Map.of(
                        "financiador-id", FINANCIADOR_RDE, "financiador-cnpj", CNPJ_FINANCIADOR,
                        "sacador-id", SACADOR, "sacador-cnpj", CNPJ, "codigo-autorizacao", CODIGO_AUTORIZACAO,
                        "data-autorizacao", autorizacao.toString(), "abrangencia", "AGENDA_ATIVA",
                        "inicio-vigencia", hoje.minusDays(1).atStartOfDay(SAO_PAULO).toInstant().toString(),
                        "fim-vigencia", hoje.plusDays(2).atStartOfDay(SAO_PAULO).toInstant().toString())),
                "signataria.opt-in.processamento.habilitado", true,
                "signataria.opt-in.processamento.polling", "100ms",
                "signataria.agenda.processamento.habilitado", true,
                "signataria.agenda.processamento.polling", "100ms",
                "signataria.disponibilidade", Map.of(
                        "origem", "CATALOGO_LOCAL_TESTE", "versao", "1", "origem-escrituracao", "SIGNATARIA_LOCAL",
                        "evidencias", duplicatas.stream().map(FluxoJornadaRdeVerticalTests::evidencia).toList()));
    }

    private static Map<String, Object> evidencia(Escriturada duplicata) {
        var referencia = duplicata.emitidaEm().toString();
        var validade = duplicata.emitidaEm().plus(Duration.ofDays(2)).toString();
        return Map.ofEntries(
                Map.entry("duplicata-id", duplicata.id()), Map.entry("sacador-id", SACADOR), Map.entry("cnpj-sacador", CNPJ),
                Map.entry("referencia-em", referencia), Map.entry("valida-ate", validade),
                Map.entry("situacao", "ATIVA"), Map.entry("pagamento", "EM_ABERTO"),
                Map.entry("comprometimento", "SEM_COMPROMETIMENTO"),
                Map.entry("bloqueio-sacador", "SEM_BLOQUEIO"), Map.entry("bloqueio-judicial", "SEM_BLOQUEIO"),
                Map.entry("financeira", Map.of("id", "evidencia-" + duplicata.id(), "referencia-em", referencia,
                        "valida-ate", validade, "pagamento", "EM_ABERTO",
                        "saldo-remanescente", Map.of("moeda", "BRL", "base", "PRINCIPAL_REMANESCENTE", "quantia", duplicata.valor()),
                        "pago-acumulado", Map.of("moeda", "BRL", "base", "PRINCIPAL_PAGO", "quantia", new BigDecimal("0.00")),
                        "efeitos", "", "conjunto-efeitos", Map.of("cobertura", "COMPLETA", "valor",
                                Map.of("moeda", "BRL", "base", "PRINCIPAL_REMANESCENTE", "quantia", BigDecimal.ZERO)))));
    }

    private static ConfigurableApplicationContext banco(String url, String token, ClientHttpRequestInterceptor... interceptores) {
        return new SpringApplicationBuilder(FinanciamentoApplication.class).web(WebApplicationType.NONE).profiles("local")
                .initializers((GenericApplicationContext ctx) -> {
                    ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("vertical-rde",
                            Map.of("SIGNATARIA_URL_BASE", url, "SIGNATARIA_TOKEN", token,
                                    "management.opentelemetry.tracing.export.otlp.enabled", false)));
                    ctx.registerBean(RestClientCustomizer.class,
                            () -> builder -> builder.requestInterceptors(lista -> lista.addAll(List.of(interceptores))));
                })
                .properties("spring.main.banner-mode=off", "logging.level.root=ERROR").run();
    }

    private static ChamadaRde get(String rota, String iud, int status) {
        return new ChamadaRde(HttpMethod.GET, rota, iud, status);
    }

    private record ChamadaRde(HttpMethod metodo, String rota, String iud, int status) { }

    private static final class LeiturasRde implements ClientHttpRequestInterceptor {
        private final List<ChamadaRde> chamadas = new ArrayList<>();
        private boolean registrar;
        private Runnable revogar;

        private void registrarLeituras() {
            chamadas.clear();
            registrar = true;
        }

        private List<ChamadaRde> encerrarCaptura() {
            registrar = false;
            return List.copyOf(chamadas);
        }

        private void revogarAntesDaSegunda(Runnable revogar) {
            registrarLeituras();
            this.revogar = revogar;
        }

        @Override
        public ClientHttpResponse intercept(HttpRequest requisicao, byte[] corpo, ClientHttpRequestExecution execucao)
                throws IOException {
            if (!registrar) {
                return execucao.execute(requisicao, corpo);
            }
            var uri = requisicao.getURI();
            var iud = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("IdentificadorUnicoDuplicata");
            if (revogar != null && iud != null && chamadas.stream().anyMatch(chamada -> chamada.iud() != null)) {
                var acao = revogar;
                revogar = null;
                registrar = false;
                try {
                    acao.run();
                } finally {
                    registrar = true;
                }
            }
            var resposta = execucao.execute(requisicao, corpo);
            chamadas.add(new ChamadaRde(requisicao.getMethod(), uri.getPath(), iud, resposta.getStatusCode().value()));
            return resposta;
        }
    }

    private record Escriturada(UUID id, Instant emitidaEm, BigDecimal valor) { }
}
