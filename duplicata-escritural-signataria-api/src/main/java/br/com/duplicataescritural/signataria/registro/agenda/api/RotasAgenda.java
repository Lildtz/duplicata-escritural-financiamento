package br.com.duplicataescritural.signataria.registro.agenda.api;

public final class RotasAgenda {
    public static final String AGENDAS = "/agnd/v1/agenda";
    public static final String ACOMPANHAMENTO = AGENDAS + "/processamento/{idProcessamento}";
    public static final String DETALHE = AGENDAS + "/{idAgenda}";
    public static final String CARTEIRA = DETALHE + "/carteira/{idCarteira}";
    public static final String DUPLICATAS_CARTEIRA = CARTEIRA + "/duplicatas";

    private RotasAgenda() { }
}
