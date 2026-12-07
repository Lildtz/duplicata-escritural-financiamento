package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.util.UUID;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;

public record ProcessamentoOptIn(UUID id, Tipo tipo, UUID optInPrevistoId, DadosOptIn informe, Instant recebidoEm,
        Estado estado, int tentativas, Instant reservadoEm, Instant reservaExpiraEm, Instant proximaTentativaEm,
        Instant concluidoEm, UUID optInCriadoId, Diagnostico diagnostico) {

    public enum Tipo { INFORME_OPT_IN }
    public enum Estado { PENDENTE, EM_EXECUCAO, CONCLUIDO, REJEITADO, FALHA_DEFINITIVA }

    public enum Diagnostico {
        ANUENCIA_AUSENTE, ANUENCIA_INCOMPATIVEL, SACADOR_INCOMPATIVEL, PARAMETROS_INVALIDOS,
        VIGENCIA_ENCERRADA, JANELA_MANIFESTACAO_ENCERRADA,
        FALHA_TRANSITORIA, RESERVA_EXPIRADA, ERRO_TECNICO, TENTATIVAS_ESGOTADAS
    }

    public record Reserva(UUID processamentoId, int tentativa) { }

    public boolean reservaValida(Reserva reserva, Instant agora) {
        return estado == Estado.EM_EXECUCAO && id.equals(reserva.processamentoId()) && tentativas == reserva.tentativa()
                && !agora.isBefore(reservadoEm) && agora.isBefore(reservaExpiraEm);
    }
}
