CREATE TABLE escrituradora.processamento_agenda (
    id UUID PRIMARY KEY,
    referencia_processamento VARCHAR(20) COLLATE "C" NOT NULL
        DEFAULT translate(left(encode(uuid_send(gen_random_uuid()), 'base64'), 20), '+/', '-_'),
    referencia_agenda VARCHAR(20) COLLATE "C" NOT NULL
        DEFAULT translate(left(encode(uuid_send(gen_random_uuid()), 'base64'), 20), '+/', '-_'),
    referencia_carteira VARCHAR(20) COLLATE "C" NOT NULL
        DEFAULT translate(left(encode(uuid_send(gen_random_uuid()), 'base64'), 20), '+/', '-_'),
    opt_in_id UUID NOT NULL REFERENCES escrituradora.opt_in_rde(id),
    financiador_id UUID NOT NULL,
    financiador_cnpj VARCHAR(14) NOT NULL,
    sacador_id UUID NOT NULL REFERENCES escrituradora.sacador(id),
    sacador_cnpj VARCHAR(14) NOT NULL,
    nome TEXT NOT NULL,
    abrangencia VARCHAR(20) NOT NULL,
    termos_aceitos BOOLEAN NOT NULL,
    vencimento_de DATE,
    vencimento_ate DATE,
    valor_face_de NUMERIC,
    valor_face_ate NUMERIC,
    recebido_em TIMESTAMPTZ NOT NULL,
    estado VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',
    tentativas INTEGER NOT NULL DEFAULT 0,
    proxima_tentativa_em TIMESTAMPTZ,
    reserva_token UUID,
    reservado_em TIMESTAMPTZ,
    reserva_expira_em TIMESTAMPTZ,
    tentativa_iniciada_em TIMESTAMPTZ,
    referencia_recebiveis_em TIMESTAMPTZ,
    materializada_em TIMESTAMPTZ,
    autorizacao_decidida_em TIMESTAMPTZ,
    finalizado_em TIMESTAMPTZ,
    diagnostico TEXT,

    CONSTRAINT uk_agenda_referencia_processamento UNIQUE (referencia_processamento),
    CONSTRAINT uk_agenda_referencia_agenda UNIQUE (referencia_agenda),
    CONSTRAINT uk_agenda_referencia_carteira UNIQUE (referencia_carteira),
    CONSTRAINT ck_agenda_referencias CHECK (
        referencia_processamento ~ '^[A-Za-z0-9_-]{20}$'
        AND referencia_agenda ~ '^[A-Za-z0-9_-]{20}$'
        AND referencia_carteira ~ '^[A-Za-z0-9_-]{20}$'
    ),
    CONSTRAINT ck_agenda_documentos CHECK (
        financiador_cnpj COLLATE "C" ~ '^[A-Z0-9]{12}[0-9]{2}$'
        AND sacador_cnpj COLLATE "C" ~ '^[A-Z0-9]{12}[0-9]{2}$'
    ),
    CONSTRAINT ck_agenda_parametros CHECK (
        nome !~ '^[[:space:]]*$' AND abrangencia = 'AGENDA_ATIVA' AND termos_aceitos
        AND (vencimento_de IS NULL OR vencimento_ate IS NULL OR vencimento_de <= vencimento_ate)
        AND (valor_face_de IS NULL OR
            (valor_face_de BETWEEN 0 AND 999999999999.99 AND valor_face_de = trunc(valor_face_de, 2)))
        AND (valor_face_ate IS NULL OR
            (valor_face_ate BETWEEN 0 AND 999999999999.99 AND valor_face_ate = trunc(valor_face_ate, 2)))
        AND (valor_face_de IS NULL OR valor_face_ate IS NULL OR valor_face_de <= valor_face_ate)
    ),
    CONSTRAINT ck_agenda_estado CHECK (
        estado IN ('PENDENTE', 'EM_EXECUCAO', 'CONCLUIDO', 'REJEITADO', 'FALHA_DEFINITIVA')
        AND tentativas >= 0 AND (estado = 'PENDENTE' OR tentativas > 0)
        AND ((estado = 'PENDENTE') = (proxima_tentativa_em IS NOT NULL))
        AND ((estado IN ('CONCLUIDO', 'REJEITADO', 'FALHA_DEFINITIVA')) = (finalizado_em IS NOT NULL))
        AND (estado <> 'PENDENTE' OR tentativa_iniciada_em IS NULL)
        AND (estado NOT IN ('REJEITADO', 'FALHA_DEFINITIVA') OR diagnostico IS NOT NULL)
        AND (diagnostico IS NULL OR btrim(diagnostico) <> '')
    ),
    CONSTRAINT ck_agenda_reserva CHECK (
        (estado = 'EM_EXECUCAO' AND reserva_token IS NOT NULL AND reservado_em IS NOT NULL
            AND reserva_expira_em IS NOT NULL AND reservado_em >= recebido_em AND reserva_expira_em > reservado_em
            AND (tentativa_iniciada_em IS NULL OR
                (tentativa_iniciada_em >= reservado_em AND tentativa_iniciada_em < reserva_expira_em)))
        OR (estado <> 'EM_EXECUCAO' AND reserva_token IS NULL AND reservado_em IS NULL AND reserva_expira_em IS NULL)
    ),
    CONSTRAINT ck_agenda_resultado CHECK (
        (estado = 'CONCLUIDO' AND diagnostico IS NULL AND tentativa_iniciada_em IS NOT NULL
            AND referencia_recebiveis_em IS NOT NULL AND materializada_em IS NOT NULL
            AND autorizacao_decidida_em IS NOT NULL
            AND tentativa_iniciada_em <= referencia_recebiveis_em
            AND referencia_recebiveis_em <= materializada_em AND materializada_em <= autorizacao_decidida_em
            AND autorizacao_decidida_em <= finalizado_em)
        OR (estado <> 'CONCLUIDO' AND referencia_recebiveis_em IS NULL AND materializada_em IS NULL
            AND autorizacao_decidida_em IS NULL)
    ),
    CONSTRAINT ck_agenda_temporalidade CHECK (
        (proxima_tentativa_em IS NULL OR proxima_tentativa_em >= recebido_em)
        AND (tentativa_iniciada_em IS NULL OR tentativa_iniciada_em >= recebido_em)
        AND (finalizado_em IS NULL OR
            (finalizado_em >= recebido_em AND (tentativa_iniciada_em IS NULL OR finalizado_em >= tentativa_iniciada_em)))
    )
);

CREATE INDEX ix_agenda_pendente ON escrituradora.processamento_agenda (proxima_tentativa_em, id)
    WHERE estado = 'PENDENTE';
CREATE INDEX ix_agenda_reserva_expirada ON escrituradora.processamento_agenda (reserva_expira_em, id)
    WHERE estado = 'EM_EXECUCAO';
CREATE INDEX ix_agenda_concluida_financiador ON escrituradora.processamento_agenda
    (financiador_id, financiador_cnpj, finalizado_em DESC, id DESC) WHERE estado = 'CONCLUIDO';

CREATE TABLE escrituradora.item_agenda (
    processamento_id UUID NOT NULL REFERENCES escrituradora.processamento_agenda(id),
    duplicata_id UUID NOT NULL REFERENCES escrituradora.duplicata(id),
    iud VARCHAR(20) COLLATE "C" NOT NULL CHECK (iud ~ '^[0-9]{20}$'),
    sacado_cnpj VARCHAR(14) NOT NULL CHECK (sacado_cnpj COLLATE "C" ~ '^[A-Z0-9]{12}[0-9]{2}$'),
    faturamento DATE NOT NULL,
    vencimento DATE NOT NULL CHECK (vencimento >= faturamento),
    valor_face NUMERIC NOT NULL CHECK (
        valor_face > 0 AND valor_face <= 999999999999.99 AND valor_face = trunc(valor_face, 2)
    ),
    escriturada_em TIMESTAMPTZ NOT NULL,
    evidencia_origem TEXT NOT NULL CHECK (btrim(evidencia_origem) <> ''),
    evidencia_versao TEXT NOT NULL CHECK (btrim(evidencia_versao) <> ''),
    evidencia_origem_escrituracao TEXT NOT NULL CHECK (btrim(evidencia_origem_escrituracao) <> ''),
    evidencia_referencia_em TIMESTAMPTZ NOT NULL,
    evidencia_valida_ate TIMESTAMPTZ NOT NULL CHECK (evidencia_valida_ate > evidencia_referencia_em),
    evidencia_pagamento VARCHAR(24) NOT NULL CHECK (evidencia_pagamento IN ('EM_ABERTO', 'PARCIALMENTE_LIQUIDADA')),
    evidencia_comprometimento VARCHAR(20) NOT NULL CHECK (
        evidencia_comprometimento IN ('SEM_COMPROMETIMENTO', 'COMPROMETIDA', 'DESCONHECIDO')
    ),
    evidencia_bloqueio_sacador VARCHAR(20) NOT NULL CHECK (
        evidencia_bloqueio_sacador IN ('SEM_BLOQUEIO', 'CONFIRMADO', 'DESCONHECIDO')
    ),
    evidencia_bloqueio_judicial VARCHAR(20) NOT NULL CHECK (
        evidencia_bloqueio_judicial IN ('SEM_BLOQUEIO', 'CONFIRMADO', 'DESCONHECIDO')
    ),

    CONSTRAINT pk_item_agenda PRIMARY KEY (processamento_id, duplicata_id),
    CONSTRAINT uk_item_agenda_iud UNIQUE (processamento_id, iud)
);
