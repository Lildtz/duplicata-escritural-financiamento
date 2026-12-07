package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import br.com.duplicataescritural.signataria.escrituracao.dominio.Cnpj;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static br.com.duplicataescritural.signataria.registro.optin.dominio.ImpedimentoOptOut.Situacao.*;
import static br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.Estado.*;
import static br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class OptInTests {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SACADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID FINANCIADOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID OUTRO_ID = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final Sacador SACADOR = new Sacador(SACADOR_ID, new Cnpj("12.ABC.345/01DE-35"));
    private static final Sacador FILIAL = new Sacador(OUTRO_ID, new Cnpj("12ABC34501DF16"));
    private static final Financiador FINANCIADOR = new Financiador(FINANCIADOR_ID, new Cnpj("11222333000181"));
    private static final Financiador OUTRO_FINANCIADOR = new Financiador(OUTRO_ID, FINANCIADOR.documento());
    private static final Financiador DOCUMENTO_FINANCIADOR_DIVERGENTE =
            new Financiador(FINANCIADOR_ID, new Cnpj("11222333000262"));
    private static final String RAIZ_SACADOR = "12ABC345";
    private static final String CODIGO = "AUT-SIMULADA-01";
    private static final LocalDate DATA_ANUENCIA = LocalDate.parse("2030-01-09");
    private static final Instant INFORMADO = Instant.parse("2030-01-10T10:00:00Z");
    private static final Instant LIMITE_MANIFESTACAO = Instant.parse("2030-01-11T10:00:00Z");
    private static final Instant INICIO_VIGENCIA = Instant.parse("2030-01-10T11:00:00Z");
    private static final Instant FIM_VIGENCIA = Instant.parse("2030-01-15T00:00:00Z");
    private static final Instant MANIFESTADO = INICIO_VIGENCIA.minusSeconds(1800);
    private static final Instant EFETIVADO = INICIO_VIGENCIA.plusSeconds(10);
    private static final Instant CANCELADO_EM = INICIO_VIGENCIA.plusSeconds(3600);
    private static final ParametrosOptIn PARAMETROS = new ParametrosOptIn(AGENDA_ATIVA, INICIO_VIGENCIA, FIM_VIGENCIA);
    private static final DadosOptIn INFORME = new DadosOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA, PARAMETROS);
    private static final AnuenciaOptIn ANUENCIA = new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA, PARAMETROS);

    @Test
    void reconstituicaoRejeitaAnuenciaPersistidaDivergente() {
        var divergente = new AnuenciaOptIn(FINANCIADOR, FILIAL, CODIGO, DATA_ANUENCIA, PARAMETROS);
        assertThatIllegalArgumentException().isThrownBy(() -> OptIn.reconstituir(ID, INFORME, divergente,
                INFORMADO, LIMITE_MANIFESTACAO, Optional.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void reconstituicaoRejeitaManifestacaoForaDaJanela() {
        var fato = new OptIn.Manifestacao(APROVADO, Optional.empty(), LIMITE_MANIFESTACAO, LIMITE_MANIFESTACAO);
        assertThatIllegalArgumentException().isThrownBy(() -> OptIn.reconstituir(ID, INFORME, ANUENCIA,
                INFORMADO, LIMITE_MANIFESTACAO, Optional.empty(), Optional.of(fato), Optional.empty()));
    }

    @Test
    void fatosPersistidosExigemMotivoApenasEmCasoDeRecusa() {
        assertThatIllegalArgumentException().isThrownBy(() -> new OptIn.Manifestacao(
                APROVADO, Optional.of(OptIn.MotivoRecusa.NAO_AUTORIZADO), MANIFESTADO, EFETIVADO));
        assertThatIllegalArgumentException().isThrownBy(() -> new OptIn.Manifestacao(
                RECUSADO, Optional.empty(), MANIFESTADO, EFETIVADO));
    }

    @Test
    void reconstituicaoRejeitaCancelamentoSemAprovacaoOuAnteriorAEla() {
        var cancelamento = new OptIn.Cancelamento(OptIn.AutorCancelamento.SACADOR, MANIFESTADO);
        var aprovacao = new OptIn.Manifestacao(APROVADO, Optional.empty(), MANIFESTADO, EFETIVADO);
        assertThatIllegalStateException().isThrownBy(() -> OptIn.reconstituir(ID, INFORME, ANUENCIA,
                INFORMADO, LIMITE_MANIFESTACAO, Optional.empty(), Optional.empty(), Optional.of(cancelamento)));
        assertThatIllegalArgumentException().isThrownBy(() -> OptIn.reconstituir(ID, INFORME, ANUENCIA,
                INFORMADO, LIMITE_MANIFESTACAO, Optional.empty(), Optional.of(aprovacao), Optional.of(cancelamento)));
    }

    @Test
    void informaPedidoPendenteComAnuenciaEIdentidadesSeparadas() {
        var optIn = pendente();

        assertThat(optIn.id()).isEqualTo(ID);
        assertThat(optIn.dados()).isEqualTo(INFORME);
        assertThat(optIn.anuencia()).isEqualTo(ANUENCIA);
        assertThat(optIn.informadoEm()).isEqualTo(INFORMADO);
        assertThat(optIn.limiteManifestacao()).isEqualTo(LIMITE_MANIFESTACAO);
        assertThat(optIn.estado()).isEqualTo(PENDENTE);
        assertThat(optIn.identificadorExterno()).isEmpty();
        assertThat(optIn.manifestacao()).isEmpty();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, EFETIVADO)).isFalse();
    }

    @Test
    void codigoDeAutorizacaoNoInformeNaoSubstituiAnuencia() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, INFORME, Optional.empty(), INFORMADO, LIMITE_MANIFESTACAO))
                .withMessage("Evidência de anuência obrigatória");
    }

    @ParameterizedTest
    @MethodSource("anuenciasDivergentes")
    void rejeitaAnuenciaQueNaoCobreIntegralmenteOInforme(AnuenciaOptIn divergente) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, INFORME, Optional.of(divergente), INFORMADO, LIMITE_MANIFESTACAO))
                .withMessage("Evidência de anuência incompatível com o informe");
    }

    static Stream<AnuenciaOptIn> anuenciasDivergentes() {
        return Stream.of(
                new AnuenciaOptIn(FINANCIADOR, FILIAL, CODIGO, DATA_ANUENCIA, PARAMETROS),
                new AnuenciaOptIn(OUTRO_FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA, PARAMETROS),
                new AnuenciaOptIn(DOCUMENTO_FINANCIADOR_DIVERGENTE, SACADOR, CODIGO, DATA_ANUENCIA, PARAMETROS),
                new AnuenciaOptIn(FINANCIADOR, SACADOR, "OUTRO-CODIGO", DATA_ANUENCIA, PARAMETROS),
                new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA.minusDays(1), PARAMETROS),
                new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA,
                        new ParametrosOptIn(AGENDA_HISTORICA, INICIO_VIGENCIA, FIM_VIGENCIA)),
                new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA,
                        new ParametrosOptIn(AGENDA_ATIVA, INICIO_VIGENCIA, FIM_VIGENCIA.minusSeconds(1))));
    }

    @ParameterizedTest
    @MethodSource("financiadoresDivergentes")
    void identidadeRecebidaNoInformeNaoSubstituiFinanciadorAutenticado(Financiador autenticado) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, autenticado, INFORME, Optional.of(ANUENCIA), INFORMADO, LIMITE_MANIFESTACAO))
                .withMessage("Financiador incompatível com o Opt-in");
    }

    static Stream<Financiador> financiadoresDivergentes() {
        return Stream.of(OUTRO_FINANCIADOR, DOCUMENTO_FINANCIADOR_DIVERGENTE);
    }

    @Test
    void rejeitaAgendaHistoricaMesmoComAnuenciaCorrespondente() {
        var parametros = new ParametrosOptIn(AGENDA_HISTORICA, INICIO_VIGENCIA, FIM_VIGENCIA);
        var dados = new DadosOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA, parametros);
        var anuencia = new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, DATA_ANUENCIA, parametros);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, dados, Optional.of(anuencia), INFORMADO, LIMITE_MANIFESTACAO))
                .withMessage("O domínio local admite somente Agenda ativa");
    }

    @Test
    void rejeitaAnuenciaPosteriorAoInforme() {
        var data = LocalDate.parse("2030-01-11");
        var dados = new DadosOptIn(FINANCIADOR, SACADOR, CODIGO, data, PARAMETROS);
        var anuencia = new AnuenciaOptIn(FINANCIADOR, SACADOR, CODIGO, data, PARAMETROS);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, dados, Optional.of(anuencia), INFORMADO, LIMITE_MANIFESTACAO))
                .withMessage("Anuência posterior ao informe");
    }

    @Test
    void exigeJanelaDeManifestacaoPosteriorAoInforme() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, INFORME, Optional.of(ANUENCIA), INFORMADO, INFORMADO))
                .withMessage("Limite de manifestação e fim da vigência devem ser posteriores ao informe");
    }

    @Test
    void rejeitaIntervaloDeVigenciaVazioEInformeAposVigencia() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ParametrosOptIn(AGENDA_ATIVA, FIM_VIGENCIA, FIM_VIGENCIA))
                .withMessage("Fim da vigência deve ser posterior ao início");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptIn.informar(ID, FINANCIADOR, INFORME, Optional.of(ANUENCIA),
                        FIM_VIGENCIA, FIM_VIGENCIA.plusSeconds(3600)))
                .withMessage("Limite de manifestação e fim da vigência devem ser posteriores ao informe");
    }

    @Test
    void vinculaIdentificadorOpacoSemDerivarDoUuidOuDoCodigo() {
        var optIn = pendente();

        optIn.vincularIdentificadorExterno("RDE:Opt-in/Ficticio-01");
        optIn.vincularIdentificadorExterno("RDE:Opt-in/Ficticio-01");

        assertThatIllegalStateException().isThrownBy(() -> optIn.vincularIdentificadorExterno("Outro"));
        assertThat(optIn.id()).isEqualTo(ID);
        assertThat(optIn.dados().codigoAutorizacao()).isEqualTo(CODIGO);
        assertThat(optIn.identificadorExterno()).contains("RDE:Opt-in/Ficticio-01");
    }

    @Test
    void aprovaPeloSacadorEAutorizaSomenteAPartirDaEfetivacao() {
        var optIn = pendente();
        optIn.aprovar(SACADOR, MANIFESTADO, EFETIVADO);

        assertThat(optIn.estado()).isEqualTo(APROVADO);
        assertThat(optIn.manifestacao()).contains(new OptIn.Manifestacao(APROVADO, Optional.empty(), MANIFESTADO, EFETIVADO));
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, EFETIVADO.minusNanos(1))).isFalse();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, EFETIVADO)).isTrue();
    }

    @ParameterizedTest
    @MethodSource("sacadoresDivergentes")
    void impedeAprovacaoERecusaPorSacadorDivergente(Sacador ator) {
        var optIn = pendente();

        assertThatIllegalArgumentException().isThrownBy(() -> optIn.aprovar(ator, MANIFESTADO, EFETIVADO))
                .withMessage("Sacador incompatível com o Opt-in");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> optIn.recusar(ator, OptIn.MotivoRecusa.NAO_AUTORIZADO, MANIFESTADO, EFETIVADO))
                .withMessage("Sacador incompatível com o Opt-in");
        assertThat(optIn.estado()).isEqualTo(PENDENTE);
    }

    static Stream<Sacador> sacadoresDivergentes() {
        return Stream.of(FILIAL, new Sacador(SACADOR_ID, FILIAL.cnpj()), new Sacador(OUTRO_ID, SACADOR.cnpj()));
    }

    @Test
    void recusaRegistraMotivoEImpedeAcesso() {
        var optIn = pendente();

        optIn.recusar(SACADOR, OptIn.MotivoRecusa.PARAMETROS_INCORRETOS, MANIFESTADO, EFETIVADO);

        assertThat(optIn.estado()).isEqualTo(RECUSADO);
        assertThat(optIn.manifestacao()).contains(new OptIn.Manifestacao(RECUSADO,
                Optional.of(OptIn.MotivoRecusa.PARAMETROS_INCORRETOS), MANIFESTADO, EFETIVADO));
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, EFETIVADO)).isFalse();
        assertThatIllegalStateException().isThrownBy(() -> optIn.aprovar(SACADOR, MANIFESTADO, EFETIVADO));
    }

    @Test
    void exigeMotivoParaRecusa() {
        var optIn = pendente();

        assertThatNullPointerException().isThrownBy(() -> optIn.recusar(SACADOR, null, MANIFESTADO, EFETIVADO))
                .withMessage("Motivo de recusa obrigatório");
        assertThat(optIn.estado()).isEqualTo(PENDENTE);
    }

    @ParameterizedTest
    @MethodSource("manifestacoesAdmitidas")
    void aceitaManifestacaoNosLimitesInternosMesmoSeEfetivadaAposAJanela(Instant manifestadaEm, Instant efetivadaEm) {
        var optIn = pendente();

        optIn.aprovar(SACADOR, manifestadaEm, efetivadaEm);

        assertThat(optIn.manifestacao()).contains(new OptIn.Manifestacao(APROVADO, Optional.empty(), manifestadaEm, efetivadaEm));
    }

    static Stream<Arguments> manifestacoesAdmitidas() {
        return Stream.of(arguments(INFORMADO, INFORMADO),
                arguments(LIMITE_MANIFESTACAO.minusNanos(1), LIMITE_MANIFESTACAO.plusSeconds(60)));
    }

    @ParameterizedTest
    @MethodSource("manifestacoesInvalidas")
    void rejeitaCronologiaInvalidaSemEfetivarDecisao(Instant manifestadaEm, Instant efetivadaEm, String motivo) {
        var optIn = pendente();

        assertThatIllegalArgumentException().isThrownBy(() -> optIn.aprovar(SACADOR, manifestadaEm, efetivadaEm))
                .withMessage(motivo);
        assertThat(optIn.estado()).isEqualTo(PENDENTE);
    }

    static Stream<Arguments> manifestacoesInvalidas() {
        return Stream.of(
                arguments(INFORMADO.minusNanos(1), EFETIVADO, "Manifestação fora da janela autorizada"),
                arguments(LIMITE_MANIFESTACAO, LIMITE_MANIFESTACAO, "Manifestação fora da janela autorizada"),
                arguments(MANIFESTADO, MANIFESTADO.minusNanos(1), "Instante de efetivação da decisão inválido"),
                arguments(MANIFESTADO, FIM_VIGENCIA, "Instante de efetivação da decisão inválido"));
    }

    @Test
    void avaliaInicioInclusivoEFimExclusivoDaVigenciaSemMudarEstado() {
        var optIn = pendente();
        optIn.aprovar(SACADOR, MANIFESTADO, MANIFESTADO);

        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, INICIO_VIGENCIA.minusNanos(1))).isFalse();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, INICIO_VIGENCIA)).isTrue();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, FIM_VIGENCIA.minusNanos(1))).isTrue();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, FIM_VIGENCIA)).isFalse();
        assertThat(optIn.estado()).isEqualTo(APROVADO);
    }

    @Test
    void exigeBeneficiarioSacadorCompletoEAbrangenciaAutorizadaNaConsulta() {
        var optIn = aprovado();

        assertThat(optIn.autoriza(OUTRO_FINANCIADOR, SACADOR, AGENDA_ATIVA, EFETIVADO)).isFalse();
        assertThat(optIn.autoriza(DOCUMENTO_FINANCIADOR_DIVERGENTE, SACADOR, AGENDA_ATIVA, EFETIVADO)).isFalse();
        assertThat(optIn.autoriza(FINANCIADOR, FILIAL, AGENDA_ATIVA, EFETIVADO)).isFalse();
        assertThat(optIn.autoriza(FINANCIADOR, new Sacador(SACADOR_ID, FILIAL.cnpj()), AGENDA_ATIVA, EFETIVADO)).isFalse();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_HISTORICA, EFETIVADO)).isFalse();
    }

    @Test
    void financiadorBeneficiarioCancelaSemEvidenciaDeImpedimentoECortaNaEfetivacao() {
        var optIn = aprovado();

        assertThatIllegalArgumentException().isThrownBy(() -> optIn.cancelarPeloFinanciador(OUTRO_FINANCIADOR, CANCELADO_EM));
        optIn.cancelarPeloFinanciador(FINANCIADOR, CANCELADO_EM);

        assertThat(optIn.estado()).isEqualTo(CANCELADO);
        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.FINANCIADOR, CANCELADO_EM));
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, CANCELADO_EM.minusNanos(1))).isTrue();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, CANCELADO_EM)).isFalse();
    }

    @Test
    void sacadorCorrespondenteCancelaComAusenciaComprovadaDeImpedimento() {
        var optIn = aprovado();
        var evidencia = new ImpedimentoOptOut(FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM, AUSENCIA_COMPROVADA);

        assertThatIllegalArgumentException().isThrownBy(() -> optIn.cancelarPeloSacador(FILIAL, Optional.of(evidencia), CANCELADO_EM));
        optIn.cancelarPeloSacador(SACADOR, Optional.of(evidencia), CANCELADO_EM);

        assertThat(optIn.estado()).isEqualTo(CANCELADO);
        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.SACADOR, CANCELADO_EM));
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, CANCELADO_EM)).isFalse();
    }

    @ParameterizedTest
    @MethodSource("evidenciasInsuficientes")
    void sacadorNaoCancelaSemEvidenciaDeAusenciaAplicavel(Optional<ImpedimentoOptOut> evidencia) {
        var optIn = aprovado();

        assertThatIllegalStateException().isThrownBy(() -> optIn.cancelarPeloSacador(SACADOR, evidencia, CANCELADO_EM))
                .withMessage("Cancelamento pelo Sacador exige ausência de impedimento comprovada");
        assertThat(optIn.cancelamento()).isEmpty();
        assertThat(optIn.autoriza(FINANCIADOR, SACADOR, AGENDA_ATIVA, CANCELADO_EM)).isTrue();
    }

    static Stream<Optional<ImpedimentoOptOut>> evidenciasInsuficientes() {
        return Stream.of(Optional.empty(),
                evidencia(FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM, IMPEDIMENTO_COMPROVADO),
                evidencia(FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM, INDETERMINADA),
                evidencia(OUTRO_FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM, AUSENCIA_COMPROVADA),
                evidencia(DOCUMENTO_FINANCIADOR_DIVERGENTE, RAIZ_SACADOR, CANCELADO_EM, AUSENCIA_COMPROVADA),
                evidencia(FINANCIADOR, "11222333", CANCELADO_EM, AUSENCIA_COMPROVADA),
                evidencia(FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM.minusNanos(1), AUSENCIA_COMPROVADA),
                evidencia(FINANCIADOR, RAIZ_SACADOR, CANCELADO_EM.plusNanos(1), AUSENCIA_COMPROVADA));
    }

    @Test
    void impedimentoOriginadoEmOutraFilialAfetaARaizSemImpedirComandoDoFinanciador() {
        var optIn = aprovado();
        var raizApuradaNaFilial = FILIAL.cnpj().valor().substring(0, 8);

        assertThat(raizApuradaNaFilial).isEqualTo(RAIZ_SACADOR);
        assertThatIllegalStateException().isThrownBy(() -> optIn.cancelarPeloSacador(SACADOR,
                evidencia(FINANCIADOR, raizApuradaNaFilial, CANCELADO_EM, IMPEDIMENTO_COMPROVADO), CANCELADO_EM));
        optIn.cancelarPeloFinanciador(FINANCIADOR, CANCELADO_EM);

        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.FINANCIADOR, CANCELADO_EM));
    }

    @Test
    void impedeCancelamentoRetroativoEReaberturaAposCancelamento() {
        var optIn = aprovado();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> optIn.cancelarPeloFinanciador(FINANCIADOR, EFETIVADO.minusNanos(1)));
        optIn.cancelarPeloFinanciador(FINANCIADOR, CANCELADO_EM);
        assertThatIllegalStateException().isThrownBy(() -> optIn.aprovar(SACADOR, MANIFESTADO, EFETIVADO));
        assertThatIllegalStateException()
                .isThrownBy(() -> optIn.cancelarPeloFinanciador(FINANCIADOR, CANCELADO_EM.plusSeconds(1)));
        assertThat(optIn.cancelamento()).contains(new OptIn.Cancelamento(OptIn.AutorCancelamento.FINANCIADOR, CANCELADO_EM));
    }

    private static Optional<ImpedimentoOptOut> evidencia(Financiador financiador, String raiz, Instant referenciaEm,
            Situacao situacao) {
        return Optional.of(new ImpedimentoOptOut(financiador, raiz, referenciaEm, situacao));
    }

    private static OptIn pendente() {
        return OptIn.informar(ID, FINANCIADOR, INFORME, Optional.of(ANUENCIA), INFORMADO, LIMITE_MANIFESTACAO);
    }

    private static OptIn aprovado() {
        var optIn = pendente();
        optIn.aprovar(SACADOR, MANIFESTADO, EFETIVADO);
        return optIn;
    }
}
