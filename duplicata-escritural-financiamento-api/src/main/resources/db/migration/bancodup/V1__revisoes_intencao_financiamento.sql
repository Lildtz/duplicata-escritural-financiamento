create table revisao_intencao_financiamento (
    id uuid primary key,
    emissor varchar(255) not null,
    sujeito varchar(255) not null,
    referencia_agenda varchar(64) not null,
    cnpj_financiador varchar(14) not null,
    cnpj_sacador varchar(14) not null,
    id_processamento varchar(20) not null,
    conteudo jsonb not null check (jsonb_typeof(conteudo) = 'object'),
    criada_em timestamptz not null,
    expira_em timestamptz not null,
    estado varchar(16) not null,
    confirmada_em timestamptz,
    constraint revisao_vigencia check (criada_em < expira_em),
    constraint revisao_estado check (
        (estado in ('EM_REVISAO', 'CANCELADA') and confirmada_em is null)
        or (estado = 'REGISTRADA' and confirmada_em is not null
            and confirmada_em >= criada_em and confirmada_em < expira_em)
    )
);
