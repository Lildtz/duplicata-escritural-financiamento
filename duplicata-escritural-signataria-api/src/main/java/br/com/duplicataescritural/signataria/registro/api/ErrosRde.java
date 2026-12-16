package br.com.duplicataescritural.signataria.registro.api;

import br.com.duplicataescritural.signataria.PapelOperacional;
import br.com.duplicataescritural.signataria.registro.agenda.api.AgendaController;
import br.com.duplicataescritural.signataria.registro.optin.api.OptInController;
import br.com.duplicataescritural.signataria.registro.optin.api.ProcessamentoRdeController;
import br.com.duplicataescritural.signataria.registro.optin.aplicacao.AcessoOptIn;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {OptInController.class, ProcessamentoRdeController.class, AgendaController.class})
@Conditional(PapelOperacional.ComApi.class)
@Profile("local")
public class ErrosRde {
    @ExceptionHandler(PadroesRde.Rejeicao.class)
    ResponseEntity<Problema> entrada(PadroesRde.Rejeicao falha) {
        return problema(falha.status());
    }

    @ExceptionHandler(AcessoOptIn.class)
    ResponseEntity<Problema> acesso(AcessoOptIn falha) {
        return problema(falha.motivo() == AcessoOptIn.Motivo.NEGADO ? HttpStatus.FORBIDDEN : HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler({TransientDataAccessException.class, RecoverableDataAccessException.class,
            CannotCreateTransactionException.class, TransactionTimedOutException.class})
    ResponseEntity<Problema> indisponivel() {
        return problema(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Problema> inesperado(Exception falha) {
        LoggerFactory.getLogger(ErrosRde.class).atError().addKeyValue("tipoFalha", falha.getClass().getSimpleName())
                .log("Falha inesperada no transporte RDE");
        return problema(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private static ResponseEntity<Problema> problema(HttpStatus status) {
        var titulo = switch (status) {
            case BAD_REQUEST -> "Requisição inválida";
            case FORBIDDEN -> "Acesso não permitido";
            case NOT_FOUND -> "Recurso não encontrado";
            case NOT_ACCEPTABLE -> "Representação não disponível";
            case UNSUPPORTED_MEDIA_TYPE -> "Tipo de mídia não suportado";
            case SERVICE_UNAVAILABLE -> "Serviço indisponível";
            default -> "Erro interno";
        };
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new Problema(status.value(), titulo));
    }

    record Problema(int status, String title) { }
}
