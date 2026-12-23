# Entrega 2 — processamento local de Escrituração Manual

Implementação sujeita ao Code Review. Contrato de recebimento e provisionamento no
[guia de Escrituração Manual](escrituracao-manual.md). Tudo abaixo é uma
**simplificação do projeto**, sem representar contrato oficial B3. A Escrituração
local atribui o IUD simulado e independe de Agenda, Opt-in e Registro.

## Domínio e persistência

`Duplicata` contém UUID técnico local, IUD simulado, identidade e CNPJ do Sacador, os dados
imutáveis da emissão (Sacado, documento, valores e datas) e `escrituradaEm`.
Os componentes comerciais são colunas com CHECK de
consistência com os dados JSONB. Não há modelos duplicados de domínio e persistência.

A V2 cria `escrituradora.duplicata` e evolui `processamento_escrituracao` por
ALTER TABLE, sem recriar tabelas. V1, histórico, banco, variáveis e volumes são preservados.
Pedidos antigos continuam PENDENTE, com zero tentativas e `proxima_execucao_em = recebido_em`.

Constraints comerciais nomeadas protegem:

* `uk_duplicata_sacador_numero`: Sacador + número da duplicata;
* `uk_duplicata_sacador_fatura_parcela`: Sacador + fatura + parcela.

Não existe unicidade isolada por documento fiscal. Sacadores distintos podem emitir
títulos com os mesmos números. Os CHECKs do processamento protegem estado, reserva,
finalização e presença/ausência do resultado. Índices parciais cobrem pendências por
próxima execução e reservas por expiração, excluindo estados terminais.

O CHECK `numero_parcela = 1` acompanha a limitação deliberada de parcela única
do domínio e do contrato HTTP, com valor da Duplicata igual ao da fatura. A chave
comercial inclui a parcela, mas isso não habilita parcelamento nesta versão.

Chave idempotente, dados, fotografia, Sacador e instante do recebimento permanecem
imutáveis no mapeamento e sem setters. Métodos explícitos protegem as transições
do processamento. As colunas de Duplicata são mapeadas sem atualização.
A habilitação cadastral local é reavaliada durante a execução. O período operacional
é conferido contra a fotografia e o dia UTC do recebimento, preservando o pedido.
Não se acrescentam validações regulatórias ou proibição de título vencido.

### Identidade escritural local

A migration transacional `V8__identificador_unico_duplicata.sql` acrescenta
`iud VARCHAR(20)` à tabela `escrituradora.duplicata`. O `DEFAULT` usa a sequência
exclusiva `escrituradora.duplicata_iud_seq`, do tipo `BIGINT`, positiva, com
incremento unitário e sem ciclo. O banco completa o valor com zeros à esquerda,
por exemplo `00000000000000000001`. A sequência é associada à coluna e um
`BIGINT` positivo tem no máximo 19 dígitos. `NOT NULL`, o CHECK de 20 dígitos
ASCII e `uk_duplicata_iud` protegem a identidade na Signatária simulada.

O mesmo `DEFAULT` preenche cada duplicata histórica e gera o IUD de cada nova
duplicata no INSERT de T2. A V8 preserva os UUIDs, dados de emissão, JSONB,
timestamps, chaves estrangeiras e os processamentos existentes. Solicitações
sem duplicata persistida seguem sem IUD atribuído. A ordem do backfill não
tem significado comercial. O número é previsível e pode conter lacunas após
rollback ou falha. Seu conteúdo não representa ordem de emissão ou data.

O Hibernate 7.4 hidrata o IUD com `@Generated` na instância gerenciada após o
INSERT. A anotação `@Immutable` na classe impede essa hidratação nessa versão.
A imutabilidade é preservada nos atributos, com colunas não atualizáveis,
dados JSONB marcados como imutáveis e ausência de setters. Alterações SQL por
administradores privilegiados ficam fora dessa garantia.
Uma tentativa revertida pode consumir o valor da sequência sem deixar
duplicata ou conclusão. Após commit, o processamento referencia a mesma
duplicata pelo UUID, e consulta, replay e recuperação conservam o IUD.
Os contratos HTTP continuam usando os UUIDs. Consulte [origem documental
e limites do IUD local](escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442).

## Máquina de estados

Nível comportamento · **As-Is** · Processamento de uma Escrituração na
Signatária. As setas representam transições persistidas no PostgreSQL.
O agendamento e a validade da reserva são avaliados pelo worker.

```mermaid
stateDiagram-v2
    accTitle: Estados duráveis da Escrituração da Signatária
    direction TB
    [*] --> PENDENTE: recebimento confirmado
    PENDENTE --> EM_PROCESSAMENTO: reserva elegível
    PENDENTE --> FALHA_TECNICA: orçamento já esgotado
    EM_PROCESSAMENTO --> PENDENTE: retentativa com backoff
    EM_PROCESSAMENTO --> CONCLUIDO: efeito e conclusão
    EM_PROCESSAMENTO --> REJEITADO: rejeição de negócio
    EM_PROCESSAMENTO --> FALHA_TECNICA: erro permanente ou orçamento esgotado
    CONCLUIDO --> [*]
    REJEITADO --> [*]
    FALHA_TECNICA --> [*]
```

Um comando pendente só é elegível quando a próxima execução é anterior
ou igual ao instante de decisão. A reserva consome uma tentativa. Falha
transitória ou abandono com orçamento disponível permitem retentativa
com backoff. Uma redução de configuração também pode esgotar o orçamento
de um comando já pendente. Duplicidade comercial é uma rejeição de
negócio. Os workers de Opt-in e Agenda têm máquinas próprias, com
cercas por token e tentativa.
[ADR 0004](adr/0004-politica-temporal-da-escrituracao.md) ·
[Opt-in RDE](opt-in-rde.md) · [Agenda Online](agenda-online.md)

Estados terminais não voltam à fila. Uma tentativa reservada nunca é decrementada.
`ReservaExecucao(idProcessamento, tentativa)` identifica a execução. Estado, número
e expiração são conferidos sob lock. Chamadas antigas são ignoradas antes de criar
efeitos; o domínio também recusa conclusão sem reserva válida.
Rejeição e falha recebidas de uma execução também exigem reserva vigente, mesmo
que nenhuma tentativa posterior tenha sido reservada. Após a expiração, somente
a recuperação de abandono em T1 pode alterar o estado, com código RESERVA_EXPIRADA
e o mesmo orçamento já consumido. Esse código não pode ser aplicado antes da expiração.

## Transações e SQL especializado

O serviço usa `TransactionTemplate` com REQUIRES_NEW e READ COMMITTED, garantindo
limites efetivos sem depender de self-invocation de `@Transactional`. As três
transações usam o timeout configurado de execução:

1. **T1 — reserva curta:** seleciona uma linha por
   `LIMIT 1 FOR UPDATE SKIP LOCKED`, incrementa tentativas e grava estado/expiração.
   JPA não expressa SKIP LOCKED, justificando essa consulta nativa. Um trabalho
   bloqueado é ignorado em favor de outro elegível. Ao encontrar reserva abandonada,
   registra a falha daquela tentativa e agenda a próxima; não reserva outra imediatamente.
2. **T2 — execução:** bloqueia a linha por `PESSIMISTIC_WRITE`, confere a reserva,
   valida regras locais, insere Duplicata com flush e conclui com outro flush.
   Inserção e conclusão pertencem ao mesmo commit. O lock permanece até commit ou
   rollback, impedindo recuperação concorrente durante uma execução ativa.
3. **T3 — falha:** começa após rollback de T2, bloqueia a linha e verifica estado e
   número e vigência da reserva antes de rejeitar, reagendar ou finalizar. Somente as duas constraints
   comerciais conhecidas viram duplicidade de negócio. Violações de unicidade
   ou estrutura do IUD são erros técnicos permanentes na política atual, inclusive
   se uma sequência restaurada em posição incorreta provocar colisão. Nenhuma escrita continua
   dentro de uma transação PostgreSQL abortada.

Na admissão, `ServicoEscrituracao` executa a consulta inicial, o INSERT
nativo via Spring Data JPA e a leitura do vencedor na mesma transação
`READ COMMITTED`. O UUID é gerado em Java e só identifica a admissão se
o INSERT afetar uma linha. Sem inserção, a leitura seguinte por Sacador,
operação e chave recupera o vencedor. Essa leitura preserva o recibo
original e detecta mudança no conteúdo. Quando o piloto está habilitado,
somente a inserção vencedora registra a Outbox na mesma transação.
Dados e fotografia continuam gravados em JSONB. O mesmo instante de
admissão é usado em `recebido_em` e `proxima_execucao_em`.
A fonte temporal injetável da Escrituração lê `clock_timestamp()` no
PostgreSQL na transação da operação. Em T1, a varredura usa o mesmo
instante em microssegundos na seleção SQL e na decisão Java. Agendamentos
e reservas expiradas tornam-se elegíveis na igualdade. O disparo por ID
e as decisões em T2 e T3 obtêm o instante depois de bloquear a linha. T2
revalida a reserva após persistir a Duplicata, antes da conclusão.
[ADR 0004](adr/0004-politica-temporal-da-escrituracao.md) ·
[ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md)

Se T1 falha, a reserva não é presumida. Se T3 falha ou a aplicação reinicia, a reserva
durável expira e permite recuperação. Um resultado de commit incerto é reavaliado
pelo estado no banco: T3 não sobrescreve CONCLUIDO. Não prometemos exactly-once
execution; constraints e transações garantem ausência de títulos duplicados.

### Sequência atual da Escrituração

Nível comportamento · **As-Is** · Recebimento REST do Sacador e worker
interno à Signatária. T0, T1, T2 e T3 são fronteiras transacionais
distintas. As chamadas ao banco usam JDBC, diretamente ou via JPA.

```mermaid
---
config:
  sequence:
    wrap: true
    width: 100
    actorMargin: 27
    mirrorActors: false
---
sequenceDiagram
    accTitle: Recebimento e execução atual da Escrituração
    actor S as Sacador
    participant A as API<br/>Signatária
    participant P as PostgreSQL<br/>Signatária
    participant W as Agendador<br/>e worker
    S->>A: POST Escrituração Manual<br/>Bearer e chave de idempotência
    A->>P: T0 insere comando com hora do primário<br/>ou recupera recibo
    P-->>A: Commit do recebimento
    A-->>S: HTTP 202 e Location do processamento
    W->>P: T1 usa hora do primário na seleção com SKIP LOCKED
    alt Nova tentativa
        W->>P: T1 confirma reserva e tentativa
        W->>P: T2 lê a hora após o lock, valida a reserva<br/>e escreve efeito e conclusão
        alt Efeito confirmado
            P-->>W: Commit da duplicata, IUD e conclusão
        else Execução revertida
            P-->>W: Rollback de T2
            W->>P: T3 rejeita, finaliza ou reagenda
        end
    else Reserva expirada
        W->>P: T1 recupera, com backoff ou falha definitiva
        Note over P,W: Nova tentativa só em outro ciclo elegível
    end
```

[Contrato REST atual](escrituracao-manual.md#contratos-rest) ·
[ADR 0004](adr/0004-politica-temporal-da-escrituracao.md)

## Retentativas e recuperação

Falhas Spring/JDBC reconhecidamente transitórias/recuperáveis, timeout e SQLStates
de conexão (classe 08), serialização (40001) e deadlock (40P01) recebem retry limitado.
Falhas permanentes ou não classificadas finalizam como ERRO_TECNICO, sem retry cego.
Rejeições de negócio terminam na tentativa atual e não agendam outras tentativas.

O terceiro erro técnico transitório ou abandono encerra o processamento.
Nenhuma transação permanece aberta durante backoff. Na recuperação, a espera conta
da detecção do abandono. O orçamento já reservado não é devolvido nem após reinício.

Prefixo: `signataria.escrituracao.processamento`.

| Propriedade | Padrão | Uso |
|---|---|---|
| `habilitado` | `false` | Habilitação explícita do agendador |
| `polling` | `1s` | Fixed delay entre ciclos |
| `maximo-tentativas` | `3` | Pode reduzir para 1 ou 2; nunca ultrapassa 3 |
| `espera-segunda-tentativa` | `5s` | Após a primeira falha técnica |
| `espera-terceira-tentativa` | `30s` | Após a segunda falha técnica |
| `duracao-reserva` | `60s` | Validade da reserva persistida |
| `timeout-execucao` | `10s` | Timeout transacional, em segundos inteiros |

Intervalos devem ser positivos. A reserva deve durar mais que o timeout.
A duração da reserva e as duas esperas precisam ser múltiplos inteiros de
microssegundo, pois determinam prazos persistidos no PostgreSQL.
Configuração inválida impede inicialização. Para habilitar localmente, mescle este
bloco com a chave `signataria` no arquivo local do Worker:

```yaml
signataria:
  escrituracao:
    processamento:
      habilitado: true
```

Também é possível passar `--signataria.escrituracao.processamento.habilitado=true`
nos argumentos de `:duplicata-escritural-signataria-worker:bootRun`. Habilitar
processa também pedidos PENDENTE anteriores.
Os testes de integração desabilitam explicitamente o agendamento; os testes do
agendador usam um coordenador substituto e sincronização por latch.

<a name="sequência-planejada-com-kafka"></a>

## Piloto com Kafka

Nível comportamento · **As-Is no piloto local** · A API recebe o comando por REST
e o Worker executa o relay e o consumidor em outra JVM. Com o piloto habilitado,
somente um comando novo recebe Outbox na admissão. O estado durável fica no
PostgreSQL e o disparo passa pelo Kafka interno.

```mermaid
---
config:
  sequence:
    wrap: true
    width: 100
    actorMargin: 24
    mirrorActors: false
---
sequenceDiagram
    accTitle: Piloto de Escrituração com Transactional Outbox e Kafka
    actor S as Sacador
    participant A as API<br/>Signatária
    participant P as PostgreSQL<br/>e Outbox
    participant R as Relay<br/>Signatária
    participant K as Kafka<br/>Signatária
    participant W as Worker<br/>Signatária
    S->>A: POST Escrituração Manual
    A->>P: T0 insere comando novo via Spring Data JPA<br/>e registra Outbox via JDBC na mesma transação
    P-->>A: Commit
    A-->>S: HTTP 202 e Location
    R->>P: Reserva uma linha com hora do primário e confirma a transação
    R->>K: Publica disparo por referência do processamento
    K-->>R: ACK do broker
    R->>P: Nova transação bloqueia a linha, lê o tempo<br/>e confirma sob o token vigente
    Note over R,K: Queda após ACK e antes da marcação<br/>pode republicar
    K->>W: Entrega disparo ou redelivery
    alt Disparo válido
        W->>P: Reserva por ID e valida elegibilidade
        W->>P: Processa pelas transações da Escrituração
        P-->>W: Efeito confirmado ou trabalho coberto pela recuperação
        W->>K: Confirma offset
    else Disparo inválido, incompatível ou sem processamento correspondente
        W->>K: Publica diagnóstico sanitizado na DLT
        K-->>W: ACK da DLT
        W->>K: Confirma offset
    end
    Note over K,W: Queda entre commit e offset<br/>pode causar redelivery
    W->>P: Varre trabalho elegível e reservas expiradas
```

Na reentrega, o worker relê o estado. Comandos terminais ou já cobertos
pela recuperação não recebem uma nova tentativa apenas por causa da
mensagem. A varredura PostgreSQL permanece capaz de recuperar comandos
mesmo com atraso ou indisponibilidade do disparo. Uma DLT trata mensagens
inválidas ou incompatíveis. [ADR 0005](adr/0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0006](adr/0006-publicacao-duravel-e-idempotencia.md)

A varredura usa agendador próprio. O relay drena em lotes em outro
agendador, com um envio em voo e espera limitada pelo ACK. Falha de envio
encerra o ciclo e a reserva expira em 30 segundos. O expurgo remove apenas
linhas com publicação confirmada fora da janela de retenção. Um backlog
pendente pode crescer durante indisponibilidade prolongada. O recebimento
REST segue disponível enquanto o PostgreSQL estiver apto.

O relay usa a fonte temporal PostgreSQL na reserva, na confirmação,
no expurgo e na amostragem da idade das pendências. A reserva confirma
antes do envio. Após o ACK, uma transação curta bloqueia a linha e só
então lê o tempo. A confirmação exige o mesmo token, publicação pendente
e reserva vigente. Uma falha da fonte temporal interrompe o ciclo e a
recuperação pode republicar com o mesmo ID. O corte operacional em
múltiplas JVMs é conjunto com a Escrituração. Antes de ativá-lo, pausar
os produtores e consumidores envolvidos, drenar o envio em voo,
verificar as reservas pendentes e retomar sob a mesma fonte.
[ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md)
[Ambiente local](../infra/local/README.md#piloto-kafka-da-escrituração) ·
[Observabilidade da Outbox](observabilidade.md#piloto-kafka-da-escrituração)

## Resultado REST e diagnóstico

O POST preserva a representação original de recebimento com status PENDENTE,
inclusive em repetições após conclusão ou falha. O GET informa o estado atual.
Exemplo de conclusão (UUIDs ilustrativos, não oficiais):

```json
{
  "idProcessamento": "e191f444-70ca-42f7-9b07-7c4dba59e8f6",
  "status": "CONCLUIDO",
  "recebidoEm": "2026-11-12T15:00:00Z",
  "idDuplicata": "1b7d4cef-171e-4a91-b52e-eeb8ced7b2f9",
  "escrituradaEm": "2026-11-12T15:00:01Z",
  "finalizadoEm": "2026-11-12T15:00:01Z"
}
```

Exemplo de rejeição:

```json
{
  "idProcessamento": "12fa4baf-179d-450b-882f-d9f551af8e91",
  "status": "REJEITADO",
  "recebidoEm": "2026-11-12T15:01:00Z",
  "finalizadoEm": "2026-11-12T15:01:01Z",
  "codigo": "DUPLICATA_JA_ESCRITURADA",
  "motivo": "Título já escriturado neste simulador"
}
```

Códigos de negócio: `DUPLICATA_JA_ESCRITURADA`, `SACADOR_NAO_HABILITADO`,
`SOLICITACAO_INVALIDA`. Códigos técnicos: `FALHA_TRANSITORIA`, `RESERVA_EXPIRADA`,
`TENTATIVAS_ESGOTADAS`, `ERRO_TECNICO`. O código técnico terminal preserva a categoria
da última falha; `tentativas` no banco registra o orçamento consumido. A API não
expõe esse contador nem diagnósticos intermediários.

Somente códigos e mensagens previamente definidos são persistidos/retornados.
Os logs próprios contêm ID técnico, tentativa e código, sem payload ou exceção.
O logger de erros JDBC do Hibernate fica habilitado em WARN, com saída exclusiva
configurada no Logback. Preserva o resumo numérico de ErrorCode/SQLState do Hibernate
e substitui demais mensagens por texto fixo, sem stack traces nem propagação para
o appender geral. Assim, erros de persistência mantêm diagnóstico técnico sem expor
valores de chaves comerciais. A lista permitida depende do formato HHH000247 da
versão atual e é coberta por testes com falhas reais do PostgreSQL; uma mudança
de formato omite os detalhes por padrão. Falhas de coordenação recebem mensagem genérica e segura.
Não há mudança de autenticação, de isolamento por Sacador ou dos códigos HTTP existentes.

## Verificação e limitações

Testes PostgreSQL/Testcontainers exercitam unicidades, disputa de consumidores,
SKIP LOCKED, rollback após INSERT real, backoff, esgotamento, reservas abandonadas,
execuções antigas, idempotência e consulta autorizada dos estados terminais.
Triggers no banco descartável injetam falhas determinísticas e uma fonte temporal controlável
governa agendamento e expiração, sem Thread.sleep.

O teste incremental aplica V1, insere um pedido e aplica V2 preservando conteúdo e
checksum. O teste de persistência JPA também lê o formato JSON anterior.
Na evolução para V8, Flyway e JDBC verificam os schemas históricos. Os contextos
Spring exercitam o schema V8 com validação JPA habilitada. Os testes conferem
hidratação após INSERT, concorrência, rollback, preservação dos dados históricos,
reaplicação sem efeitos e estabilidade do IUD após reinício.

Limitações deliberadas:

* Cada instância trata no máximo um trabalho por ciclo; execução e recuperação
  acrescentam tempo ao fixed delay. Não existe meta de vazão nem drenagem em lote.
* A separação de API e Worker depende da validação integral do
  [ADR 0010](adr/0010-autoridade-temporal-distribuida-da-signataria.md).
* O timeout transacional limita operações de banco; não é interrupção forçada de
  código Java arbitrário. O caminho atual executa apenas validações locais e persistência.
* Não há reprocessamento administrativo, retenção ou remoção automática. Falhas
  permanentes exigem investigação e decisão explícita posterior.
* A V2 altera a constraint de estado. A aplicação da Entrega 1 deve ser encerrada
  antes de habilitar processadores da Entrega 2, pois seu enum conhece só PENDENTE.

A Entrega 4.2 acrescenta uma Observation por execução reservada e logs/contadores
de transições somente após commit. O ID técnico do processamento correlaciona
recebimento e worker; o trace HTTP não é persistido nem continuado pelo agendador.
Reservas, concorrência, backoff e transações T1/T2/T3 são preservados.
Consulte [sinais e testes de rollback](observabilidade.md#processamento-assíncrono).

Comandos de validação na raiz:

```powershell
.\gradlew.bat projects
.\gradlew.bat clean build
git diff --check
git status --short
```
