# ADR 0005 — Independência institucional e mensageria interna

**Status:** Aceito — fronteira vigente, mensageria planejada

**Data:** 2026-12-09

**Escopo:** Banco DUP e Signatária simulada

## 1. Contexto

O [ADR 0003](0003-consolidacao-papeis-signataria.md) trata a Signatária como
infraestrutura externa ao Banco DUP. A integração implementada usa o
contrato REST legado local. O adapter RDE do Banco DUP está planejado.

## 2. Problema

A adoção de mensageria precisa preservar a independência das instituições
e a autoridade das decisões de autorização.

## 3. Alternativas consideradas

- **A — Mensageria interna independente.** Cada instituição controla seus
  contratos, estado e infraestrutura. A comunicação externa usa a fronteira
  aprovada.
- **B — Infraestrutura ou tópicos compartilhados.** Reduz a montagem
  inicial, mas acopla contratos internos, disponibilidade, credenciais
  e operação de duas instituições independentes.

## 4. Decisão

Adotar **A**. Banco DUP e Signatária controlam suas implementações,
modelos de domínio, persistência, infraestrutura, processamentos e
ciclos de implantação. A comunicação interinstitucional ocorre apenas
pelos contratos externos aprovados. No escopo atual da RDE, o mecanismo
previsto é REST/HTTPS.

Kafka é exclusivamente interno a cada instituição. É proibido compartilhar
tópicos, clusters Kafka, bancos de dados, Outbox, Inbox ou modelos de
domínio entre instituições. Produtores e consumidores acessam somente a
mensageria da própria instituição. Um comando interno pode acionar o
adapter da instituição para uma chamada REST externa.

A autorização vigente continua sob a autoridade transacional da
Signatária. Eventos eventualmente consistentes podem informar outros
fluxos internos. Eles não autorizam acesso à Agenda nem substituem a
revalidação protegida do Opt-in original.

## 5. Consequências e revisão futura

Cada instituição pode evoluir internamente sem obrigar a outra a adotar
Kafka ou a mesma topologia. A separação exige infraestrutura, segurança e
observabilidade próprias quando houver um caso Kafka em ambas. O piloto
da Signatária independe de infraestrutura Kafka no Banco DUP.

Um mecanismo externo adicional exige contrato público aplicável e
aprovação explícita. A decisão descreve a plataforma simulada. A
infraestrutura interna de registradoras reais permanece fora dessa
afirmação.

[Visões de arquitetura](../arquitetura.md) ·
[ADR 0006](0006-publicacao-duravel-e-idempotencia.md)

Registro original do commit local `eb4153dcd5b9b7a3c0f0ff298819f3c8197d4474`, na branch `feat/consultas-carteira-rde`.
