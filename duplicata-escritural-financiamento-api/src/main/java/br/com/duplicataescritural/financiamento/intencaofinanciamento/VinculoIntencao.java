package br.com.duplicataescritural.financiamento.intencaofinanciamento;

import java.util.Locale;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.GatewayRde.Recibo;
import br.com.duplicataescritural.financiamento.intencaofinanciamento.ServicoRegistroIntencao.Operador;

record VinculoIntencao(String emissor, String sujeito, String referenciaAgenda, String cnpjFinanciador,
        String cnpjSacador, String idProcessamento) {
    VinculoIntencao {
        new Operador(emissor, sujeito);
        if (!referenciaValida(referenciaAgenda) || !cnpjValido(cnpjFinanciador) || !cnpjValido(cnpjSacador)
                || idProcessamento == null || !idProcessamento.matches("[A-Za-z0-9_-]{20}")) {
            throw new IllegalArgumentException("Vínculo de intenção inválido");
        }
        cnpjFinanciador = cnpjFinanciador.toUpperCase(Locale.ROOT);
        cnpjSacador = cnpjSacador.toUpperCase(Locale.ROOT);
    }

    static boolean referenciaValida(String referencia) {
        return referencia != null && referencia.matches("[A-Za-z0-9_-]{1,64}");
    }

    private static boolean cnpjValido(String cnpj) {
        return cnpj != null && cnpj.matches("[A-Za-z0-9]{12}[0-9]{2}");
    }

    Operador operador() {
        return new Operador(emissor, sujeito);
    }

    Recibo recibo() {
        return new Recibo(idProcessamento);
    }
}
