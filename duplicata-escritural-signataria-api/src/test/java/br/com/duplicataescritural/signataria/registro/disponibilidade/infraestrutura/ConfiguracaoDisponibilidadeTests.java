package br.com.duplicataescritural.signataria.registro.disponibilidade.infraestrutura;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Fonte;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio.SEM_BLOQUEIO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento.SEM_COMPROMETIMENTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoDuplicata.ATIVA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento.EM_ABERTO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Motivo.BLOQUEIO_JUDICIAL_DESCONHECIDO;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Motivo.EVIDENCIA_AUSENTE;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Resultado.INDETERMINADA;
import static br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.MotorDisponibilidade.Resultado.LIVRE;
import static org.assertj.core.api.Assertions.assertThat;

class ConfiguracaoDisponibilidadeTests {
    private static final String PREFIXO = "signataria.disponibilidade.";
    private static final String ORIGEM = "ESCRITURACAO_LOCAL";
    private static final UUID DUPLICATA_ID = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID SACADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final UUID OUTRO_ID = UUID.fromString("00000000-0000-0000-0000-000000000013");
    private static final Cnpj CNPJ_SACADOR = new Cnpj("12ABC34501DE35");
    private static final ReferenciaDuplicata DUPLICATA = new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, SACADOR_ID, CNPJ_SACADOR);
    private static final Instant REFERENCIA = Instant.parse("2030-01-10T10:00:00Z");
    private static final Instant LIMITE = REFERENCIA.plusSeconds(3600);

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracaoDisponibilidade.class);
    private final ApplicationContextRunner local = contexto.withPropertyValues("spring.profiles.active=local");
    private final ApplicationContextRunner catalogoConfigurado = local.withPropertyValues(
            PREFIXO + "origem=CATALOGO_CENARIO_01", PREFIXO + "versao=2",
            PREFIXO + "origem-escrituracao=" + ORIGEM);

    @Test
    void disponibilizaCatalogoVazioNoPerfilLocalSemConfiguracaoDeCenario() {
        local.run(ctx -> {
            assertThat(ctx).hasNotFailed().hasSingleBean(CatalogoDisponibilidadeSimulado.class);
            var catalogo = ctx.getBean(CatalogoDisponibilidadeSimulado.class);
            assertThat(catalogo.fonte().versao()).isNotBlank();
            var avaliacao = ctx.getBean(MotorDisponibilidade.class)
                    .avaliar(DUPLICATA, REFERENCIA, REFERENCIA, catalogo.buscar(DUPLICATA));
            assertThat(avaliacao).isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(EVIDENCIA_AUSENTE)));
        });
    }

    @Test
    void aceitaCatalogoVazioComMetadadosExplicitos() {
        catalogoConfigurado.run(ctx -> {
            var catalogo = ctx.getBean(CatalogoDisponibilidadeSimulado.class);
            assertThat(catalogo.fonte()).isEqualTo(new Fonte("CATALOGO_CENARIO_01", "2", ORIGEM));
            assertThat(catalogo.buscar(DUPLICATA)).isEmpty();
        });
    }

    @Test
    void restringeCatalogoAoPerfilLocalMesmoComConfiguracaoPresente() {
        contexto.withPropertyValues(propriedadesItem(0, "12ABC34501DE35")).run(ctx -> assertThat(ctx)
                .hasNotFailed().doesNotHaveBean(CatalogoDisponibilidadeSimulado.class));
    }

    @Test
    void carregaEvidenciaAlfanumericaEIsolaPorTodaAIdentidade() {
        catalogoConfigurado.withPropertyValues(propriedadesItem(0, "12.abc.345/01de-35")).run(ctx -> {
            var catalogo = ctx.getBean(CatalogoDisponibilidadeSimulado.class);
            var evidencia = catalogo.buscar(DUPLICATA).orElseThrow();
            assertThat(evidencia.duplicata().cnpjSacador().valor()).isEqualTo("12ABC34501DE35");
            assertThat(evidencia.fonte()).isSameAs(catalogo.fonte());
            assertThat(evidencia.fonte().autoridade()).isEqualTo("SIGNATARIA_SIMULADA");
            assertThat(evidencia.referenciaEm()).isEqualTo(REFERENCIA);
            assertThat(evidencia.validaAte()).isEqualTo(LIMITE);
            assertThat(evidencia.bloqueioSacador()).isEqualTo(SEM_BLOQUEIO);
            assertThat(evidencia.bloqueioJudicial()).isEqualTo(SEM_BLOQUEIO);
            assertThat(ctx.getBean(MotorDisponibilidade.class)
                    .avaliar(DUPLICATA, REFERENCIA, REFERENCIA, catalogo.buscar(DUPLICATA)).resultado()).isEqualTo(LIVRE);
            assertThat(catalogo.buscar(new ReferenciaDuplicata("OUTRA_ORIGEM", DUPLICATA_ID, SACADOR_ID, CNPJ_SACADOR))).isEmpty();
            assertThat(catalogo.buscar(new ReferenciaDuplicata(ORIGEM, OUTRO_ID, SACADOR_ID, CNPJ_SACADOR))).isEmpty();
            assertThat(catalogo.buscar(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, OUTRO_ID, CNPJ_SACADOR))).isEmpty();
            assertThat(catalogo.buscar(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, SACADOR_ID, new Cnpj("12ABC34501DF16")))).isEmpty();
        });
    }

    @Test
    void vinculaDeclaracaoFinanceiraOpcionalAoMesmoItemDeCatalogo() {
        var financeiro = PREFIXO + "evidencias[0].financeira.";
        catalogoConfigurado.withPropertyValues(propriedadesItem(0, CNPJ_SACADOR.valor()))
                .withPropertyValues(financeiro + "id=cenario-quantitativo", financeiro + "referencia-em=" + REFERENCIA,
                        financeiro + "valida-ate=" + LIMITE, financeiro + "saldo-remanescente.moeda=BRL",
                        financeiro + "saldo-remanescente.base=PRINCIPAL_REMANESCENTE",
                        financeiro + "saldo-remanescente.quantia=42.23", financeiro + "efeitos=",
                        financeiro + "conjunto-efeitos.cobertura=COMPLETA", financeiro + "conjunto-efeitos.valor.moeda=BRL",
                        financeiro + "conjunto-efeitos.valor.base=PRINCIPAL_REMANESCENTE",
                        financeiro + "conjunto-efeitos.valor.quantia=0")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    var catalogo = ctx.getBean(CatalogoDisponibilidadeSimulado.class);
                    var evidencia = catalogo.buscarFinanceira(DUPLICATA).orElseThrow();
                    assertThat(evidencia.duplicata()).isEqualTo(DUPLICATA);
                    assertThat(evidencia.fonte()).isEqualTo(catalogo.fonte());
                    assertThat(evidencia.declaracao().saldoRemanescente().quantia()).isEqualByComparingTo("42.23");
                    assertThat(evidencia.declaracao().efeitos()).isEmpty();
                    assertThat(catalogo.buscarFinanceira(new ReferenciaDuplicata(ORIGEM, DUPLICATA_ID, OUTRO_ID,
                            CNPJ_SACADOR))).isEmpty();
                });
    }

    @Test
    void rejeitaIdentidadesDuplicadasInclusiveComCnpjEmFormatosDistintos() {
        catalogoConfigurado.withPropertyValues(propriedadesItem(0, "12ABC34501DE35"))
                .withPropertyValues(propriedadesItem(1, "12.abc.345/01de-35"))
                .run(ctx -> assertThat(ctx).hasFailed().getFailure()
                        .hasRootCauseMessage("Identidade de duplicata duplicada no catálogo"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"origem", "versao", "origem-escrituracao"})
    void exigeIdentificacaoExplicitaDeCatalogoConfigurado(String ausente) {
        var metadados = Stream.of("origem=CATALOGO_CENARIO_01", "versao=2", "origem-escrituracao=" + ORIGEM)
                .filter(propriedade -> !propriedade.startsWith(ausente + "="))
                .map(propriedade -> PREFIXO + propriedade)
                .toArray(String[]::new);
        local.withPropertyValues(metadados).withPropertyValues(propriedadesItem(0, "12ABC34501DE35"))
                .run(ctx -> assertThat(ctx).hasFailed().getFailure()
                        .hasRootCauseMessage("Fonte exige origem, versão e origem de Escrituração"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"cnpj-sacador=12ABC34501DE36", "sacador-id=inválido", "pagamento=QUITADA",
            "valida-ate=2030-01-10T10:00:00Z", "valida-ate=2030-01-10T09:00:00Z",
            "referencia-em=sem-data", "pagamento=", "campo-desconhecido=true",
            "bloqueio-sacador=INEXISTENTE", "bloqueio-judicial=INEXISTENTE"})
    void rejeitaConfiguracaoInvalidaSemConverterErroEmAusencia(String propriedade) {
        catalogoConfigurado.withPropertyValues(propriedadesItem(0, "12ABC34501DE35"))
                .withPropertyValues(PREFIXO + "evidencias[0]." + propriedade)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @ParameterizedTest
    @CsvSource({
        "bloqueio-sacador, Situação do bloqueio pelo Sacador obrigatória",
        "bloqueio-judicial, Situação do bloqueio por constrição judicial obrigatória"
    })
    void exigeQueCadaBloqueioSejaDeclarado(String propriedade, String erro) {
        var propriedades = Stream.of(propriedadesItem(0, "12ABC34501DE35"))
                .filter(item -> !item.startsWith(PREFIXO + "evidencias[0]." + propriedade + "="))
                .toArray(String[]::new);

        catalogoConfigurado.withPropertyValues(propriedades)
                .run(ctx -> assertThat(ctx).hasFailed().getFailure().hasRootCauseMessage(erro));
    }

    @Test
    void aceitaBloqueioDesconhecidoExplicitamenteSemLiberarDuplicata() {
        catalogoConfigurado.withPropertyValues(propriedadesItem(0, "12ABC34501DE35"))
                .withPropertyValues(PREFIXO + "evidencias[0].bloqueio-judicial=DESCONHECIDO")
                .run(ctx -> {
                    var catalogo = ctx.getBean(CatalogoDisponibilidadeSimulado.class);
                    var evidencia = catalogo.buscar(DUPLICATA);
                    assertThat(evidencia.orElseThrow().bloqueioJudicial()).isEqualTo(Bloqueio.DESCONHECIDO);
                    assertThat(ctx.getBean(MotorDisponibilidade.class).avaliar(DUPLICATA, REFERENCIA, REFERENCIA, evidencia))
                            .isEqualTo(new MotorDisponibilidade.Avaliacao(INDETERMINADA, List.of(BLOQUEIO_JUDICIAL_DESCONHECIDO)));
                });
    }

    @Test
    void copiaEvidenciasEImpossibilitaAlteracaoPelaColecaoOriginal() {
        var fonte = new Fonte("CATALOGO_CENARIO_01", "2", ORIGEM);
        var evidencia = new EvidenciaDisponibilidade(DUPLICATA, fonte, REFERENCIA, LIMITE,
                ATIVA, EM_ABERTO, SEM_COMPROMETIMENTO, SEM_BLOQUEIO, SEM_BLOQUEIO);
        var itens = new ArrayList<>(List.of(evidencia));
        var catalogo = new CatalogoDisponibilidadeSimulado(fonte, itens);

        itens.clear();

        assertThat(catalogo.buscar(DUPLICATA)).contains(evidencia);
    }

    private static String[] propriedadesItem(int indice, String cnpj) {
        var prefixo = PREFIXO + "evidencias[" + indice + "].";
        return new String[]{
                prefixo + "duplicata-id=" + DUPLICATA_ID, prefixo + "sacador-id=" + SACADOR_ID,
                prefixo + "cnpj-sacador=" + cnpj, prefixo + "referencia-em=" + REFERENCIA, prefixo + "valida-ate=" + LIMITE,
                prefixo + "situacao=ATIVA", prefixo + "pagamento=EM_ABERTO", prefixo + "comprometimento=SEM_COMPROMETIMENTO",
                prefixo + "bloqueio-sacador=SEM_BLOQUEIO", prefixo + "bloqueio-judicial=SEM_BLOQUEIO"
        };
    }
}
