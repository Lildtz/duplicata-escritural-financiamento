CREATE TABLE escrituradora.outbox_escrituracao (
    processamento_id UUID PRIMARY KEY REFERENCES escrituradora.processamento_escrituracao(id),
    criado_em TIMESTAMPTZ(6) NOT NULL,
    reserva UUID,
    reserva_expira_em TIMESTAMPTZ(6),
    publicado_em TIMESTAMPTZ(6),
    CHECK ((reserva IS NULL) = (reserva_expira_em IS NULL)),
    CHECK (publicado_em IS NULL OR reserva IS NULL)
);

CREATE INDEX idx_outbox_escrituracao_pendente
    ON escrituradora.outbox_escrituracao (criado_em, processamento_id)
    WHERE publicado_em IS NULL;

CREATE INDEX idx_outbox_escrituracao_publicada
    ON escrituradora.outbox_escrituracao (publicado_em, processamento_id)
    WHERE publicado_em IS NOT NULL;
