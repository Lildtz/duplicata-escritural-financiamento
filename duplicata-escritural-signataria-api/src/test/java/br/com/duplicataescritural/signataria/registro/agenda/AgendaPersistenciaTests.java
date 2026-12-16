package br.com.duplicataescritural.signataria.registro.agenda;

import br.com.duplicataescritural.signataria.teste.PostgresqlSignataria;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import br.com.duplicataescritural.signataria.escrituracao.aplicacao.ServicoEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ChaveIdempotencia;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.escrituracao.dominio.DadosEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.dominio.Duplicata;
import br.com.duplicataescritural.signataria.escrituracao.dominio.ExemploEscrituracao;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.DuplicataRepository;
import br.com.duplicataescritural.signataria.escrituracao.infraestrutura.persistencia.SacadorRepository;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.CarteiraNominal.ChaveUnidade;
import br.com.duplicataescritural.signataria.registro.agenda.aplicacao.ServicoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ParametrosAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.dominio.ProcessamentoAgenda;
import br.com.duplicataescritural.signataria.registro.agenda.infraestrutura.persistencia.RepositorioAgenda;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Bloqueio;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.Comprometimento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.EvidenciaDisponibilidade.SituacaoPagamento;
import br.com.duplicataescritural.signataria.registro.disponibilidade.dominio.ReferenciaDuplicata;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoAutorizacaoAgenda;
import br.com.duplicataescritural.signataria.registro.optin.dominio.AnuenciaOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;
import br.com.duplicataescritural.signataria.registro.optin.infraestrutura.persistencia.RepositorioOptIn;
import br.com.duplicataescritural.signataria.tempo.FonteTempoOperacional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@ActiveProfiles("local")
@Testcontainers
@SpringBootTest(properties = {
        "signataria.opt-in.processamento.habilitado=false", "signataria.escrituracao.processamento.habilitado=false",
        "signataria.autenticacao-local.tokens[0].sha256=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "signataria.autenticacao-local.tokens[0].financiador-id=00000000-0000-0000-0000-000000000011"
})
@Import(AgendaPersistenciaTests.ConfiguracaoRelogio.class)
class AgendaPersistenciaTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgresqlSignataria();

    private static final Instant AGORA = Instant.parse("2026-11-12T09:00:00.123456Z");
    private static final Instant FIM = AGORA.plusSeconds(3600);
    private static final AtomicReference<Instant> INSTANTE_ATUAL = new AtomicReference<>(AGORA);
    private static final LocalDate DATA = LocalDate.of(2026, 11, 12);
    private static final Financiador FINANCIADOR = new Financiador(UUID.randomUUID(), new Cnpj("12ABC34501DE35"));
    private static final Cnpj FILIAL = new Cnpj("11222333000262");
    private static final String TABELA = "escrituradora.processamento_agenda";

    @Autowired ServicoAgenda agendas;
    @Autowired ServicoAutorizacaoAgenda autorizacoes;
    @Autowired RepositorioOptIn optIns;
    @Autowired SacadorRepository sacadores;
    @Autowired ServicoEscrituracao escrituracao;
    @Autowired DuplicataRepository duplicatas;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcClient jdbc;
    @MockitoSpyBean RepositorioAgenda repositorioAgenda;

    private br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador matriz;

    enum Cenario { APROVADO, PENDENTE, RECUSADO, FUTURO, VENCIDO, CANCELADO }

    @BeforeEach
    void limparBancoDescartavel() {
        INSTANTE_ATUAL.set(AGORA);
        jdbc.sql("TRUNCATE escrituradora.item_agenda, escrituradora.processamento_agenda, escrituradora.processamento_opt_in, "
                + "escrituradora.opt_in_rde, escrituradora.autorizacao_consulta, escrituradora.processamento_escrituracao, "
                + "escrituradora.outbox_escrituracao, escrituradora.duplicata, escrituradora.sacador").update();
        matriz = sacadores.saveAndFlush(ExemploEscrituracao.sacador());
    }

    @Test
    void persisteReconstituiEIsolaProcessamentoMantendoOptInOriginal() {
        var original = optIn(Cenario.APROVADO);
        var parametros = new ParametrosAgenda(matriz.cnpj(), "  Agenda ativa  ", Abrangencia.AGENDA_ATIVA, true,
                DATA, DATA, new BigDecimal("12"), new BigDecimal("12.000"));
        var primeira = agendas.solicitar(FINANCIADOR, referencia(original), parametros);
        var segunda = agendas.solicitar(FINANCIADOR, referencia(original), parametros);
        assertThat(primeira.estado()).isEqualTo(ProcessamentoAgenda.Estado.PENDENTE);
        assertThat(primeira.tentativas()).isZero();
        assertThat(primeira.recebidoEm()).isEqualTo(AGORA);
        assertThat(primeira.proximaTentativaEm()).isEqualTo(AGORA);
        assertThat(primeira.optInId()).isEqualTo(original.id());
        assertThat(primeira.financiador()).isEqualTo(FINANCIADOR);
        assertThat(primeira.sacador()).isEqualTo(original.dados().sacador());
        assertThat(primeira.parametros()).isEqualTo(parametros);
        assertThat(parametros.nome()).isEqualTo("Agenda ativa");
        assertThat(parametros.valorFaceDe()).isEqualTo(new BigDecimal("12.00"));
        assertThat(primeira.referencias()).isNotEqualTo(segunda.referencias());

        var referencia = primeira.referencias().processamento();
        assertThat(agendas.consultarProcessamento(FINANCIADOR, referencia)).contains(primeira);
        assertThat(agendas.consultarProcessamento(new Financiador(UUID.randomUUID(), FINANCIADOR.documento()), referencia)).isEmpty();
        assertThat(agendas.consultarProcessamento(new Financiador(FINANCIADOR.id(), matriz.cnpj()), referencia)).isEmpty();

        var leitura = optIns.buscarPorId(original.id()).orElseThrow();
        leitura.optIn().cancelarPeloFinanciador(FINANCIADOR, AGORA);
        optIns.atualizar(leitura);
        var novo = optIn(Cenario.APROVADO);
        assertThat(agendas.solicitar(FINANCIADOR, referencia(novo), parametros).optInId()).isEqualTo(novo.id());
        assertThat(agendas.consultarProcessamento(FINANCIADOR, referencia)).contains(primeira);
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).execute(status ->
                autorizacoes.comOptInOriginal(primeira.optInId(), FINANCIADOR, primeira.sacador(), parametros.abrangencia(),
                        autorizacao -> autorizacao.optInId()))).isInstanceOf(AcessoOptIn.class);
    }

    @ParameterizedTest
    @EnumSource(value = Cenario.class, names = "APROVADO", mode = EnumSource.Mode.EXCLUDE)
    void negaOptInSemAutorizacaoEfetiva(Cenario cenario) {
        var optIn = optIn(cenario);
        assertThatThrownBy(() -> agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj())))
                .isInstanceOfSatisfying(AcessoOptIn.class, erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single()).isZero();
    }

    @Test
    void protegeReferenciaETitularidadePeloIdentificadorECnpjCompleto() {
        var optIn = optIn(Cenario.APROVADO);
        var referencia = referencia(optIn);
        var parametros = parametros(matriz.cnpj());
        for (var ator : new Financiador[] {new Financiador(UUID.randomUUID(), FINANCIADOR.documento()),
                new Financiador(FINANCIADOR.id(), matriz.cnpj())}) {
            assertThatThrownBy(() -> agendas.solicitar(ator, referencia, parametros))
                    .isInstanceOfSatisfying(AcessoOptIn.class,
                            erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NAO_ENCONTRADO));
        }
        var filial = sacadores.saveAndFlush(new br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador(
                UUID.randomUUID(), FILIAL, "Filial", matriz.domicilio(), matriz.inicioOperacao(), true));
        assertThatThrownBy(() -> agendas.solicitar(FINANCIADOR, referencia, parametros(filial.cnpj())))
                .isInstanceOfSatisfying(AcessoOptIn.class,
                        erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NAO_ENCONTRADO));
        assertThatThrownBy(() -> autorizacoes.comOptInAutorizado(referencia, FINANCIADOR, matriz.cnpj(),
                Abrangencia.AGENDA_ATIVA, autorizacao -> autorizacao.optInId())).isInstanceOf(IllegalTransactionStateException.class);

        var encerrada = new TransactionTemplate(transactionManager).execute(status ->
                autorizacoes.comOptInAutorizado(referencia, FINANCIADOR, matriz.cnpj(), Abrangencia.AGENDA_ATIVA,
                        autorizacao -> autorizacao));
        assertThatThrownBy(encerrada::revalidar).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"DESABILITADO", "UUID_DIVERGENTE", "CNPJ_DIVERGENTE", "INEXISTENTE"})
    void negaSolicitacaoEAcessoQuandoOCadastroAtualNaoConfirmaOSacador(String cenario) {
        var optIn = optIn(Cenario.APROVADO);
        var sacador = optIn.dados().sacador();
        var transacao = new TransactionTemplate(transactionManager);
        var idConfirmado = transacao.execute(status -> autorizacoes.comOptInOriginal(
                optIn.id(), FINANCIADOR, sacador, Abrangencia.AGENDA_ATIVA,
                ServicoAutorizacaoAgenda.Autorizacao::optInId));
        assertThat(idConfirmado).isEqualTo(optIn.id());

        var alteracao = switch (cenario) {
            case "DESABILITADO" -> "UPDATE escrituradora.sacador SET habilitado = false";
            case "UUID_DIVERGENTE" -> "UPDATE escrituradora.sacador SET id = gen_random_uuid()";
            case "CNPJ_DIVERGENTE" -> "UPDATE escrituradora.sacador SET cnpj = '" + FILIAL.valor() + "'";
            case "INEXISTENTE" -> "DELETE FROM escrituradora.sacador";
            default -> throw new AssertionError(cenario);
        };
        assertThat(jdbc.sql(alteracao + " WHERE id = :id").param("id", sacador.id()).update()).isOne();

        verificarOptInIndisponivel(() -> agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(sacador.cnpj())));
        verificarOptInIndisponivel(() -> transacao.execute(status -> autorizacoes.comOptInOriginal(
                optIn.id(), FINANCIADOR, sacador, Abrangencia.AGENDA_ATIVA,
                autorizacao -> { throw new AssertionError("Acesso indevido à operação protegida"); })));
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single()).isZero();
    }

    @Test
    void expiraNaDecisaoFinalEReverteComandoJaInserido() {
        var optIn = optIn(Cenario.APROVADO);
        doAnswer(chamada -> {
            var inserido = (ProcessamentoAgenda) chamada.callRealMethod();
            assertThat(jdbc.sql("SELECT recebido_em FROM " + TABELA + " WHERE id = :id")
                    .param("id", inserido.id()).query(java.time.OffsetDateTime.class).single().toInstant()).isEqualTo(AGORA);
            INSTANTE_ATUAL.set(FIM);
            return inserido;
        }).when(AopTestUtils.<RepositorioAgenda>getUltimateTargetObject(repositorioAgenda))
                .incluir(any(), any(), any(), any(), any(), any());

        assertThatThrownBy(() -> agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj())))
                .isInstanceOfSatisfying(AcessoOptIn.class, erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        assertThat(jdbc.sql("SELECT count(*) FROM " + TABELA).query(Long.class).single()).isZero();
    }

    private static void verificarOptInIndisponivel(Runnable operacao) {
        assertThatThrownBy(operacao::run).isInstanceOfSatisfying(AcessoOptIn.class,
                erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NAO_ENCONTRADO));
    }

    @Test
    void validaParametrosDoSubconjuntoAteOsLimitesInclusivos() {
        var cnpj = matriz.cnpj();
        var ativa = Abrangencia.AGENDA_ATIVA;
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, " ", ativa, true, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", ativa, false, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", Abrangencia.AGENDA_HISTORICA, true, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", ativa, true, DATA.plusDays(1), DATA, null, null));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", ativa, true, null, null, new BigDecimal("10"), BigDecimal.ONE));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", ativa, true, null, null, null, new BigDecimal("0.001")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new ParametrosAgenda(cnpj, "Agenda", ativa, true, null, null, null, new BigDecimal("-1")));
    }

    @Test
    void bancoValidaReferenciasParametrosReservaEConclusao() {
        var optIn = optIn(Cenario.APROVADO);
        var primeira = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj()));
        var segunda = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj()));
        restricao("uk_agenda_referencia_processamento", () -> atualizarReferencia(segunda.id(), "referencia_processamento",
                primeira.referencias().processamento()));
        restricao("uk_agenda_referencia_agenda", () -> atualizarReferencia(segunda.id(), "referencia_agenda", primeira.referencias().agenda()));
        restricao("uk_agenda_referencia_carteira", () -> atualizarReferencia(segunda.id(), "referencia_carteira", primeira.referencias().carteira()));
        restricao("ck_agenda_referencias", () -> atualizarReferencia(segunda.id(), "referencia_carteira", "invalida"));
        atualizarReferencia(primeira.id(), "referencia_processamento", "Ab" + "1".repeat(18));
        atualizarReferencia(segunda.id(), "referencia_processamento", "ab" + "1".repeat(18));
        assertThat(agendas.consultarProcessamento(FINANCIADOR, "Ab" + "1".repeat(18)).orElseThrow().id()).isEqualTo(primeira.id());
        assertThat(agendas.consultarProcessamento(FINANCIADOR, "ab" + "1".repeat(18)).orElseThrow().id()).isEqualTo(segunda.id());
        restricao("processamento_agenda_opt_in_id_fkey", () -> atualizar(primeira.id(), "opt_in_id = gen_random_uuid()"));
        restricao("ck_agenda_documentos", () -> atualizar(primeira.id(), "sacador_cnpj = '11222333'"));
        restricao("ck_agenda_parametros", () -> atualizar(primeira.id(), "valor_face_de = 0.001"));
        restricao("ck_agenda_parametros", () -> atualizar(primeira.id(), "termos_aceitos = false"));
        restricao("ck_agenda_estado", () -> atualizar(primeira.id(), "estado = 'EM_EXECUCAO', tentativas = 1"));
        restricao("ck_agenda_reserva", () -> atualizar(primeira.id(), "estado = 'EM_EXECUCAO', tentativas = 1, proxima_tentativa_em = NULL"));
        restricao("ck_agenda_temporalidade", () -> atualizar(primeira.id(), "proxima_tentativa_em = recebido_em - interval '1 microsecond'"));
        restricao("ck_agenda_resultado", () -> atualizar(primeira.id(),
                "estado = 'CONCLUIDO', tentativas = 1, proxima_tentativa_em = NULL, finalizado_em = recebido_em"));
        restricao("ck_agenda_estado", () -> atualizar(primeira.id(),
                "estado = 'FALHA_DEFINITIVA', tentativas = 1, proxima_tentativa_em = NULL, finalizado_em = recebido_em"));
    }

    @Test
    void fotografiaExigeEvidenciaEDeduplicaUuidEIudNaMesmaAgenda() {
        var optIn = optIn(Cenario.APROVADO);
        var agenda = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj()));
        var outra = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj()));
        concluirComoFixture(agenda.id());
        concluirComoFixture(outra.id());
        var dados = ExemploEscrituracao.dados();
        var pedido = escrituracao.receber(matriz.fotografia(), new ChaveIdempotencia("item-agenda"), dados);
        var duplicata = duplicatas.saveAndFlush(Duplicata.escriturar(pedido, AGORA));
        var outrosDados = new DadosEscrituracao(dados.sacado(), dados.tipoDuplicata(), "DUP-2", "FAT-2",
                dados.numeroParcela(), dados.dataFaturamento(), dados.dataVencimento(), dados.valorFatura(),
                dados.valorDuplicata(), dados.documentoFiscal());
        var segundoPedido = escrituracao.receber(matriz.fotografia(), new ChaveIdempotencia("item-agenda-2"), outrosDados);
        var segundaDuplicata = duplicatas.saveAndFlush(Duplicata.escriturar(segundoPedido, AGORA));

        var conhecido = evidencia(duplicata, SituacaoPagamento.EM_ABERTO,
                Comprometimento.COMPROMETIDA, Bloqueio.CONFIRMADO, Bloqueio.SEM_BLOQUEIO);
        var desconhecido = evidencia(duplicata, SituacaoPagamento.PARCIALMENTE_LIQUIDADA,
                Comprometimento.DESCONHECIDO, Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO);
        incluirItem(agenda.id(), duplicata.iud(), conhecido);
        incluirItem(outra.id(), duplicata.iud(), desconhecido);
        assertThat(jdbc.sql("""
                SELECT processamento_id, evidencia_pagamento, evidencia_comprometimento, evidencia_bloqueio_sacador,
                    evidencia_bloqueio_judicial FROM escrituradora.item_agenda
                """).query().listOfRows()).extracting(row -> row.get("processamento_id"), row -> row.get("evidencia_pagamento"),
                        row -> row.get("evidencia_comprometimento"), row -> row.get("evidencia_bloqueio_sacador"),
                        row -> row.get("evidencia_bloqueio_judicial"))
                .containsExactlyInAnyOrder(tuple(agenda.id(), "EM_ABERTO", "COMPROMETIDA", "CONFIRMADO", "SEM_BLOQUEIO"),
                        tuple(outra.id(), "PARCIALMENTE_LIQUIDADA", "DESCONHECIDO", "DESCONHECIDO", "DESCONHECIDO"));
        var semImpedimentos = evidencia(segundaDuplicata, SituacaoPagamento.EM_ABERTO,
                Comprometimento.SEM_COMPROMETIMENTO, Bloqueio.SEM_BLOQUEIO, Bloqueio.SEM_BLOQUEIO);
        restricao("pk_item_agenda", () -> incluirItem(agenda.id(), segundaDuplicata.iud(), conhecido));
        restricao("uk_item_agenda_iud", () -> incluirItem(agenda.id(), duplicata.iud(), semImpedimentos));
        restricao("item_agenda_evidencia_pagamento_check",
                () -> incluirItem(agenda.id(), segundaDuplicata.iud(), evidencia(segundaDuplicata, SituacaoPagamento.LIQUIDADA,
                        Comprometimento.SEM_COMPROMETIMENTO, Bloqueio.SEM_BLOQUEIO, Bloqueio.SEM_BLOQUEIO)));

        for (var coluna : new String[]{"evidencia_comprometimento", "evidencia_bloqueio_sacador", "evidencia_bloqueio_judicial"}) {
            var alterar = "UPDATE escrituradora.item_agenda SET " + coluna + " = ";
            restricao("item_agenda_" + coluna + "_check", () -> jdbc.sql(alterar + "'INDEVIDO'").update());
            restricao(coluna, () -> jdbc.sql(alterar + "DEFAULT").update());
        }
    }

    @Test
    void agregaPorEstabelecimentoEVencimentoSemLimitarATotalizacaoAoMaximoIndividual() {
        var matrizSacado = new Cnpj("12ABC34501DE35");
        var filialSacado = new Cnpj("12ABC34501DF16");
        var optIn = optIn(Cenario.APROVADO);
        var agenda = agendaConcluida(optIn);
        var primeira = escriturar(matriz, "1", matrizSacado, DATA, "999999999999.99");
        var segunda = escriturar(matriz, "2", matrizSacado, DATA, "0.02");
        var terceiro = escriturar(matriz, "3", matrizSacado, DATA.plusDays(1), "0.10");
        var quarto = escriturar(matriz, "4", filialSacado, DATA, "0.20");
        for (var duplicata : List.of(primeira, segunda, terceiro, quarto)) {
            incluirItemMaterializado(agenda, duplicata);
        }
        var novaFotografia = agendaConcluida(optIn);
        incluirItemMaterializado(novaFotografia, segunda);

        var filial = sacadores.saveAndFlush(new br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador(
                UUID.randomUUID(), FILIAL, "Filial", matriz.domicilio(), matriz.inicioOperacao(), true));
        var outraAgenda = agendaConcluida(optIn(Cenario.APROVADO, new Sacador(filial.id(), filial.cnpj())));
        var outraDuplicata = escriturar(filial, "5", matrizSacado, DATA, "88.88");
        incluirItemMaterializado(outraAgenda, outraDuplicata);

        var carteira = carteira(agenda);
        var unidade = new ChaveUnidade(matriz.cnpj(), matrizSacado, DATA);
        assertThat(carteira.idAgenda()).isEqualTo(agenda.referencias().agenda());
        assertThat(carteira.idCarteira()).isEqualTo(agenda.referencias().carteira());
        assertThat(carteira.referenciaRecebiveisEm()).isEqualTo(AGORA);
        assertThat(carteira.sacador()).isEqualTo(matriz.cnpj());
        assertThat(carteira.quantidadeDuplicatas()).isEqualTo(4);
        assertThat(carteira.quantidadeUnidadesRepresentadas()).isEqualTo(3);
        assertThat(carteira.valorNominalTotal()).isEqualTo(new BigDecimal("1000000000000.31"));
        assertThat(carteira.unidades()).containsExactly(
                new CarteiraNominal.Unidade(unidade, 2, new BigDecimal("1000000000000.01")),
                new CarteiraNominal.Unidade(new ChaveUnidade(matriz.cnpj(), matrizSacado, DATA.plusDays(1)),
                        1, new BigDecimal("0.10")),
                new CarteiraNominal.Unidade(new ChaveUnidade(matriz.cnpj(), filialSacado, DATA), 1, new BigDecimal("0.20")));
        assertThat(carteira(outraAgenda).unidades()).containsExactly(
                new CarteiraNominal.Unidade(new ChaveUnidade(FILIAL, matrizSacado, DATA), 1, new BigDecimal("88.88")));
        assertThat(carteira(novaFotografia).unidades()).containsExactly(
                new CarteiraNominal.Unidade(unidade, 1, new BigDecimal("0.02")));

        var referencias = agenda.referencias();
        var selecao = agendas.consultarDuplicataDaCarteira(FINANCIADOR, referencias.agenda(), referencias.carteira(),
                segunda.iud()).orElseThrow();
        assertThat(selecao.duplicata()).isEqualTo(
                new CarteiraNominal.DuplicataMaterializada(segunda.iud(), unidade, new BigDecimal("0.02")));
        assertThat(selecao.carteira()).isEqualTo(carteira);
        assertThat(agendas.consultarDuplicataDaCarteira(FINANCIADOR, referencias.agenda(), referencias.carteira(),
                outraDuplicata.iud())).isEmpty();
        assertThat(agendas.consultarDuplicataDaCarteira(FINANCIADOR, referencias.agenda(), referencias.carteira(),
                " " + segunda.iud())).isEmpty();

        assertThat(jdbc.sql("""
                UPDATE escrituradora.duplicata
                SET dados = dados || '{"valorDuplicata": 8.88, "valorFatura": 8.88, "dataVencimento": "2027-01-31"}'::jsonb
                WHERE id = :id
                """).param("id", segunda.id()).update()).isOne();
        assertThat(carteira(agenda)).isEqualTo(carteira);
        assertThat(agendas.consultarDuplicataDaCarteira(FINANCIADOR, referencias.agenda(), referencias.carteira(),
                segunda.iud())).contains(selecao);
    }

    @Test
    void distingueCarteiraVaziaDeParIncompativelAgendaPendenteETitularAlheio() {
        var optIn = optIn(Cenario.APROVADO);
        var vazia = agendaConcluida(optIn).referencias();
        var outra = agendaConcluida(optIn).referencias();
        var pendente = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(matriz.cnpj())).referencias();

        var carteira = agendas.consultarCarteiraNominal(FINANCIADOR, vazia.agenda(), vazia.carteira()).orElseThrow();
        assertThat(carteira.quantidadeDuplicatas()).isZero();
        assertThat(carteira.quantidadeUnidadesRepresentadas()).isZero();
        assertThat(carteira.valorNominalTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(agendas.consultarCarteiraNominal(FINANCIADOR, vazia.agenda(), outra.carteira())).isEmpty();
        assertThat(agendas.consultarCarteiraNominal(FINANCIADOR, pendente.agenda(), pendente.carteira())).isEmpty();
        for (var outro : List.of(new Financiador(UUID.randomUUID(), FINANCIADOR.documento()),
                new Financiador(FINANCIADOR.id(), new Cnpj("12ABC34501DF16")))) {
            assertThat(agendas.consultarCarteiraNominal(outro, vazia.agenda(), vazia.carteira())).isEmpty();
        }
        assertThat(agendas.consultarDuplicataDaCarteira(FINANCIADOR, vazia.agenda(), outra.carteira(),
                "00000000000000000001")).isEmpty();
    }

    @Test
    void exigeConcessaoOriginalMesmoAposNovaAutorizacao() {
        var optIn = optIn(Cenario.APROVADO);
        var antiga = agendaConcluida(optIn).referencias();
        var leitura = optIns.buscarPorId(optIn.id()).orElseThrow();
        leitura.optIn().cancelarPeloFinanciador(FINANCIADOR, AGORA);
        optIns.atualizar(leitura);
        var nova = agendaConcluida(optIn(Cenario.APROVADO));
        assertThat(carteira(nova).idCarteira()).isEqualTo(nova.referencias().carteira());

        assertThatThrownBy(() -> agendas.consultarCarteiraNominal(FINANCIADOR, antiga.agenda(), antiga.carteira()))
                .isInstanceOfSatisfying(AcessoOptIn.class, erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        assertThatThrownBy(() -> agendas.consultarDuplicataDaCarteira(FINANCIADOR, antiga.agenda(), antiga.carteira(),
                "00000000000000000001")).isInstanceOf(AcessoOptIn.class);
    }

    @Test
    void revalidaVigenciaDepoisDeLerOsGrupos() {
        var agenda = agendaConcluida(optIn(Cenario.APROVADO));
        var referencias = agenda.referencias();
        INSTANTE_ATUAL.set(FIM.minusNanos(1_000));
        assertThat(carteira(agenda).referenciaRecebiveisEm()).isEqualTo(AGORA);
        doAnswer(chamada -> {
            var resultado = chamada.callRealMethod();
            INSTANTE_ATUAL.set(FIM);
            return resultado;
        }).when(AopTestUtils.<RepositorioAgenda>getUltimateTargetObject(repositorioAgenda))
                .agruparUnidadesNominais(agenda.id(), matriz.cnpj());

        assertThatThrownBy(() -> agendas.consultarCarteiraNominal(FINANCIADOR, referencias.agenda(), referencias.carteira()))
                .isInstanceOfSatisfying(AcessoOptIn.class, erro -> assertThat(erro.motivo()).isEqualTo(AcessoOptIn.Motivo.NEGADO));
        assertThatThrownBy(() -> carteira(agenda)).isInstanceOf(AcessoOptIn.class);
    }

    private CarteiraNominal carteira(ProcessamentoAgenda agenda) {
        var referencias = agenda.referencias();
        return agendas.consultarCarteiraNominal(FINANCIADOR, referencias.agenda(), referencias.carteira()).orElseThrow();
    }

    private ProcessamentoAgenda agendaConcluida(OptIn optIn) {
        var agenda = agendas.solicitar(FINANCIADOR, referencia(optIn), parametros(optIn.dados().sacador().cnpj()));
        concluirComoFixture(agenda.id());
        return agenda;
    }

    private Duplicata escriturar(br.com.duplicataescritural.signataria.escrituracao.dominio.Sacador sacador,
            String numero, Cnpj sacado, LocalDate vencimento, String valorNominal) {
        var exemplo = ExemploEscrituracao.dados();
        var valor = new BigDecimal(valorNominal);
        var numeroComercial = "CARTEIRA-" + numero;
        var dados = new DadosEscrituracao(new DadosEscrituracao.Sacado(sacado.valor(), "Sacado", exemplo.sacado().domicilio()),
                exemplo.tipoDuplicata(), numeroComercial, numeroComercial, 1, exemplo.dataFaturamento(), vencimento,
                valor, valor, exemplo.documentoFiscal());
        var pedido = escrituracao.receber(sacador.fotografia(), new ChaveIdempotencia(numeroComercial), dados);
        return duplicatas.saveAndFlush(Duplicata.escriturar(pedido, AGORA));
    }

    private void incluirItemMaterializado(ProcessamentoAgenda agenda, Duplicata duplicata) {
        incluirItem(agenda.id(), duplicata.iud(), evidencia(duplicata, SituacaoPagamento.EM_ABERTO,
                Comprometimento.DESCONHECIDO, Bloqueio.DESCONHECIDO, Bloqueio.DESCONHECIDO));
    }

    private void concluirComoFixture(UUID id) {
        atualizar(id, """
                estado = 'CONCLUIDO', tentativas = 1, proxima_tentativa_em = NULL, tentativa_iniciada_em = recebido_em,
                referencia_recebiveis_em = recebido_em, materializada_em = recebido_em,
                autorizacao_decidida_em = recebido_em, finalizado_em = recebido_em
                """);
    }

    private EvidenciaDisponibilidade evidencia(Duplicata duplicata, SituacaoPagamento pagamento,
            Comprometimento comprometimento, Bloqueio bloqueioSacador, Bloqueio bloqueioJudicial) {
        var fonte = new EvidenciaDisponibilidade.Fonte("catalogo-local", "fixture", "escrituracao-local");
        var referencia = new ReferenciaDuplicata(fonte.origemEscrituracao(), duplicata.id(),
                duplicata.sacadorId(), duplicata.sacadorCnpj());
        return new EvidenciaDisponibilidade(referencia, fonte, AGORA, FIM, EvidenciaDisponibilidade.SituacaoDuplicata.ATIVA,
                pagamento, comprometimento, bloqueioSacador, bloqueioJudicial);
    }

    private void incluirItem(UUID agenda, String iud, EvidenciaDisponibilidade evidencia) {
        jdbc.sql("""
                INSERT INTO escrituradora.item_agenda (processamento_id, duplicata_id, iud, sacado_cnpj,
                    faturamento, vencimento, valor_face, escriturada_em, evidencia_origem, evidencia_versao,
                    evidencia_origem_escrituracao, evidencia_referencia_em, evidencia_valida_ate, evidencia_pagamento,
                    evidencia_comprometimento, evidencia_bloqueio_sacador, evidencia_bloqueio_judicial)
                SELECT :agenda, id, :iud, dados -> 'sacado' ->> 'cnpj', (dados ->> 'dataFaturamento')::date,
                    (dados ->> 'dataVencimento')::date, (dados ->> 'valorDuplicata')::numeric, escriturada_em,
                    :origem, :versao, :origemEscrituracao, :referencia, :validaAte, :pagamento, :comprometimento,
                    :bloqueioSacador, :bloqueioJudicial
                FROM escrituradora.duplicata WHERE id = :duplicata
                """).param("agenda", agenda).param("duplicata", evidencia.duplicata().duplicataId()).param("iud", iud)
                .param("origem", evidencia.fonte().origem()).param("versao", evidencia.fonte().versao())
                .param("origemEscrituracao", evidencia.fonte().origemEscrituracao())
                .param("referencia", evidencia.referenciaEm().atOffset(ZoneOffset.UTC))
                .param("validaAte", evidencia.validaAte().atOffset(ZoneOffset.UTC)).param("pagamento", evidencia.pagamento().name())
                .param("comprometimento", evidencia.comprometimento().name()).param("bloqueioSacador", evidencia.bloqueioSacador().name())
                .param("bloqueioJudicial", evidencia.bloqueioJudicial().name()).update();
    }

    private void atualizarReferencia(UUID id, String coluna, String referencia) {
        jdbc.sql("UPDATE " + TABELA + " SET " + coluna + " = :referencia WHERE id = :id")
                .param("id", id).param("referencia", referencia).update();
    }

    private void atualizar(UUID id, String clausula) {
        jdbc.sql("UPDATE " + TABELA + " SET " + clausula + " WHERE id = :id").param("id", id).update();
    }

    private static void restricao(String nome, Runnable operacao) {
        assertThatThrownBy(operacao::run).isInstanceOfSatisfying(DataIntegrityViolationException.class,
                erro -> assertThat(erro.getMostSpecificCause()).isInstanceOf(SQLException.class)
                        .hasMessageContaining(nome));
    }

    private OptIn optIn(Cenario cenario) {
        return optIn(cenario, new Sacador(matriz.id(), matriz.cnpj()));
    }

    private OptIn optIn(Cenario cenario, Sacador sacador) {
        var informado = AGORA.minusSeconds(120);
        var inicio = cenario == Cenario.FUTURO ? AGORA.plusSeconds(1) : AGORA.minusSeconds(60);
        var fim = cenario == Cenario.VENCIDO ? AGORA : FIM;
        var parametros = new ParametrosOptIn(Abrangencia.AGENDA_ATIVA, inicio, fim);
        var dados = new DadosOptIn(FINANCIADOR, sacador, "autorizacao-local", DATA, parametros);
        var anuencia = new AnuenciaOptIn(FINANCIADOR, sacador, dados.codigoAutorizacao(), DATA, parametros);
        var optIn = OptIn.informar(UUID.randomUUID(), FINANCIADOR, dados, Optional.of(anuencia), informado, AGORA.plusSeconds(30));
        optIn.vincularIdentificadorExterno(UUID.randomUUID().toString());
        switch (cenario) {
            case PENDENTE -> { }
            case RECUSADO -> optIn.recusar(sacador, OptIn.MotivoRecusa.NAO_AUTORIZADO, informado, informado);
            default -> optIn.aprovar(sacador, informado, informado);
        }
        if (cenario == Cenario.CANCELADO) {
            optIn.cancelarPeloFinanciador(FINANCIADOR, AGORA.minusSeconds(1));
        }
        optIns.incluir(optIn);
        return optIn;
    }

    private static String referencia(OptIn optIn) {
        return optIn.identificadorExterno().orElseThrow();
    }

    private static ParametrosAgenda parametros(Cnpj sacador) {
        return new ParametrosAgenda(sacador, "Agenda ativa", Abrangencia.AGENDA_ATIVA, true, null, null, null, null);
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
        Clock relogioAgendaTeste() {
            return new Clock() {
                @Override public Instant instant() { return INSTANTE_ATUAL.get(); }
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zona) { return Clock.fixed(instant(), zona); }
            };
        }
    }
}
