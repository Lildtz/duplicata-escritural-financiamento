package br.com.duplicataescritural.signataria.registro.agenda.dominio;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;

public record ProcessamentoAgenda(UUID id, Referencias referencias, UUID optInId, Financiador financiador,
        Sacador sacador, ParametrosAgenda parametros, Instant recebidoEm, Estado estado, int tentativas,
        Instant proximaTentativaEm, UUID reservaToken, Instant reservadoEm, Instant reservaExpiraEm,
        Instant tentativaIniciadaEm, Instant referenciaRecebiveisEm, Instant materializadaEm,
        Instant autorizacaoDecididaEm, Instant finalizadoEm, String diagnostico) {

    public enum Estado { PENDENTE, EM_EXECUCAO, CONCLUIDO, REJEITADO, FALHA_DEFINITIVA }

    public record Referencias(String processamento, String agenda, String carteira) {
        private static final Pattern FORMATO = Pattern.compile("[A-Za-z0-9_-]{20}");

        public Referencias {
            validar(processamento);
            validar(agenda);
            validar(carteira);
        }

        private static void validar(String referencia) {
            if (referencia == null || !FORMATO.matcher(referencia).matches()) {
                throw new IllegalArgumentException("Referência pública da Agenda inválida");
            }
        }
    }
}
