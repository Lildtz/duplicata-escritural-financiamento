package br.com.duplicataescritural.signataria.registro.agenda.api;

public final class RotasAgenda {
    public static final String AGENDAS = "/agnd/v1/agenda";
    public static final String ACOMPANHAMENTO = AGENDAS + "/processamento/{idProcessamento}";
    public static final String DETALHE = AGENDAS + "/{idAgenda}";

    private RotasAgenda() { }
}
