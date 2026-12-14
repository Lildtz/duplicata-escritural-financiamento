package br.com.duplicataescritural.financiamento.consultarecebiveis.dominio;

public class FalhaRegistradora extends RuntimeException {
    public enum Motivo {
        AUTENTICACAO_REJEITADA, ACESSO_NEGADO, RECURSO_NAO_ENCONTRADO, PARAMETROS_INVALIDOS,
        CONFLITO, TIMEOUT, INDISPONIVEL, ERRO_REMOTO, RESPOSTA_INCOMPATIVEL
    }

    private final Motivo motivo;
    private final boolean resultadoIndeterminado;

    public FalhaRegistradora(Motivo motivo) {
        this(motivo, false);
    }

    public FalhaRegistradora(Motivo motivo, boolean resultadoIndeterminado) {
        // Não preserva corpo, URL, cabeçalhos ou causas HTTP que possam conter dados sensíveis.
        super("Falha na integração com a Registradora: " + motivo);
        this.motivo = motivo;
        this.resultadoIndeterminado = resultadoIndeterminado;
    }

    public Motivo motivo() { return motivo; }
    public boolean resultadoIndeterminado() { return resultadoIndeterminado; }
}
