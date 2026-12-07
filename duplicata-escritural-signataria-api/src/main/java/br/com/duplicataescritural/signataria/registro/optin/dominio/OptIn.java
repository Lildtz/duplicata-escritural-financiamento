package br.com.duplicataescritural.signataria.registro.optin.dominio;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.ParametrosOptIn.Abrangencia;

public final class OptIn {

    public enum Estado { PENDENTE, APROVADO, RECUSADO, CANCELADO }
    public enum MotivoRecusa { NAO_AUTORIZADO, PARAMETROS_INCORRETOS }
    public enum AutorCancelamento { SACADOR, FINANCIADOR }

    private final UUID id;
    private final DadosOptIn dados;
    private final AnuenciaOptIn anuencia;
    private final Instant informadoEm;
    private final Instant limiteManifestacao;

    private String identificadorExterno;
    private Manifestacao manifestacao;
    private Cancelamento cancelamento;

    private OptIn(UUID id, DadosOptIn dados, AnuenciaOptIn anuencia, Instant informadoEm, Instant limiteManifestacao) {
        this.id = Objects.requireNonNull(id, "Identidade interna do Opt-in obrigatória");
        this.dados = Objects.requireNonNull(dados, "Dados do informe obrigatórios");
        this.anuencia = Objects.requireNonNull(anuencia, "Evidência de anuência obrigatória");
        this.informadoEm = Objects.requireNonNull(informadoEm, "Instante do informe obrigatório");
        this.limiteManifestacao = Objects.requireNonNull(limiteManifestacao, "Limite de manifestação obrigatório");
        if (!anuencia.correspondeA(dados)) {
            throw new IllegalArgumentException("Evidência de anuência incompatível com o informe");
        }
        if (dados.parametros().abrangencia() != Abrangencia.AGENDA_ATIVA) {
            throw new IllegalArgumentException("O domínio local admite somente Agenda ativa");
        }
        if (dados.dataAutorizacao().isAfter(informadoEm.atOffset(ZoneOffset.UTC).toLocalDate())) {
            throw new IllegalArgumentException("Anuência posterior ao informe");
        }
        if (!limiteManifestacao.isAfter(informadoEm) || !dados.parametros().fimVigencia().isAfter(informadoEm)) {
            throw new IllegalArgumentException("Limite de manifestação e fim da vigência devem ser posteriores ao informe");
        }
    }

    public static OptIn informar(UUID id, Financiador financiadorAutenticado, DadosOptIn dados,
            Optional<AnuenciaOptIn> evidencia, Instant informadoEm, Instant limiteManifestacao) {
        Objects.requireNonNull(dados, "Dados do informe obrigatórios");
        exigirFinanciador(financiadorAutenticado, dados.financiador());
        var anuencia = evidencia.orElseThrow(() -> new IllegalArgumentException("Evidência de anuência obrigatória"));
        return new OptIn(id, dados, anuencia, informadoEm, limiteManifestacao);
    }

    public static OptIn reconstituir(UUID id, DadosOptIn dados, AnuenciaOptIn anuencia,
            Instant informadoEm, Instant limiteManifestacao, Optional<String> identificadorExterno,
            Optional<Manifestacao> manifestacao, Optional<Cancelamento> cancelamento) {
        var optIn = new OptIn(id, dados, anuencia, informadoEm, limiteManifestacao);
        optIn.identificadorExterno = identificadorExterno.map(OptIn::validarIdentificadorExterno).orElse(null);
        manifestacao.ifPresent(fato -> {
            optIn.validarCronologiaManifestacao(fato);
            optIn.manifestacao = fato;
        });
        cancelamento.ifPresent(fato -> {
            optIn.validarCancelamento(fato.efetivadoEm());
            optIn.cancelamento = fato;
        });
        return optIn;
    }

    public void vincularIdentificadorExterno(String identificador) {
        validarIdentificadorExterno(identificador);
        if (identificadorExterno != null && !identificadorExterno.equals(identificador)) {
            throw new IllegalStateException("Identificador externo do Opt-in já vinculado");
        }
        identificadorExterno = identificador;
    }

    private static String validarIdentificadorExterno(String identificador) {
        if (identificador == null || identificador.isBlank()) {
            throw new IllegalArgumentException("Identificador externo obrigatório");
        }
        return identificador;
    }

    public void aprovar(Sacador sacadorAutenticado, Instant manifestadaEm, Instant efetivadaEm) {
        decidir(sacadorAutenticado, Estado.APROVADO, Optional.empty(), manifestadaEm, efetivadaEm);
    }

    public void recusar(Sacador sacadorAutenticado, MotivoRecusa motivo, Instant manifestadaEm, Instant efetivadaEm) {
        decidir(sacadorAutenticado, Estado.RECUSADO, Optional.of(Objects.requireNonNull(motivo, "Motivo de recusa obrigatório")),
                manifestadaEm, efetivadaEm);
    }

    private void decidir(Sacador sacadorAutenticado, Estado resultado, Optional<MotivoRecusa> motivo,
            Instant manifestadaEm, Instant efetivadaEm) {
        exigirSacador(sacadorAutenticado);
        if (estado() != Estado.PENDENTE) {
            throw new IllegalStateException("Decisão exige Opt-in pendente");
        }
        var fato = new Manifestacao(resultado, motivo, manifestadaEm, efetivadaEm);
        validarCronologiaManifestacao(fato);
        manifestacao = fato;
    }

    private void validarCronologiaManifestacao(Manifestacao fato) {
        if (fato.manifestadaEm().isBefore(informadoEm) || !fato.manifestadaEm().isBefore(limiteManifestacao)) {
            throw new IllegalArgumentException("Manifestação fora da janela autorizada");
        }
        if (fato.efetivadaEm().isBefore(fato.manifestadaEm()) || !fato.efetivadaEm().isBefore(dados.parametros().fimVigencia())) {
            throw new IllegalArgumentException("Instante de efetivação da decisão inválido");
        }
    }

    public void cancelarPeloSacador(Sacador sacadorAutenticado, Optional<ImpedimentoOptOut> evidencia, Instant efetivadoEm) {
        exigirSacador(sacadorAutenticado);
        validarCancelamento(efetivadoEm);
        if (evidencia.isEmpty()
                || !evidencia.orElseThrow().comprovaAusenciaPara(dados.financiador(), dados.sacador(), efetivadoEm)) {
            throw new IllegalStateException("Cancelamento pelo Sacador exige ausência de impedimento comprovada");
        }
        cancelamento = new Cancelamento(AutorCancelamento.SACADOR, efetivadoEm);
    }

    public void cancelarPeloFinanciador(Financiador financiadorAutenticado, Instant efetivadoEm) {
        exigirFinanciador(financiadorAutenticado, dados.financiador());
        validarCancelamento(efetivadoEm);
        cancelamento = new Cancelamento(AutorCancelamento.FINANCIADOR, efetivadoEm);
    }

    private void validarCancelamento(Instant efetivadoEm) {
        Objects.requireNonNull(efetivadoEm, "Instante de efetivação do cancelamento obrigatório");
        if (estado() != Estado.APROVADO) {
            throw new IllegalStateException("Cancelamento exige Opt-in aprovado");
        }
        if (efetivadoEm.isBefore(manifestacao.efetivadaEm()) || !efetivadoEm.isBefore(dados.parametros().fimVigencia())) {
            throw new IllegalArgumentException("Instante de efetivação do cancelamento inválido");
        }
    }

    public boolean autoriza(Financiador financiadorAutenticado, Sacador sacador, Abrangencia abrangencia, Instant consultadaEm) {
        Objects.requireNonNull(consultadaEm, "Instante da consulta obrigatório");
        return dados.financiador().equals(financiadorAutenticado)
                && dados.sacador().equals(sacador)
                && dados.parametros().abrangencia() == abrangencia
                && dados.parametros().vigenteEm(consultadaEm)
                && manifestacao != null && manifestacao.resultado() == Estado.APROVADO
                && !consultadaEm.isBefore(manifestacao.efetivadaEm())
                && (cancelamento == null || consultadaEm.isBefore(cancelamento.efetivadoEm()));
    }

    private void exigirSacador(Sacador sacadorAutenticado) {
        if (!dados.sacador().equals(sacadorAutenticado)) {
            throw new IllegalArgumentException("Sacador incompatível com o Opt-in");
        }
    }

    private static void exigirFinanciador(Financiador financiadorAutenticado, Financiador beneficiario) {
        if (!beneficiario.equals(financiadorAutenticado)) {
            throw new IllegalArgumentException("Financiador incompatível com o Opt-in");
        }
    }

    public Estado estado() {
        if (cancelamento != null) {
            return Estado.CANCELADO;
        }
        return manifestacao == null ? Estado.PENDENTE : manifestacao.resultado();
    }

    public UUID id() { return id; }
    public DadosOptIn dados() { return dados; }
    public AnuenciaOptIn anuencia() { return anuencia; }
    public Instant informadoEm() { return informadoEm; }
    public Instant limiteManifestacao() { return limiteManifestacao; }
    public Optional<String> identificadorExterno() { return Optional.ofNullable(identificadorExterno); }
    public Optional<Manifestacao> manifestacao() { return Optional.ofNullable(manifestacao); }
    public Optional<Cancelamento> cancelamento() { return Optional.ofNullable(cancelamento); }

    public record Manifestacao(Estado resultado, Optional<MotivoRecusa> motivo, Instant manifestadaEm, Instant efetivadaEm) {
        public Manifestacao {
            Objects.requireNonNull(motivo, "Motivo da manifestação obrigatório como opção");
            Objects.requireNonNull(manifestadaEm, "Instante da manifestação obrigatório");
            Objects.requireNonNull(efetivadaEm, "Instante de efetivação obrigatório");
            boolean aprovada = resultado == Estado.APROVADO && motivo.isEmpty();
            boolean recusada = resultado == Estado.RECUSADO && motivo.isPresent();
            if (!aprovada && !recusada) {
                throw new IllegalArgumentException("Resultado e motivo da manifestação incompatíveis");
            }
        }
    }

    public record Cancelamento(AutorCancelamento autor, Instant efetivadoEm) {
        public Cancelamento {
            Objects.requireNonNull(autor, "Autor do cancelamento obrigatório");
            Objects.requireNonNull(efetivadoEm, "Instante de efetivação do cancelamento obrigatório");
        }
    }
}
