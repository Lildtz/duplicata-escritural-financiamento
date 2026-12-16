ALTER TABLE escrituradora.processamento_agenda
    ADD COLUMN versao_financeira SMALLINT,
    ADD CONSTRAINT ck_agenda_versao_financeira CHECK (
        versao_financeira IS NULL OR (versao_financeira > 0 AND estado = 'CONCLUIDO')
    );

ALTER TABLE escrituradora.item_agenda
    ADD COLUMN evidencia_financeira JSONB,
    ADD CONSTRAINT ck_item_agenda_evidencia_financeira CHECK (
        evidencia_financeira IS NULL OR jsonb_typeof(evidencia_financeira) = 'object'
    );
