# Architecture Decision Records

- ADR 0001 — Base de Controle e escrituração assíncrona
- ADR 0002 — Intermediação e fronteiras de interoperabilidade
- [ADR 0003 — Consolidação dos papéis de Escrituração e Registro na Signatária simulada](0003-consolidacao-papeis-signataria.md) — Aceito. Renomeação, Escrituração local e integração HTTP com o Banco DUP implementadas.

Os ADRs registram decisões no contexto em que foram tomadas; seus nomes e diagramas históricos foram preservados. Eles não são um inventário de funcionalidades implementadas. O estado atual e a arquitetura planejada estão descritos no [AGENTS.md](../../AGENTS.md#4-estado-atual-e-arquitetura-planejada).

O ADR 0003 aceita a alternativa B, que renomeia `duplicata-escritural-escrituradora-api` para `duplicata-escritural-signataria-api`. A implementação preservou um único executável, as fronteiras do ADR 0002 e os identificadores de persistência e infraestrutura. A Escrituração tem recebimento durável, consulta e processamento assíncrono com criação de Duplicata local. O Banco DUP consulta a Signatária pela porta `GatewayRegistradora`, com autorização local simulada. O IUD, o Registro regulatório e a Interoperabilidade permanecem planejados. A integração com uma única infraestrutura contratada é uma simplificação da primeira versão. O conteúdo dos ADRs 0001, 0002 e 0003 permanece inalterado como registro histórico.
