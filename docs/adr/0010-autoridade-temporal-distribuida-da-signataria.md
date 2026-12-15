# ADR 0010 — Autoridade temporal distribuída da Signatária

**Status:** Aceito em Architecture Review. Quatro incrementos aprovados em Code Review, com validação integrada em ambiente descartável. Implementação concluída e integrada à `main` pelo [PR #32](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/32), no merge [`c91cb62`](https://github.com/Lildtz/duplicata-escritural-financiamento/commit/c91cb629c85d6ead0e12801d517f7c30b3f14e1a). A separação operacional de API e Worker permanece planejada conforme o [ADR 0007](0007-topologia-operacional-api-worker.md).

**Data de aprovação:** 2026-12-15

**Escopo:** Decisões temporais compartilhadas pelos papéis de API e Worker da Signatária simulada.

## Contexto

O [ADR 0004](0004-politica-temporal-da-escrituracao.md) unificou fonte e
precisão na JVM da Escrituração. O [ADR 0006](0006-publicacao-duravel-e-idempotencia.md)
manteve essa política no piloto Kafka de uma JVM. Na separação planejada
pelo [ADR 0007](0007-topologia-operacional-api-worker.md), processos em
hosts distintos podem disputar a mesma reserva ou decidir sobre a mesma
concessão. Desvios de relógio podem mudar a elegibilidade, a expiração de
reservas e a vigência.

## Decisão

A Signatária usa `clock_timestamp()` do seu PostgreSQL primário como
autoridade para decisões operacionais compartilhadas. Uma fonte temporal
injetável fornece um `Instant` por ponto de decisão. A leitura usa a mesma
transação e conexão da operação protegida. O instante é normalizado a
microssegundos e reutilizado nas comparações Java e nos parâmetros SQL da
decisão. Testes podem injetar valores fixos ou controláveis. Na Signatária,
o `Clock` da JVM fornece apenas o horário informativo dos metadados HTTP
da Agenda. O estado e a vigência projetados nas respostas de Opt-in e
de autorização legada usam PostgreSQL.

Java mantém as regras de negócio, as transições e o cálculo dos prazos.
Permanecem os limites inclusivos e exclusivos, a precisão das durações
configuráveis, a data comercial UTC da Escrituração e a vigência civil do
Opt-in em `America/Sao_Paulo`. A consulta escalar usa a infraestrutura JDBC
existente. Permanecem os mapeamentos JPA aprovados, o SQL nativo da admissão
idempotente e os caminhos JDBC de filas, lotes e fotografias. As colunas
temporais atuais e os registros históricos são preservados.

A fonte é interna à Signatária. O Banco DUP decide com seus modelos e
sua autoridade temporal e recebe apenas os instantes previstos nos
contratos existentes. A decisão preserva a independência de bancos,
schemas, Kafka e persistência entre as instituições.
[ADR 0005](0005-independencia-institucional-e-mensageria-interna.md)

## Pontos de captura

| Fluxo | Política |
| --- | --- |
| Escrituração | Na nova admissão, reutilizar o instante no recebimento, no primeiro agendamento, na data comercial e em `criado_em` da Outbox. Repetições idempotentes devolvem o recibo persistido. A varredura com `SKIP LOCKED` usa o mesmo instante na seleção e na reserva ou recuperação. O disparo por ID, a execução e o registro de falha capturam o instante após bloquear o processamento. A execução revalida a reserva após persistir a Duplicata e antes da conclusão. |
| Outbox | Usar a autoridade comum na reserva, na confirmação e na retenção. Publicar fora da transação de reserva. Após o ACK, abrir transação curta, bloquear a linha e então capturar o instante. Confirmar somente se ID e token correspondem, a publicação continua pendente e a reserva é vigente. Zero linhas afetadas sinaliza confirmação obsoleta. A recuperação pode republicar com a identidade original. |
| Opt-in e Opt-out | Fixar o recebimento antes de eventual espera por lock e conservar o instante da manifestação entre tentativas. No Opt-out, capturar a efetivação após o lock exclusivo. Usar esse instante para avaliar e registrar o impedimento aplicável. Revalidar a reserva nos pontos existentes. Efeito, auditoria e conclusão confirmam juntos. |
| Agenda | Fixar o recebimento antes do lock do Opt-in. Decidir a autorização sob o lock do Opt-in original e revalidá-la no ponto final da leitura ou materialização. Capturar uma única referência para selecionar e classificar as Duplicatas da tentativa. Preservar o fencing e a atomicidade do lote e da conclusão da fotografia. |
| Autorização legada | Usar a fonte da Signatária na solicitação, decisão, revogação, revalidação por página e projeção do campo `vigente`. Escritas protegidas leem após o lock existente. Cada página consulta novamente o banco e preserva o Financiador beneficiário, o vínculo com o Sacador e o isolamento por CNPJ completo. |

Um lock com espera é seguido por nova instrução para capturar o tempo.
As revalidações preservam o fencing por tentativa e, quando aplicável,
por token. Agendamentos e recuperação ficam elegíveis na igualdade.
Uma reserva expira no seu limite exclusivo de validade. A expiração
observada em um ponto de validação impede o efeito correspondente. O
instante de decisão é distinto do instante físico do commit.

## Alternativas e trade-offs

- **Relógios das JVMs sincronizados.** Evitam consultas adicionais e
  facilitam testes, com risco residual de desvio nos limites persistidos.
- **`transaction_timestamp()` ou `CURRENT_TIMESTAMP`.** Fixam o início da
  transação, inclusive quando a decisão ocorre depois de longa espera.
- **`statement_timestamp()`.** Fixa o início da instrução, inclusive
  quando o lock é obtido mais tarde nessa mesma instrução.
- **`clock_timestamp()` amostrado uma vez por decisão.** Permite decidir
  após a aquisição do lock e compartilhar a amostra entre SQL e Java. As
  leituras adicionais consomem capacidade do primário e podem prolongar
  transações sob lock. Medir o custo antes de combinar amostragem e escrita
  numa instrução. [Funções temporais do PostgreSQL 18](https://www.postgresql.org/docs/18/functions-datetime.html#FUNCTIONS-DATETIME-CURRENT)

## Falhas e transição operacional

Falha na fonte autoritativa interrompe a decisão, provoca rollback quando
aplicável e segue o tratamento de indisponibilidade e recuperação do
fluxo. A retomada lê novamente o estado durável e a fonte do PostgreSQL.
Um ACK Kafka sem confirmação no PostgreSQL pode produzir nova publicação
com o mesmo ID. A confirmação do offset continua condicionada ao estado
durável previsto no ADR 0006.

O relógio do primário é civil. Ajustes de hora e troca de primário podem
adiantar o tempo ou fazê-lo regredir. O fencing protege contra tentativas
substituídas. A operação deve verificar a sincronização com a referência
de tempo do ambiente, inclusive após troca de primário. Diante de regressão
ou desvio relevante, deve suspender as decisões afetadas e reconciliar
eventuais efeitos antes da retomada.

O corte operacional de **Escrituração e Outbox é conjunto**. Inclui
admissão, varredura, disparo Kafka, relay, confirmação e retenção. Os
incrementos podem ser desenvolvidos e validados separadamente na mesma
branch. A ativação conjunta exige o aceite de ambos. Opt-in, Opt-out e
Agenda também fazem um corte conjunto por compartilharem a concessão.
A autorização legada deve estar validada antes de replicar as APIs.

No executável atual, a troca de revisão abrange a Signatária inteira.
Corte e rollback exigem drenagem antes da troca e retomada com uma única
autoridade. Ambos preservam reservas, pendências e offsets. O rollback
exige compatibilidade com os dados gravados pela candidata e verificação
dos relógios das JVMs que voltam a decidir pela fonte anterior.
[Procedimento operacional](../../infra/local/README.md#corte-e-rollback-da-autoridade-temporal)

## Critérios de aceite por incremento

1. **Escrituração.** Validar a fonte de produção em PostgreSQL real, com
   dois contextos e relógios de JVM divergentes. Verificar a amostragem
   após lock, a igualdade entre recebimento e agendamento, a precisão
   SQL/Java, o recibo idempotente, a recuperação e o rollback de execução
   obsoleta. O registro inicial da Outbox usa o instante de admissão.
2. **Relay da Outbox.** Em PostgreSQL real, atrasar a confirmação pós-ACK
   até a expiração sob lock. Conferir token atual, republicação, retenção
   e a falha de acesso à fonte. Validar o procedimento de corte conjunto
   com a Escrituração.
3. **Opt-in e Agenda.** Com transações concorrentes, verificar espera por
   lock atravessando a vigência, revogação, tentativa obsoleta, rollback
   do lote, referência e imutabilidade da fotografia.
4. **Autorização legada.** Conferir o campo
   `vigente` e a revalidação por página nos limites, após revogação e com
   fonte indisponível.

O aceite integrado dos quatro incrementos verifica a autoridade por
fluxo, as fronteiras transacionais e a compatibilidade do histórico,
além do corte e do rollback no executável atual. A operação e retomada em
papéis separados têm aceite próprio na evolução prevista pelo ADR 0007.

## Validação integrada

O ensaio alternou o executável anterior, a candidata e o executável
anterior sobre o mesmo PostgreSQL 18 e Kafka. Em cada troca havia zero
instâncias e zero sessões da revisão anterior. Em cada direção, a
retomada recuperou reservas expiradas de Escrituração, Outbox, Opt-in e
Agenda e concluiu uma Escrituração pendente com seu evento. Os recibos
idempotentes, as autorizações legadas, a concessão do Opt-in e a fotografia
gravada pela candidata foram preservados. O schema Flyway permaneceu
em V11 com os mesmos checksums. Nenhuma migration foi introduzida.

A conferência do primário aceitou o marco real e bloqueou um marco
futuro usado para simular regressão. O ensaio manteve o relógio do host
e o primário do laboratório, de modo que sincronização e troca real
de primário seguem o procedimento operacional no ambiente de destino.

O check **Build e testes** passou na revisão final do PR #32. O mantenedor
confirmou o CI pós-merge e a publicação das duas imagens no GHCR com a tag
`sha-c91cb629c85d6ead0e12801d517f7c30b3f14e1a`.
[CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/49604270628)

[Guia da Escrituração](../processamento-assincrono-escrituracao.md) ·
[Roadmap](../roadmap.md#autoridade-temporal-distribuída-da-signatária)
