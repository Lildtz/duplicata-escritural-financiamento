package br.com.duplicataescritural.signataria.registro.optin.aplicacao;

import java.time.Instant;
import java.util.UUID;

public record ReciboOptIn(UUID processamentoId, String referencia, Instant recebidoEm) { }
