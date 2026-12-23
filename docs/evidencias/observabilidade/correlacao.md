# Evidência sanitizada de correlação

Recorte dos arquivos `spans.jsonl` produzidos pelos ensaios simulados já documentados. Cada grupo contém spans do mesmo trace. Os aliases substituem os identificadores técnicos. As relações entre os spans do grupo foram conferidas pelos campos `parentSpanId` e `spanId` dos registros originais.

| Transporte | Span | Pai | Etapa | Resultado |
|---|---|---|---|---|
| stdio | stdio-1 | Pai remoto | `mcp_servidor` | `sucesso` |
| stdio | stdio-2 | stdio-1 | `consulta` | `encontrada` |
| stdio | stdio-3 | stdio-2 | `sintese` | `gerada` |
| HTTPS | HTTPS-1 | Raiz | `turno` | `sucesso` |
| HTTPS | HTTPS-2 | HTTPS-1 | `mcp_chamada` | `sucesso` |

O recorte HTTPS cobre o cliente do agente. A continuidade até a leitura RDE no Banco DUP foi verificada pela fixture HTTPS, que compara o trace observado no banco com o da chamada MCP. No stdio, o recorte cobre o servidor e registra a existência do pai remoto informado no contexto aceito. Identificadores originais, argumentos, conteúdo regulatório e credenciais ficam fora do artefato.

[Ensaios e horários UTC](README.md) · [Correlação no ADR 0019](../../adr/0019-observabilidade-de-ia.md#incremento-2--jornadas-e-correlação)
