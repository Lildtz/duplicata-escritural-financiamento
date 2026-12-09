# Modelo de domínio e dados

O mapa serve à leitura da jornada. Os diagramas entidade-relacionamento (ERDs) descrevem a persistência do simulador no schema PostgreSQL `escrituradora`. A base integrada aplica as migrations V1 a V9. A V10 é local da feature e está sinalizada no ERD da Agenda. Veja também a [jornada no README](../README.md#negócio-e-produto) e as [visões de arquitetura](arquitetura.md).

## Mapa conceitual

O Sacador emite a Duplicata, o Sacado é o devedor nela identificado e o Financiador é o beneficiário do acesso autorizado. Na Agenda Online simulada, o Opt-in original autoriza a consulta e a materialização para o estabelecimento autorizado. O detalhe da Agenda expõe a referência de sua Carteira lógica.

```mermaid
flowchart TB
    accTitle: Papéis, Duplicata, Unidade, Opt-in, Agenda e Carteira
    sacador["Sacador · cadastro local"] -->|"emite"| duplicata["Duplicata · fato escritural"]
    sacado["Sacado · identidade na emissão"] -->|"devedor identificado em"| duplicata
    sacador -->|"manifesta-se sobre"| optin["Opt-in RDE · autorização"]
    financiador["Financiador · participante autenticado"] -->|"informa Opt-in e é beneficiário"| optin
    financiador -->|"solicita e consulta"| agenda["Agenda Online · fotografia"]
    optin -->|"concessão original"| agenda
    duplicata -->|"pode compor itens da fotografia"| agenda
    agenda -->|"expõe referência à"| carteira["Carteira · representação lógica"]
    duplicata -.->|"chave por Sacador, Sacado e vencimento"| unidade["Unidade de Duplicatas · agrupamento"]
    carteira -.->|"projeções internas · feature local"| unidade
    agenda -->|"captura por item · 5.4.6.3 local"| evidencias["Evidência financeira simulada"]
    evidencias -.->|"fundamenta os totais comprovados"| carteira
```

- **Implementado e integrado.** Há cadastro de Sacador, fato escritural com IUD simulado, autorização RDE e fotografia da Agenda. A autorização legada usada pelo Banco DUP tem seu próprio fluxo. O Sacado aparece nos fatos da emissão. O Financiador é provisionado no ambiente local e referenciado nas autorizações e processos.
- **Conceitos e projeções.** A Unidade de Duplicatas é identificada pelo CNPJ completo do Sacador, CNPJ completo do Sacado e vencimento no recorte do projeto. A Carteira da Agenda tem referência persistida no processamento. As projeções internas nominal e financeira da feature local cobrem as Unidades representadas pelos itens da fotografia. A evidência financeira é um documento que registra fatos e sua suficiência na referência da Agenda. [Fotografia financeira](agenda-online.md#fotografia-financeira)
- **Base pública.** A Convenção de Duplicatas Escriturais disponibilizada pelo Banco Central e o Manual de Normas da B3 orientam papéis e identidade escritural. O Manual de Operações B3 v5.1, de 03/08/2026, §§ 8.1.1–8.1.6 e 8.2.1–8.2.5, orienta os recortes de Opt-in, Agenda e Carteira. A materialização local, as referências persistidas e o escopo da projeção são escolhas do simulador. Os schemas oficiais restritos seguem sem verificação. [Referências de Opt-in](opt-in-rde.md#referências-e-nível-de-evidência) · [Referências da Agenda](agenda-online.md#referências-da-especificação) · [Contrato legado](autorizacao-consulta.md#contrato-rest-próprio-do-simulador)

## ERD da Escrituração e da autorização legada

A V1 cria o cadastro e o recebimento durável. A V2 acrescenta a Duplicata e o processamento com reserva e desfecho. A V3 cria a autorização legada. A V8 acrescenta o IUD textual local, único, gerado a partir da sequência `duplicata_iud_seq`. O UUID segue como chave primária.

```mermaid
erDiagram
    accTitle: Escrituração e autorização legada no PostgreSQL
    sacador ||..o{ processamento_escrituracao : sacador_id
    sacador ||..o{ duplicata : sacador_id
    sacador ||..o{ autorizacao_consulta : sacador_id
    duplicata o|..o{ processamento_escrituracao : id_duplicata
    sacador {
        uuid id PK
        varchar cnpj UK
        boolean habilitado
    }
    processamento_escrituracao {
        uuid id PK
        uuid sacador_id FK
        uuid id_duplicata FK "presente quando concluído"
        varchar operacao
        varchar chave_idempotencia
        jsonb dados
        jsonb sacador_no_recebimento
        varchar estado
        integer tentativas
        timestamptz proxima_execucao_em
        timestamptz reserva_expira_em
    }
    duplicata {
        uuid id PK
        uuid sacador_id FK
        varchar iud UK
        varchar numero_duplicata
        varchar numero_fatura
        integer numero_parcela
        jsonb dados
        timestamptz escriturada_em
    }
    autorizacao_consulta {
        uuid id PK
        uuid sacador_id FK
        uuid financiador_id "referência do participante"
        varchar estado
        varchar operacao
        varchar chave_idempotencia
        timestamptz inicio_vigencia
        timestamptz fim_vigencia
        timestamptz revogada_em
    }
```

O ERD mostra colunas selecionadas e cardinalidades de chaves estrangeiras. A regra de conclusão vincula o processamento à Duplicata efetivada. A FK `id_duplicata` aceita nulo e carece de restrição de unicidade própria. As chaves compostas de idempotência e de identidade comercial estão no [guia de Escrituração](escrituracao-manual.md#persistência-e-idempotência) e no [guia de autorização legada](autorizacao-consulta.md#persistência-e-idempotência).

## ERD de Opt-in e Opt-out

A V4 cria a concessão. A V5 cria a fila durável. A V6 acrescenta comandos sobre a concessão existente, incluindo Opt-out. A V7 completa o preenchimento das referências públicas históricas do Opt-in e acrescenta uma referência pública única ao processamento.

```mermaid
erDiagram
    accTitle: Concessão RDE e comandos duráveis
    opt_in_rde o|..o| processamento_opt_in : opt_in_criado_id
    opt_in_rde o|..o{ processamento_opt_in : opt_in_alvo_id
    opt_in_rde {
        uuid id PK
        bigint versao
        text identificador_externo UK
        uuid financiador_id "referência do participante"
        uuid sacador_id "referência do participante"
        timestamptz inicio_vigencia
        timestamptz fim_vigencia
        timestamptz manifestacao_efetivada_em
        timestamptz cancelamento_efetivado_em
    }
    processamento_opt_in {
        uuid id PK
        varchar identificador_externo UK
        text tipo
        uuid opt_in_previsto_id "referência reservada no informe"
        uuid opt_in_criado_id FK, UK
        uuid opt_in_alvo_id FK
        text estado
        timestamptz efetivado_em
    }
```

`opt_in_previsto_id` tem unicidade parcial para o comando de informe e funciona como referência de correlação. As duas FKs distinguem a concessão criada pelo informe e a concessão alvo dos comandos posteriores. A tabela conserva a identidade das partes por UUID e CNPJ completo. Anuência e auditoria do cancelamento são dados da concessão ou do processo, conforme o caso. [Persistência e identidade local](opt-in-rde.md#persistência-e-identidade-local)

## ERD da Agenda Online

A V9 cria as duas tabelas da Agenda e liga o processo à concessão original e ao Sacador. Os itens materializados conservam a FK da Duplicata e os fatos e evidências capturados. A V10 local adiciona duas colunas anuláveis e preserva chaves e relacionamentos. As entidades `sacador`, `duplicata` e `opt_in_rde` abaixo são as mesmas dos recortes anteriores.

```mermaid
erDiagram
    accTitle: Agenda, concessão original e fotografia materializada
    opt_in_rde ||..o{ processamento_agenda : opt_in_id
    sacador ||..o{ processamento_agenda : sacador_id
    processamento_agenda ||--o{ item_agenda : processamento_id
    duplicata ||--o{ item_agenda : duplicata_id
    opt_in_rde {
        uuid id PK
    }
    sacador {
        uuid id PK
    }
    duplicata {
        uuid id PK
    }
    processamento_agenda {
        uuid id PK
        uuid opt_in_id FK
        uuid sacador_id FK
        uuid financiador_id "referência do participante"
        varchar referencia_processamento UK
        varchar referencia_agenda UK
        varchar referencia_carteira UK
        varchar estado
        timestamptz referencia_recebiveis_em
        timestamptz materializada_em
        timestamptz autorizacao_decidida_em
        smallint versao_financeira "V10 local, nulo para legado"
    }
    item_agenda {
        uuid processamento_id PK, FK
        uuid duplicata_id PK, FK
        varchar iud "unicidade por processamento"
        varchar sacado_cnpj "identidade capturada"
        date vencimento
        numeric valor_face
        text evidencia_origem
        text evidencia_versao
        timestamptz evidencia_referencia_em
        timestamptz evidencia_valida_ate
        jsonb evidencia_financeira "V10 local, documento tipado"
    }
```

A chave primária composta de `item_agenda` identifica um item por processo e Duplicata. A V9 também garante IUD único por processo. `valor_face` é o nominal capturado. O documento financeiro preserva a proveniência, a vigência, os efeitos e a suficiência das medidas. A Carteira é identificada por uma coluna do processo e as Unidades são agrupamentos. [Fronteiras e identidades](agenda-online.md#fronteiras-e-identidades) · [Materialização](agenda-online.md#materialização-e-próximos-incrementos) · [ADR 0008](adr/0008-imutabilidade-da-fotografia-financeira-da-agenda.md)

## Referência física

Os diagramas selecionam colunas para leitura. As [migrations V1 a V10](../duplicata-escritural-signataria-api/src/main/resources/db/migration) são a referência para tipos completos, nulabilidade, defaults, restrições e índices. Sacado e Financiador aparecem como identidades ou referências nos fatos e processos. Carteira e Unidade são representações lógicas do recorte, e o catálogo simulado de evidências é configurado localmente.
