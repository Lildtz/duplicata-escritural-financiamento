# Architecture Decision Records

- [ADR 0001 — Base de Controle e escrituração assíncrona](0001-base-controle-e-escrituracao-assincrona.md) — Registro histórico. Escrituração assíncrona integrada. Base de Controle planejada e condicionada a caso de uso.
- [ADR 0002 — Intermediação e fronteiras de interoperabilidade](0002-intermediacao-e-fronteiras-de-interoperabilidade.md) — Aceito. Fronteira vigente entre o Banco DUP e a infraestrutura contratada. Intermediação e interoperabilidade são capacidades futuras.
- [ADR 0003 — Consolidação dos papéis de Escrituração e Registro na Signatária simulada](0003-consolidacao-papeis-signataria.md) — Aceito. Renomeação, Escrituração, integração HTTP legada e capacidades de Registro simulado integradas.

Os ADRs registram decisões no contexto em que foram tomadas, com nomes e diagramas históricos preservados. O estado de implementação está resumido neste índice e segue o [roadmap](../roadmap.md#estado-atual).

O ADR 0003 aceita a evolução de `duplicata-escritural-escrituradora-api` para `duplicata-escritural-signataria-api`. A renomeação preservou um único executável, as fronteiras do ADR 0002 e a identidade de persistência e infraestrutura. A [Escrituração durável](../processamento-assincrono-escrituracao.md) atribui [IUD simulado](../escrituracao-manual.md#identificador-único-da-duplicata--entrega-5442) desde a V8. O Registro simulado oferece [Opt-in e Opt-out](../opt-in-rde.md) e [Agenda Online](../agenda-online.md) com V9. O Banco DUP consulta uma única infraestrutura contratada via `GatewayRegistradora` pelo [contrato legado](../autorizacao-consulta.md), conforme a simplificação inicial. Registro regulatório real e interoperabilidade continuam fora do escopo implementado.
