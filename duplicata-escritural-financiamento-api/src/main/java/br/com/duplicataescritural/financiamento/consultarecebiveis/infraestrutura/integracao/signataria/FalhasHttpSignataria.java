package br.com.duplicataescritural.financiamento.consultarecebiveis.infraestrutura.integracao.signataria;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo;

import static br.com.duplicataescritural.financiamento.consultarecebiveis.dominio.FalhaRegistradora.Motivo.*;

final class FalhasHttpSignataria {
    private FalhasHttpSignataria() { }

    static Motivo transporte(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof HttpTimeoutException || causa instanceof SocketTimeoutException) {
                return TIMEOUT;
            }
        }
        return INDISPONIVEL;
    }

    static Motivo status(int status) {
        return switch (status) {
            case 401 -> AUTENTICACAO_REJEITADA;
            case 403 -> ACESSO_NEGADO;
            case 404 -> RECURSO_NAO_ENCONTRADO;
            case 400, 422 -> PARAMETROS_INVALIDOS;
            case 409 -> CONFLITO;
            default -> status >= 500 && status <= 599 ? ERRO_REMOTO : RESPOSTA_INCOMPATIVEL;
        };
    }
}
