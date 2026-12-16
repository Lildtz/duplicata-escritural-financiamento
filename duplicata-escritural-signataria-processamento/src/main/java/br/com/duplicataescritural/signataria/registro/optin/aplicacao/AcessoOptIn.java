package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

public final class AcessoOptIn extends IllegalArgumentException {
    public enum Motivo { NEGADO, NAO_ENCONTRADO }

    private final Motivo motivo;

    public AcessoOptIn(Motivo motivo) {
        super(motivo == Motivo.NEGADO ? "Acesso não permitido" : "Opt-in indisponível para o solicitante");
        this.motivo = motivo;
    }

    public Motivo motivo() { return motivo; }
}
