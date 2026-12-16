ALTER TABLE escrituradora.processamento_opt_in
    DROP CONSTRAINT processamento_opt_in_tipo_check,
    DROP CONSTRAINT processamento_opt_in_opt_in_previsto_id_key,
    DROP CONSTRAINT ck_processamento_opt_in_estado,
    ALTER COLUMN opt_in_previsto_id DROP NOT NULL,
    ALTER COLUMN codigo_autorizacao DROP NOT NULL,
    ALTER COLUMN data_autorizacao DROP NOT NULL,
    ALTER COLUMN abrangencia DROP NOT NULL,
    ALTER COLUMN inicio_vigencia DROP NOT NULL,
    ALTER COLUMN fim_vigencia DROP NOT NULL,
    ADD COLUMN opt_in_alvo_id UUID REFERENCES escrituradora.opt_in_rde (id),
    ADD COLUMN motivo_recusa TEXT,
    ADD COLUMN efetivado_em TIMESTAMPTZ(6),
    ADD COLUMN impedimento_situacao TEXT,
    ADD COLUMN impedimento_referencia_em TIMESTAMPTZ(6),
    ADD COLUMN impedimento_origem TEXT,
    ADD CONSTRAINT ck_processamento_opt_in_comando CHECK (
        CASE tipo
            WHEN 'INFORME_OPT_IN' THEN opt_in_previsto_id IS NOT NULL AND opt_in_alvo_id IS NULL
                AND codigo_autorizacao IS NOT NULL AND data_autorizacao IS NOT NULL AND abrangencia IS NOT NULL
                AND inicio_vigencia IS NOT NULL AND fim_vigencia IS NOT NULL AND motivo_recusa IS NULL
            WHEN 'CONFIRMACAO' THEN motivo_recusa IS NULL
            WHEN 'RECUSA' THEN motivo_recusa IS NOT NULL AND motivo_recusa IN ('NAO_AUTORIZADO', 'PARAMETROS_INCORRETOS')
            WHEN 'OPT_OUT_SACADOR' THEN motivo_recusa IS NULL
            WHEN 'OPT_OUT_FINANCIADOR' THEN motivo_recusa IS NULL
            ELSE FALSE
        END
        AND (tipo = 'INFORME_OPT_IN' OR (
            opt_in_alvo_id IS NOT NULL AND opt_in_previsto_id IS NULL
            AND codigo_autorizacao IS NULL AND data_autorizacao IS NULL AND abrangencia IS NULL
            AND inicio_vigencia IS NULL AND fim_vigencia IS NULL))
    ),
    ADD CONSTRAINT ck_processamento_opt_in_efetivacao CHECK (
        efetivado_em IS NULL OR (
            tipo <> 'INFORME_OPT_IN' AND estado = 'CONCLUIDO' AND reservado_em IS NOT NULL
            AND concluido_em IS NOT NULL AND isfinite(efetivado_em)
            AND efetivado_em >= reservado_em AND efetivado_em <= concluido_em)
    ),
    ADD CONSTRAINT ck_processamento_opt_in_evidencia CHECK (
        CASE WHEN tipo = 'OPT_OUT_SACADOR' AND estado = 'CONCLUIDO' THEN
            impedimento_situacao IS NOT NULL AND impedimento_situacao = 'AUSENCIA_COMPROVADA'
            AND impedimento_referencia_em IS NOT NULL AND impedimento_referencia_em = efetivado_em
            AND impedimento_origem IS NOT NULL AND impedimento_origem ~ '[^[:space:]]'
        ELSE impedimento_situacao IS NULL AND impedimento_referencia_em IS NULL AND impedimento_origem IS NULL
        END
    ),
    ADD CONSTRAINT ck_processamento_opt_in_estado CHECK (
        CASE estado
            WHEN 'PENDENTE' THEN reserva_expira_em IS NULL AND proxima_tentativa_em IS NOT NULL
                AND concluido_em IS NULL AND opt_in_criado_id IS NULL
                AND ((tentativas = 0 AND diagnostico IS NULL) OR (tentativas > 0 AND diagnostico IS NOT NULL
                    AND diagnostico IN ('FALHA_TRANSITORIA', 'RESERVA_EXPIRADA', 'CONFLITO_CONCORRENTE')))
            WHEN 'EM_EXECUCAO' THEN tentativas > 0 AND reserva_expira_em IS NOT NULL
                AND proxima_tentativa_em IS NULL AND concluido_em IS NULL AND opt_in_criado_id IS NULL AND diagnostico IS NULL
            WHEN 'CONCLUIDO' THEN tentativas > 0 AND reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND ((tipo = 'INFORME_OPT_IN' AND opt_in_criado_id IS NOT NULL AND opt_in_criado_id = opt_in_previsto_id
                      AND efetivado_em IS NULL)
                  OR (tipo <> 'INFORME_OPT_IN' AND opt_in_criado_id IS NULL AND efetivado_em IS NOT NULL))
                AND diagnostico IS NULL
            WHEN 'REJEITADO' THEN tentativas > 0 AND reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND opt_in_criado_id IS NULL AND diagnostico IS NOT NULL
                AND (diagnostico IN ('SACADOR_INCOMPATIVEL', 'VIGENCIA_ENCERRADA')
                    OR (tipo = 'INFORME_OPT_IN' AND diagnostico IN (
                        'ANUENCIA_AUSENTE', 'ANUENCIA_INCOMPATIVEL', 'PARAMETROS_INVALIDOS', 'JANELA_MANIFESTACAO_ENCERRADA'))
                    OR (tipo <> 'INFORME_OPT_IN' AND diagnostico IN (
                        'PARTES_INCOMPATIVEIS', 'ESTADO_INCOMPATIVEL', 'EFETIVACAO_INVALIDA'))
                    OR (tipo IN ('CONFIRMACAO', 'RECUSA') AND diagnostico = 'JANELA_MANIFESTACAO_ENCERRADA')
                    OR (tipo = 'OPT_OUT_SACADOR' AND diagnostico IN (
                        'IMPEDIMENTO_AUSENTE', 'IMPEDIMENTO_INCOMPATIVEL', 'IMPEDIMENTO_COMPROVADO', 'IMPEDIMENTO_INDETERMINADO')))
            WHEN 'FALHA_DEFINITIVA' THEN reserva_expira_em IS NULL AND proxima_tentativa_em IS NULL
                AND concluido_em IS NOT NULL AND opt_in_criado_id IS NULL AND diagnostico IS NOT NULL
                AND diagnostico IN ('FALHA_TRANSITORIA', 'RESERVA_EXPIRADA', 'CONFLITO_CONCORRENTE', 'ERRO_TECNICO', 'TENTATIVAS_ESGOTADAS')
            ELSE FALSE
        END
    );

CREATE UNIQUE INDEX ux_processamento_opt_in_previsto
    ON escrituradora.processamento_opt_in (opt_in_previsto_id)
    WHERE tipo = 'INFORME_OPT_IN';
