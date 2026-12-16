CREATE TABLE escrituradora.processamento_opt_in (
    id UUID PRIMARY KEY,
    tipo TEXT NOT NULL CHECK (tipo = 'INFORME_OPT_IN'),
    opt_in_previsto_id UUID NOT NULL UNIQUE CHECK (opt_in_previsto_id <> id),
    financiador_id UUID NOT NULL,
    financiador_cnpj VARCHAR(14) NOT NULL CHECK (financiador_cnpj ~ '^[A-Z0-9]{12}[0-9]{2}$'),
    sacador_id UUID NOT NULL,
    sacador_cnpj VARCHAR(14) NOT NULL CHECK (sacador_cnpj ~ '^[A-Z0-9]{12}[0-9]{2}$'),
    codigo_autorizacao TEXT NOT NULL CHECK (codigo_autorizacao ~ '[^[:space:]]'),
    data_autorizacao DATE NOT NULL CHECK (isfinite(data_autorizacao)),
    abrangencia TEXT NOT NULL CHECK (abrangencia IN ('AGENDA_ATIVA', 'AGENDA_HISTORICA')),
    inicio_vigencia TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(inicio_vigencia)),
    fim_vigencia TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(fim_vigencia) AND fim_vigencia > inicio_vigencia),
    recebido_em TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(recebido_em)),
    estado TEXT NOT NULL,
    tentativas INTEGER NOT NULL CHECK (tentativas >= 0),
    reservado_em TIMESTAMPTZ(6),
    reserva_expira_em TIMESTAMPTZ(6),
    proxima_tentativa_em TIMESTAMPTZ(6),
    concluido_em TIMESTAMPTZ(6),
    opt_in_criado_id UUID UNIQUE REFERENCES escrituradora.opt_in_rde (id),
    diagnostico TEXT,
    CONSTRAINT ck_processamento_opt_in_tentativas CHECK (
        (tentativas = 0 AND reservado_em IS NULL)
        OR (tentativas > 0 AND reservado_em IS NOT NULL AND isfinite(reservado_em)
            AND reservado_em >= recebido_em)),
    CONSTRAINT ck_processamento_opt_in_temporalidade CHECK (
        (reserva_expira_em IS NULL OR (reservado_em IS NOT NULL AND isfinite(reserva_expira_em) AND reserva_expira_em > reservado_em))
        AND (proxima_tentativa_em IS NULL OR (isfinite(proxima_tentativa_em)
            AND proxima_tentativa_em >= COALESCE(reservado_em, recebido_em)))
        AND (concluido_em IS NULL OR (isfinite(concluido_em) AND concluido_em >= COALESCE(reservado_em, recebido_em)))),
    CONSTRAINT ck_processamento_opt_in_estado CHECK (
        CASE estado
            WHEN 'PENDENTE' THEN reserva_expira_em IS NULL AND proxima_tentativa_em IS NOT NULL
                AND concluido_em IS NULL AND opt_in_criado_id IS NULL
                AND ((tentativas = 0 AND diagnostico IS NULL) OR (tentativas > 0 AND diagnostico IS NOT NULL
                    AND diagnostico IN ('FALHA_TRANSITORIA', 'RESERVA_EXPIRADA')))
            WHEN 'EM_EXECUCAO' THEN tentativas > 0 AND reserva_expira_em IS NOT NULL
                AND proxima_tentativa_em IS NULL AND concluido_em IS NULL AND opt_in_criado_id IS NULL AND diagnostico IS NULL
            WHEN 'CONCLUIDO' THEN tentativas > 0 AND reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND opt_in_criado_id IS NOT NULL AND opt_in_criado_id = opt_in_previsto_id
                AND diagnostico IS NULL
            WHEN 'REJEITADO' THEN tentativas > 0 AND reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND opt_in_criado_id IS NULL AND diagnostico IS NOT NULL
                AND diagnostico IN ('ANUENCIA_AUSENTE', 'ANUENCIA_INCOMPATIVEL', 'SACADOR_INCOMPATIVEL',
                    'PARAMETROS_INVALIDOS', 'VIGENCIA_ENCERRADA', 'JANELA_MANIFESTACAO_ENCERRADA')
            WHEN 'FALHA_DEFINITIVA' THEN reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND opt_in_criado_id IS NULL AND diagnostico IS NOT NULL
                AND diagnostico IN ('FALHA_TRANSITORIA', 'RESERVA_EXPIRADA', 'ERRO_TECNICO', 'TENTATIVAS_ESGOTADAS')
            ELSE FALSE
        END)
);

CREATE INDEX ix_processamento_opt_in_executavel
    ON escrituradora.processamento_opt_in (COALESCE(proxima_tentativa_em, reserva_expira_em), recebido_em, id)
    WHERE estado IN ('PENDENTE', 'EM_EXECUCAO');
