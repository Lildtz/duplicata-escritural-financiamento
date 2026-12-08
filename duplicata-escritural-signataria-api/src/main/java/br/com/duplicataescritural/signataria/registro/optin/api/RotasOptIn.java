package br.com.duplicataescritural.signataria.registro.optin.api;

public final class RotasOptIn {
    public static final String INFORME = "/opt/v2/opt-in/sacador";
    public static final String LISTA = "/opt/v1/opt-in/consulta/{numeroDocumento}";
    public static final String DETALHE = "/opt/v1/opt-in/sacador/{idOptIn}";
    public static final String ACEITE = "/sacador/v1/sacador/opt-in/{idOptIn}/aceite";
    public static final String OPT_OUT_SACADOR = "/sacador/v1/sacador/opt-in/{idOptIn}/opt-out";
    public static final String OPT_OUT_FINANCIADOR = "/opt/v1/financiador/opt-in/{idOptIn}/opt-out";
    public static final String PROCESSAMENTOS = "/solicitacao/v1/processamentos";

    private RotasOptIn() { }
}
