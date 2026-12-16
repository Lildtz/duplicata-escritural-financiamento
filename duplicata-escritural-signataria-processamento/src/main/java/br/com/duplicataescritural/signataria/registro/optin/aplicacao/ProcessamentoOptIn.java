package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.util.UUID;

import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Financiador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.DadosOptIn.Sacador;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn.MotivoRecusa;

public record ProcessamentoOptIn(UUID id, Tipo tipo, UUID optInPrevistoId, DadosOptIn informe, Alteracao alteracao, Instant recebidoEm,
        Estado estado, int tentativas, Instant reservadoEm, Instant reservaExpiraEm, Instant proximaTentativaEm,
        Instant concluidoEm, UUID optInCriadoId, Instant efetivadoEm, FonteImpedimentoOptOut.Evidencia evidencia,
        Diagnostico diagnostico) {

    public enum Papel { FINANCIADOR, SACADOR }

    public enum Tipo {
        INFORME_OPT_IN(Papel.FINANCIADOR),
        CONFIRMACAO(Papel.SACADOR),
        RECUSA(Papel.SACADOR),
        OPT_OUT_SACADOR(Papel.SACADOR),
        OPT_OUT_FINANCIADOR(Papel.FINANCIADOR);

        private final Papel papel;

        Tipo(Papel papel) { this.papel = papel; }
        public Papel papel() { return papel; }
    }

    // O papel do tipo indica qual identidade foi autenticada. A outra é a parte do Opt-in.
    public record Alteracao(UUID optInAlvoId, Financiador financiador, Sacador sacador, MotivoRecusa motivoRecusa) { }
    public enum Estado { PENDENTE, EM_EXECUCAO, CONCLUIDO, REJEITADO, FALHA_DEFINITIVA }

    public enum Diagnostico {
        ANUENCIA_AUSENTE, ANUENCIA_INCOMPATIVEL, SACADOR_INCOMPATIVEL, PARAMETROS_INVALIDOS,
        VIGENCIA_ENCERRADA, JANELA_MANIFESTACAO_ENCERRADA,
        PARTES_INCOMPATIVEIS, ESTADO_INCOMPATIVEL, EFETIVACAO_INVALIDA,
        IMPEDIMENTO_AUSENTE, IMPEDIMENTO_INCOMPATIVEL, IMPEDIMENTO_COMPROVADO, IMPEDIMENTO_INDETERMINADO,
        CONFLITO_CONCORRENTE,
        FALHA_TRANSITORIA, RESERVA_EXPIRADA, ERRO_TECNICO, TENTATIVAS_ESGOTADAS
    }

    public record Reserva(UUID processamentoId, int tentativa) { }

    public boolean reservaValida(Reserva reserva, Instant agora) {
        return estado == Estado.EM_EXECUCAO && id.equals(reserva.processamentoId()) && tentativas == reserva.tentativa()
                && !agora.isBefore(reservadoEm) && agora.isBefore(reservaExpiraEm);
    }
}
