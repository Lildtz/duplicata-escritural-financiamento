CREATE SEQUENCE escrituradora.duplicata_iud_seq AS BIGINT
    INCREMENT BY 1 MINVALUE 1 NO CYCLE;

-- O DEFAULT volátil é avaliado para cada linha existente. Um BIGINT positivo tem até 19 dígitos.
ALTER TABLE escrituradora.duplicata
    ADD COLUMN iud VARCHAR(20) COLLATE "C" NOT NULL
        DEFAULT lpad(nextval('escrituradora.duplicata_iud_seq'::regclass)::text, 20, '0'),
    ADD CONSTRAINT ck_duplicata_iud CHECK (iud ~ '^[0-9]{20}$'),
    ADD CONSTRAINT uk_duplicata_iud UNIQUE (iud);

ALTER SEQUENCE escrituradora.duplicata_iud_seq OWNED BY escrituradora.duplicata.iud;
