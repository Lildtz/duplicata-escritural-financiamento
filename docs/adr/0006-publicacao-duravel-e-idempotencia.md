# ADR 0006 — Publicação durável, processamento e idempotência

**Status:** Aceito — piloto local integrado à `main` pelo [PR #24](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/24), no merge `9e1993c`. A evolução temporal segue o ADR 0010.

**Data:** 2026-12-09

**Escopo:** Primeiro fluxo Kafka interno da Signatária

## 1. Contexto

A Escrituração já possui recebimento durável, reserva, retentativas,
recuperação, idempotência e resultado consultável. É o primeiro caso em que
um comando Kafka tem um consumidor concreto e efeito verificável sem
alterar o contrato REST.

## 2. Problema

O disparo pelo broker deve sobreviver a falhas entre a aceitação do comando
e a publicação. A reentrega precisa preservar o efeito único no banco e
uma única política de tentativas de negócio.

## 3. Alternativas consideradas

- **A — Manter apenas a fila atual ou publicar fatos para consumidores futuros.**
  A fila é uma via de recuperação válida. Um evento de fato exige consumidor
  concretamente identificado.
- **B — Disparar o worker pelo Kafka com Transactional Outbox.** Preserva a
  autoridade PostgreSQL. Polling da Outbox dá um primeiro fluxo simples e
  verificável. Publicação direta ou apenas após commit deixa uma janela de
  perda ou inconsistência. CDC é uma opção posterior de operação do relay.
- **C — Transferir a coordenação principal ao Kafka.** Exigiria redesenhar
  elegibilidade, trabalho futuro e recuperação após rebalanceamento, além
  de preservar o estado de negócio e as transações PostgreSQL.

## 4. Decisão

Adotar **B** na Escrituração da Signatária. Persistir o comando novo e seu
registro de Outbox na mesma transação. Repetições pelo mesmo critério de
idempotência mantêm o recibo existente. O relay por polling reserva lotes
limitados e publica fora da transação de reserva. Após o ACK do Kafka,
marca a publicação confirmada sob o fencing da reserva. Uma queda entre
o ACK e a marcação pode gerar nova publicação com a mesma identidade.

O consumer reserva o processamento por ID e usa a máquina de estados,
o fencing e as constraints da Escrituração. Confirma o offset após o efeito
ou reagendamento durável. Um comando terminal ou já coberto pela
recuperação pode ter o offset confirmado depois de verificar o estado
autoritativo. Se não for possível confirmar esse estado, mantém o offset
pendente. O PostgreSQL continua como autoridade de estado e de
retentativas de negócio. A varredura PostgreSQL encontra trabalho vencido
e recupera reservas expiradas.

A entrega é **at-least-once**. Redelivery e duplicidade de publicação são
esperadas e precisam ser seguras. Kafka por si só não garante exactly-once
dos efeitos no PostgreSQL. Uma Inbox adicional depende de um efeito de
consumo que o estado existente não consiga proteger. Uma DLT atende
mensagens inválidas ou incompatíveis, com diagnóstico seguro e replay
controlado.

A primeira mensagem candidata é **`ExecutarEscrituracao` v1**. A mensagem
leva apenas referências opacas e metadados necessários. Identidade estável,
particionamento, envelope e campos finais serão definidos no piloto.
Fotografias financeiras, documentos e credenciais permanecem fora da
mensagem e da DLT.

### Implementação do piloto

O tópico interno `signataria.escrituracao.executar.v1` carrega
`tipo`, `versao` e `idProcessamento`. O UUID público do processamento é
a chave e a identidade estável do disparo inicial. A inserção vencedora
de `INSERT … ON CONFLICT` registra o processamento e a Outbox na mesma
transação `READ COMMITTED`. Na implementação inicial, o JDBC retornava
o UUID inserido. O repositório Spring Data JPA agora executa o mesmo SQL
nativo e retorna a quantidade de linhas afetadas. A contagem de uma linha
permite registrar a Outbox com o UUID gerado em Java. A contagem zero
preserva a leitura do vencedor sem registrar outra Outbox. A varredura
PostgreSQL continua obrigatória com Kafka ativo.
O piloto integrado originalmente operava no perfil `local` em uma única JVM da
Signatária e usava o `Clock` do ADR 0004. A decisão complementar do
[ADR 0007](0007-topologia-operacional-api-worker.md#7-decisão-complementar--dois-executáveis-da-signatária)
separa a admissão na API do relay, consumidor e varredura no Worker. O
[ADR 0010](0010-autoridade-temporal-distribuida-da-signataria.md) define
o corte conjunto de Escrituração e Outbox para a autoridade PostgreSQL.
No incremento do relay, reserva, confirmação, expurgo e idade das
pendências usam essa fonte. A confirmação captura o instante após
bloquear a linha da Outbox, em uma transação iniciada após o ACK.

O relay reserva um registro por vez por 30 segundos, publica fora da
transação e confirma o ACK sob o token vigente. O ciclo usa um envio em
voo, até 16 mensagens por padrão, e encerra na primeira falha. O expurgo
em lotes remove somente publicações confirmadas com pelo menos sete dias,
por padrão. A Outbox conserva pendências durante a indisponibilidade
do broker. O estado PostgreSQL determina a elegibilidade e a tentativa.
A confirmação do offset exige retorno confirmável do processamento ou
ACK da DLT, que contém o código do diagnóstico, a partição e o offset.

Ao desativar o piloto e reiniciar a Signatária, a admissão passa a gravar
somente o comando. Relay, consumidor e expurgo da Outbox ficam inativos.
A varredura PostgreSQL continua disponível com a configuração de
processamento habilitada. A reativação retoma apenas as pendências já
gravadas na Outbox, respeitando reservas em vigor. Comandos admitidos
antes da ativação ou durante a desativação seguem pela varredura.
Um reenvio idempotente mantém o recibo existente e também não gera
publicação retroativa.

## 5. Consequências e revisão futura

O desenho permite testar publicação, efeitos e recuperações reais sem
mudar o contrato externo. Acrescenta operação de broker, relay, backlog,
retenção e monitoramento. O piloto pode ser desativado com a fila
PostgreSQL ainda apta a processar comandos. Backpressure, prazo de reserva
do relay, retenção e compatibilidade de versões precisam de critérios
de aceite.

CDC/Debezium, Schema Registry e Retry Topics ficam fora do piloto inicial.
Seu uso, bem como a extensão para outro processamento, exige revisão
arquitetural específica.

[ADR 0004](0004-politica-temporal-da-escrituracao.md) ·
[ADR 0005](0005-independencia-institucional-e-mensageria-interna.md) ·
[Sequência do piloto](../processamento-assincrono-escrituracao.md#piloto-com-kafka)

Registro original do commit local `eb4153dcd5b9b7a3c0f0ff298819f3c8197d4474`, na branch `feat/consultas-carteira-rde`.
