# Architecture Decision Records

- [ADR 0001 — Base de Controle e escrituração assíncrona](0001-base-controle-e-escrituracao-assincrona.md)
- [ADR 0002 — Intermediação e fronteiras de interoperabilidade](0002-intermediacao-e-fronteiras-de-interoperabilidade.md)
- [ADR 0003 — Consolidação dos papéis de Escrituração e Registro na Signatária simulada](0003-consolidacao-papeis-signataria.md) — Aceito. Renomeação, Escrituração local e integração HTTP com o Banco DUP implementadas.
- [ADR 0004 — Política temporal da Escrituração](0004-politica-temporal-da-escrituracao.md) — Aceito. Correção pendente de implementação e de autorização para início.
- [ADR 0005 — Independência institucional e mensageria interna](0005-independencia-institucional-e-mensageria-interna.md) — Aceito. Fronteira vigente, Kafka interno planejado.
- [ADR 0006 — Publicação durável, processamento e idempotência](0006-publicacao-duravel-e-idempotencia.md) — Aceito. Piloto de Escrituração com Kafka e Outbox planejado.
- [ADR 0007 — Evolução da topologia operacional API e Worker](0007-topologia-operacional-api-worker.md) — Aceito. Separação por papéis planejada. JARs distintos e decomposição condicionados à revisão.

Os ADRs registram decisões no contexto em que foram tomadas. O status
**Aceito** formaliza a decisão arquitetural. As visões da
[arquitetura](../arquitetura.md) e o [roadmap](../roadmap.md) identificam
o que está implementado, planejado ou condicionado a nova aprovação.

O ADR 0003 registra a renomeação da Signatária e a consolidação de suas
capacidades em um executável, preservando as fronteiras do ADR 0002.
Os ADRs 0004 a 0007 complementam essa decisão no escopo temporal e
operacional. Os ADRs 0001 a 0003 permanecem como registros históricos.
