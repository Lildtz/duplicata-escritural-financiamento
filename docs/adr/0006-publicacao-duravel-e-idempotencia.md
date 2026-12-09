# ADR 0006 — Publicação durável, processamento e idempotência

**Status:** Aceito — piloto planejado

**Data:** 2026-12-09

**Escopo:** Primeiro fluxo Kafka interno da Signatária

## 1. Contexto

A Escrituração já possui recebimento durável, reserva, retentativas,
recuperação, idempotência e desfecho consultável. É o primeiro caso em que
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
[Sequência planejada](../processamento-assincrono-escrituracao.md#sequência-planejada-com-kafka)

Registro original do commit local `eb4153dcd5b9b7a3c0f0ff298819f3c8197d4474`, na branch `feat/consultas-carteira-rde`.
