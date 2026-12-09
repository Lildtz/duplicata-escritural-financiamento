package br.com.duplicataescritural.signataria.registro.optin.api;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import br.com.duplicataescritural.signataria.registro.api.PadroesRde;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ReciboOptIn;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.ProcessamentoConsultado;
import br.com.duplicataescritural.signataria.registro.optin.dominio.OptIn;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static br.com.duplicataescritural.signataria.registro.optin.api.ContratoOptIn.*;

final class MapeamentoOptIn {
    static final ZoneId ZONA_VIGENCIA = ZoneId.of("America/Sao_Paulo");

    private MapeamentoOptIn() { }

    static String utc(Instant instante) {
        return instante == null ? null : instante.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    static ResponseEntity<Recibo> recebido(ReciboOptIn recibo) {
        var hora = utc(recibo.recebidoEm());
        return ResponseEntity.accepted().header("Location", RotasOptIn.PROCESSAMENTOS + "?idProcessamento=" + recibo.referencia())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Recibo(new DadosRecibo(recibo.referencia(), hora), new MetaRecibo(hora)));
    }

    static ParametrosConsulta parametros(OptIn optIn, Instant agora) {
        var dados = optIn.dados();
        var vigencia = dados.parametros();
        var inicio = vigencia.inicioVigencia().atZone(ZONA_VIGENCIA).toLocalDate();
        var fim = vigencia.fimVigencia().minus(1, ChronoUnit.MICROS).atZone(ZONA_VIGENCIA).toLocalDate();
        var estado = estado(optIn, agora);
        var descricao = switch (estado) {
            case PENDENTE_APROVACAO -> agora.isBefore(optIn.limiteManifestacao())
                    ? "Pendente de aprovação" : "Janela de manifestação encerrada";
            case APROVADO_SACADOR -> agora.isBefore(vigencia.inicioVigencia())
                    ? "Aprovado, com vigência futura" : "Aprovado pelo Sacador";
            case RECUSADO_SACADOR -> "Recusado pelo Sacador";
            case CANCELADO_SACADOR -> "Cancelado pelo Sacador";
            case CANCELADO_FINANCIADOR -> "Cancelado pelo Financiador";
            case VENCIDO -> "Vigência encerrada";
        };
        return new ParametrosConsulta(dados.dataAutorizacao().toString(), dados.codigoAutorizacao(), estado, descricao, "N",
                new VigenciaConsulta(inicio.toString(), fim.toString()), "ATIVAS", "SEM_RECORRENCIA");
    }

    static String referenciaPublicavel(String referencia) {
        if (referencia == null || !referencia.matches(PadroesRde.OPT_IN)
                || referencia.equals(".") || referencia.equals("..")) {
            throw new IllegalStateException("Referência persistida incompatível com o caminho de Opt-in");
        }
        return referencia;
    }

    private static EstadoOptIn estado(OptIn optIn, Instant agora) {
        return switch (optIn.estado()) {
            case RECUSADO -> EstadoOptIn.RECUSADO_SACADOR;
            case CANCELADO -> optIn.cancelamento().orElseThrow().autor() == OptIn.AutorCancelamento.SACADOR
                    ? EstadoOptIn.CANCELADO_SACADOR : EstadoOptIn.CANCELADO_FINANCIADOR;
            case APROVADO, PENDENTE -> {
                if (!agora.isBefore(optIn.dados().parametros().fimVigencia())) {
                    yield EstadoOptIn.VENCIDO;
                }
                yield optIn.estado() == OptIn.Estado.APROVADO ? EstadoOptIn.APROVADO_SACADOR : EstadoOptIn.PENDENTE_APROVACAO;
            }
        };
    }

    static Acompanhamento acompanhamento(ProcessamentoConsultado processo, String filtro) {
        var status = switch (processo.estado()) {
            case PENDENTE, EM_EXECUCAO -> "1";
            case REJEITADO, FALHA_DEFINITIVA -> "2";
            case CONCLUIDO -> "4";
        };
        if (filtro != null && !filtro.equals(status)) {
            return new Acompanhamento(List.of());
        }
        var tipo = switch (processo.tipo()) {
            case INFORME_OPT_IN -> TipoSolicitacao.OPT_IN;
            case CONFIRMACAO -> TipoSolicitacao.CONFIRMACAO_OPT_IN;
            case RECUSA -> TipoSolicitacao.RECUSA_OPT_IN;
            case OPT_OUT_SACADOR -> TipoSolicitacao.OPT_OUT_SACADOR;
            case OPT_OUT_FINANCIADOR -> TipoSolicitacao.OPT_OUT_FINANCIADOR;
        };
        var resultado = switch (processo.estado()) {
            case PENDENTE, EM_EXECUCAO, CONCLUIDO -> null;
            case REJEITADO -> new Resultado(TipoResultado.REJEICAO_NEGOCIO, motivo(processo));
            case FALHA_DEFINITIVA -> new Resultado(TipoResultado.FALHA_TECNICA, MotivoResultado.PROCESSAMENTO_INDISPONIVEL);
        };
        var optIn = status.equals("4") ? referenciaPublicavel(processo.optInExterno()) : null;
        return new Acompanhamento(List.of(new Processamento(processo.referencia(), tipo, status,
                utc(processo.recebidoEm()), utc(processo.concluidoEm()), optIn, resultado)));
    }

    private static MotivoResultado motivo(ProcessamentoConsultado processo) {
        return switch (processo.diagnostico()) {
            case ANUENCIA_AUSENTE, ANUENCIA_INCOMPATIVEL -> MotivoResultado.ANUENCIA_NAO_VALIDADA;
            case SACADOR_INCOMPATIVEL, PARTES_INCOMPATIVEIS -> MotivoResultado.PARTICIPANTE_INDISPONIVEL;
            case PARAMETROS_INVALIDOS -> MotivoResultado.DADOS_NAO_VALIDOS;
            case ESTADO_INCOMPATIVEL, EFETIVACAO_INVALIDA -> MotivoResultado.OPERACAO_NAO_PERMITIDA;
            case JANELA_MANIFESTACAO_ENCERRADA -> MotivoResultado.PRAZO_DE_MANIFESTACAO_ENCERRADO;
            case VIGENCIA_ENCERRADA -> MotivoResultado.VIGENCIA_ENCERRADA;
            case IMPEDIMENTO_AUSENTE, IMPEDIMENTO_INCOMPATIVEL, IMPEDIMENTO_COMPROVADO, IMPEDIMENTO_INDETERMINADO ->
                    MotivoResultado.CANCELAMENTO_NAO_PERMITIDO;
            case CONFLITO_CONCORRENTE, FALHA_TRANSITORIA, RESERVA_EXPIRADA, ERRO_TECNICO, TENTATIVAS_ESGOTADAS ->
                    throw new IllegalStateException("Diagnóstico técnico em rejeição de negócio");
        };
    }
}
