DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM escrituradora.opt_in_rde
        WHERE identificador_externo IS NOT NULL
          AND (identificador_externo !~ '^[A-Za-z0-9._~-]{1,37}$' OR identificador_externo IN ('.', '..'))
    ) THEN
        RAISE EXCEPTION 'Há referências históricas de Opt-in incompatíveis com o caminho HTTP'
            USING ERRCODE = '23514';
    END IF;
END
$$;

UPDATE escrituradora.opt_in_rde
SET identificador_externo = gen_random_uuid()::text
WHERE identificador_externo IS NULL;

ALTER TABLE escrituradora.processamento_opt_in
    ADD COLUMN identificador_externo TEXT COLLATE "C" NOT NULL
        DEFAULT translate(left(encode(uuid_send(gen_random_uuid()), 'base64'), 20), '+/', '-_'),
    ADD CONSTRAINT uk_processamento_opt_in_referencia UNIQUE (identificador_externo),
    ADD CONSTRAINT ck_processamento_opt_in_referencia CHECK (identificador_externo ~ '^[A-Za-z0-9_-]{20}$');
