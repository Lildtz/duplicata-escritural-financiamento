# Architecture Decision Records

- [ADR 0001 — Base de Controle e escrituração assíncrona](0001-base-controle-e-escrituracao-assincrona.md) — Registro histórico. Escrituração assíncrona integrada. Base de Controle planejada e condicionada a caso de uso.
- [ADR 0002 — Intermediação e fronteiras de interoperabilidade](0002-intermediacao-e-fronteiras-de-interoperabilidade.md) — Aceito. Fronteira vigente entre o Banco DUP e a infraestrutura contratada. Intermediação e interoperabilidade são capacidades futuras.
- [ADR 0003 — Consolidação dos papéis de Escrituração e Registro na Signatária simulada](0003-consolidacao-papeis-signataria.md) — Aceito. Renomeação, Escrituração, integração HTTP legada e capacidades de Registro simulado integradas.
- [ADR 0004 — Política temporal da Escrituração](0004-politica-temporal-da-escrituracao.md) — Aceito. Implementação integrada pelo [PR #17](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/17). A política para múltiplas JVMs é definida pelo ADR 0010.
- [ADR 0005 — Independência institucional e mensageria interna](0005-independencia-institucional-e-mensageria-interna.md) — Aceito. Fronteira vigente. Piloto Kafka interno da Escrituração da Signatária integrado à `main` pelo PR #24.
- [ADR 0006 — Publicação durável, processamento e idempotência](0006-publicacao-duravel-e-idempotencia.md) — Aceito. Piloto local integrado à `main` pelo PR #24, no merge `9e1993c`. O roadmap registra as confirmações de CI e GHCR.
- [ADR 0007 — Evolução da topologia operacional API e Worker](0007-topologia-operacional-api-worker.md) — Aceito. Separação operacional planejada. JARs independentes condicionados à revisão.
- [ADR 0008 — Imutabilidade da fotografia financeira da Agenda](0008-imutabilidade-da-fotografia-financeira-da-agenda.md) — Aceito. A 5.4.6.3 implementa a fotografia financeira imutável com V10.
- [ADR 0009 — Contrato RDE local e limites de interoperabilidade](0009-contrato-rde-local-e-limites-de-interoperabilidade.md) — Aceito. A 5.4.6.4 implementa as duas consultas HTTP do subconjunto local. Decisão complementar aprovada para a porta RDE da 5.4.7 e a jornada interna da 5.4.8.
- [ADR 0010 — Autoridade temporal distribuída da Signatária](0010-autoridade-temporal-distribuida-da-signataria.md) — Aceito em 15/12/2026. Implementação incremental. O corte operacional de Escrituração e Outbox é conjunto.

Os ADRs registram decisões no contexto em que foram tomadas, com nomes e diagramas históricos preservados. O estado de implementação está resumido neste índice e segue o [roadmap](../roadmap.md#estado-atual).

Os ADRs 0004 a 0007 foram formalizados no commit local `eb4153d` da branch `feat/consultas-carteira-rde` e aprovados em revisão. Seus registros preservam o contexto original. [Visões de arquitetura](../arquitetura.md)

O ADR 0003 aceita a evolução de `duplicata-escritural-escrituradora-api` para `duplicata-escritural-signataria-api`. A renomeação preservou um único executável, as fronteiras do ADR 0002 e a identidade de persistência e infraestrutura. A [Escrituração durável](../processamento-assincrono-escrituracao.md) atribui [IUD simulado](../escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442) desde a V8. O Registro simulado oferece [Opt-in e Opt-out](../opt-in-rde.md) e [Agenda Online](../agenda-online.md) com V9. O Banco DUP consulta uma única infraestrutura contratada via `GatewayRegistradora` pelo [contrato legado](../autorizacao-consulta.md), conforme a simplificação inicial. Registro regulatório real e interoperabilidade continuam fora do escopo implementado.
