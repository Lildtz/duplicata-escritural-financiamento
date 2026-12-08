package br.com.duplicataescritural.signataria.registro.optin.api;

import java.time.Instant;

import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Diagnostico;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Estado;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ProcessamentoOptIn.Tipo;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.ServicoConsultaOptIn.ProcessamentoConsultado;
import br.com.duplicataescritural.signataria.registro.optin.api.ContratoOptIn.MotivoResultado;
import br.com.duplicataescritural.signataria.registro.optin.api.ContratoOptIn.TipoResultado;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class MapeamentoOptInTests {
    @ParameterizedTest
    @CsvSource({
        "ANUENCIA_AUSENTE, ANUENCIA_NAO_VALIDADA",
        "ANUENCIA_INCOMPATIVEL, ANUENCIA_NAO_VALIDADA",
        "SACADOR_INCOMPATIVEL, PARTICIPANTE_INDISPONIVEL",
        "PARTES_INCOMPATIVEIS, PARTICIPANTE_INDISPONIVEL",
        "PARAMETROS_INVALIDOS, DADOS_NAO_VALIDOS",
        "ESTADO_INCOMPATIVEL, OPERACAO_NAO_PERMITIDA",
        "EFETIVACAO_INVALIDA, OPERACAO_NAO_PERMITIDA",
        "JANELA_MANIFESTACAO_ENCERRADA, PRAZO_DE_MANIFESTACAO_ENCERRADO",
        "VIGENCIA_ENCERRADA, VIGENCIA_ENCERRADA",
        "IMPEDIMENTO_AUSENTE, CANCELAMENTO_NAO_PERMITIDO",
        "IMPEDIMENTO_INCOMPATIVEL, CANCELAMENTO_NAO_PERMITIDO",
        "IMPEDIMENTO_COMPROVADO, CANCELAMENTO_NAO_PERMITIDO",
        "IMPEDIMENTO_INDETERMINADO, CANCELAMENTO_NAO_PERMITIDO"})
    void traduzDiagnosticoDeNegocio(Diagnostico interno, MotivoResultado esperado) {
        var valor = MapeamentoOptIn.acompanhamento(processo(Estado.REJEITADO, interno, Instant.EPOCH), null).data().getFirst();
        assertThat(valor.status()).isEqualTo("2");
        assertThat(valor.resultado()).isEqualTo(new ContratoOptIn.Resultado(TipoResultado.REJEICAO_NEGOCIO, esperado));
    }

    @ParameterizedTest
    @EnumSource(names = {"CONFLITO_CONCORRENTE", "FALHA_TRANSITORIA", "RESERVA_EXPIRADA", "ERRO_TECNICO", "TENTATIVAS_ESGOTADAS"})
    void distingueRetentativaDeFalhaTerminalSemExporDiagnostico(Diagnostico interno) {
        var pendente = MapeamentoOptIn.acompanhamento(processo(Estado.PENDENTE, interno, null), null).data().getFirst();
        assertThat(pendente.status()).isEqualTo("1");
        assertThat(pendente.resultado()).isNull();
        var erro = MapeamentoOptIn.acompanhamento(processo(Estado.FALHA_DEFINITIVA, interno, Instant.EPOCH), null).data().getFirst();
        assertThat(erro.status()).isEqualTo("2");
        assertThat(erro.resultado()).isEqualTo(new ContratoOptIn.Resultado(TipoResultado.FALHA_TECNICA,
                MotivoResultado.PROCESSAMENTO_INDISPONIVEL));
    }

    private static ProcessamentoConsultado processo(Estado estado, Diagnostico diagnostico, Instant conclusao) {
        return new ProcessamentoConsultado("q7K2fN4mX6DdA9sY3wQp", Tipo.INFORME_OPT_IN,
                estado, diagnostico, Instant.EPOCH, conclusao, null);
    }
}
