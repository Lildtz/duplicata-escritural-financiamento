CREATE TABLE escrituradora.opt_in_rde (
    id UUID PRIMARY KEY,
    versao BIGINT NOT NULL DEFAULT 0 CHECK (versao >= 0),
    identificador_externo TEXT COLLATE "C" UNIQUE CHECK (identificador_externo ~ '[^[:space:]]'),
    financiador_id UUID NOT NULL,
    financiador_cnpj VARCHAR(14) NOT NULL CHECK (financiador_cnpj ~ '^[A-Z0-9]{12}[0-9]{2}$'),
    sacador_id UUID NOT NULL,
    sacador_cnpj VARCHAR(14) NOT NULL CHECK (sacador_cnpj ~ '^[A-Z0-9]{12}[0-9]{2}$'),
    codigo_autorizacao TEXT COLLATE "C" NOT NULL CHECK (codigo_autorizacao ~ '[^[:space:]]'),
    data_autorizacao DATE NOT NULL CHECK (isfinite(data_autorizacao)),
    abrangencia TEXT NOT NULL CHECK (abrangencia = 'AGENDA_ATIVA'),
    inicio_vigencia TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(inicio_vigencia)),
    fim_vigencia TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(fim_vigencia)),
    informado_em TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(informado_em)),
    limite_manifestacao TIMESTAMPTZ(6) NOT NULL CHECK (isfinite(limite_manifestacao)),
    anuencia_financiador_id UUID NOT NULL,
    anuencia_financiador_cnpj VARCHAR(14) NOT NULL,
    anuencia_sacador_id UUID NOT NULL,
    anuencia_sacador_cnpj VARCHAR(14) NOT NULL,
    anuencia_codigo_autorizacao TEXT COLLATE "C" NOT NULL,
    anuencia_data_autorizacao DATE NOT NULL,
    anuencia_abrangencia TEXT NOT NULL,
    anuencia_inicio_vigencia TIMESTAMPTZ(6) NOT NULL,
    anuencia_fim_vigencia TIMESTAMPTZ(6) NOT NULL,
    resultado_manifestacao TEXT,
    motivo_recusa TEXT,
    manifestada_em TIMESTAMPTZ(6),
    manifestacao_efetivada_em TIMESTAMPTZ(6),
    autor_cancelamento TEXT,
    cancelamento_efetivado_em TIMESTAMPTZ(6),
    CONSTRAINT ck_opt_in_temporalidade CHECK (
        inicio_vigencia < fim_vigencia AND informado_em < fim_vigencia
        AND informado_em < limite_manifestacao
        AND data_autorizacao <= (informado_em AT TIME ZONE 'UTC')::date),
    CONSTRAINT ck_opt_in_anuencia CHECK (
        (financiador_id, financiador_cnpj, sacador_id, sacador_cnpj, codigo_autorizacao,
         data_autorizacao, abrangencia, inicio_vigencia, fim_vigencia)
        =
        (anuencia_financiador_id, anuencia_financiador_cnpj, anuencia_sacador_id, anuencia_sacador_cnpj,
         anuencia_codigo_autorizacao, anuencia_data_autorizacao, anuencia_abrangencia,
         anuencia_inicio_vigencia, anuencia_fim_vigencia)),
    CONSTRAINT ck_opt_in_manifestacao CHECK (
        (resultado_manifestacao IS NULL AND motivo_recusa IS NULL
         AND manifestada_em IS NULL AND manifestacao_efetivada_em IS NULL)
        OR
        (resultado_manifestacao IS NOT NULL AND manifestada_em IS NOT NULL AND manifestacao_efetivada_em IS NOT NULL
         AND manifestada_em >= informado_em AND manifestada_em < limite_manifestacao
         AND manifestacao_efetivada_em >= manifestada_em AND manifestacao_efetivada_em < fim_vigencia
         AND ((resultado_manifestacao = 'APROVADO' AND motivo_recusa IS NULL)
              OR (resultado_manifestacao = 'RECUSADO' AND motivo_recusa IS NOT NULL
                  AND motivo_recusa IN ('NAO_AUTORIZADO', 'PARAMETROS_INCORRETOS'))))),
    CONSTRAINT ck_opt_in_cancelamento CHECK (
        (autor_cancelamento IS NULL AND cancelamento_efetivado_em IS NULL)
        OR
        (autor_cancelamento IS NOT NULL AND autor_cancelamento IN ('SACADOR', 'FINANCIADOR')
         AND cancelamento_efetivado_em IS NOT NULL
         AND resultado_manifestacao IS NOT NULL AND resultado_manifestacao = 'APROVADO'
         AND cancelamento_efetivado_em >= manifestacao_efetivada_em
         AND cancelamento_efetivado_em < fim_vigencia))
);
