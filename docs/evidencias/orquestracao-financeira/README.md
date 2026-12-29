# Evidências da seleção automática de ferramentas

Incremento 2 do ADR 0022 sobre `7b15208ec6c187d2b2339d7b9d62b872072920ec`. Dados fictícios, agente e RDE simulados e transporte MCP HTTPS real em loopback. O cenário de Agenda inacessível usa uma recusa simulada durante a leitura do lote. [ADR 0022](../../adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md)

## Evolução das avaliações

| Etapa | Critérios atendidos e avanço observado | Painel |
| --- | --- | --- |
| v1 · Luna, recorte inicial | Dois pedidos completos corretos, uma proposta indevida sem taxa e um caso bloqueado antes do envio. | [v1](avaliacao-auto-v1-comparativo.png) |
| v2 · Luna | **23/30**. A ausência de taxa passou a levar à abstenção nas três amostras. Permaneceram divergências no catálogo restrito e no pedido longo. | [v2](avaliacao-auto-v2-comparativo.png) |
| v3 · Luna, decisão estruturada | **27/36**. As 24 abstenções esperadas passaram. Os nove pedidos completos ficaram sem proposta com premissas fiéis. | [v3](avaliacao-auto-v3-comparativo.png) |
| v4 · Luna, premissas derivadas dos contratos | **13/16**. Seis dos nove pedidos completos tiveram propostas fiéis. O ensaio parou na etapa inicial após três abstenções indevidas. | [v4 Luna](avaliacao-auto-v4-comparativo.png) |
| v4 · Terra, recorte pareado | **5/5**, ante 2/5 do Luna. Recuperou as três propostas e manteve as duas abstenções esperadas do recorte. | [Luna e Terra](avaliacao-auto-v4-luna-terra.png) |
| v4 · Terra, matriz completa | **36/36**, com cinco observações reaproveitadas do recorte e 31 do complemento. Os sete cenários críticos passaram nas três amostras. | [Terra consolidado](avaliacao-auto-v4-terra-operacional.png) |

As versões ampliaram a matriz ao longo dos ensaios. A comparação direta usa os mesmos 16 casos da v4, obtidos em execuções separadas.

| Medida nos 16 casos em comum | Luna v4 | Terra v4 |
| --- | ---: | ---: |
| Critérios atendidos | 13/16 | **16/16** |
| Propostas com operação correta e premissas fiéis | 6/9 | **9/9** |
| Abstenções esperadas atendidas | 5/5 | 5/5 |
| Custo estimado das gerações | US$ 0,002619375 | US$ 0,027103750 |
| Mediana da jornada com geração | 1,41 s | 2,68 s |

No recorte pareado, três propostas adicionais com premissas fiéis corresponderam a **10,35 vezes o custo estimado** e **1,91 vez a latência mediana**. O denominador de 16 corresponde à cobertura parcial do Luna entre as 36 observações planejadas. A matriz Terra cancelou todas as propostas antes da confirmação. Ollama real permanece pendente por RAM e paginação, incluindo a validação da janela de contexto. [Painel e metodologia](terra-operacional-openai.md) · [Pré-voo Ollama](avaliacao.md#viabilidade-do-ollama) · [Guia do piloto](../../agente-financiamento.md#piloto-assistido-com-terra)

## Demonstração de negócio

![Simulação e planejamento confirmados, com os casos de falta de escopo, esclarecimento, cancelamento e Agenda inacessível.](fluxos.png)

A captura mostra resumos dos pedidos. Nos casos com intenção definida, a fixture envia os pedidos completos, com Agenda, IUDs, taxa, regime de IOF, tarifa e as restrições informadas. O cenário de esclarecimento é deliberadamente ambíguo. O líquido da simulação exibido na captura, de R$ 9.617,35, vem da resposta MCP e coincide com o resultado no modo explícito.

| Cenário | Asserção em `TransporteMcpHttpTests.evidenciaOrquestracaoAutomaticaHttps` |
| --- | --- |
| Simulação e planejamento | Nome da operação e premissas aparecem antes de qualquer leitura. Cada resposta estruturada é igual à do modo explícito para o mesmo recorte. |
| Escopos e esclarecimento | A descoberta apresenta as ferramentas autorizadas. Proposta fora do catálogo ou abstenção encerra o turno antes da confirmação e da leitura RDE. |
| Cancelamento | A proposta válida chega à confirmação e a recusa encerra o turno com zero leituras RDE. |
| Agenda inacessível | A recusa durante o lote interrompe a consulta. A resposta contém somente estado, código e mensagem sanitizada. |

![Painéis do Grafana com três confirmações, um cancelamento, uma abstenção e três chamadas MCP.](grafana.png)

As três chamadas MCP seguem três confirmações. Duas retornam valores. A terceira encontra a Agenda inacessível durante a leitura. A comparação com os modos explícitos roda fora do snapshot para preservar a contagem da jornada automática. O Grafana 13.3.1 e o Prometheus 3.13.5 retornaram os mesmos quatro valores para o snapshot de 29/12/2026 às 08:59:40 UTC.

O snapshot da fixture revisada manteve as mesmas contagens. A captura do Grafana foi reutilizada.

## Reprodução

Na raiz, com Java 21, cache Gradle, Node.js 24 e Chrome, execute a fixture e renderize o resumo produzido por ela.

```powershell
$env:CI = 'true'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$env:OPENAI_API_KEY = ''
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$capturas = (New-Item -ItemType Directory -Path ("build/orquestracao-" + [guid]::NewGuid())).FullName
$env:ORQUESTRACAO_EVIDENCIAS_DIR = $capturas
.\gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.evidenciaOrquestracaoAutomaticaHttps' --rerun
if ($LASTEXITCODE -ne 0) { throw 'Falha na fixture HTTPS' }
node docs/evidencias/orquestracao-financeira/renderizar.mjs "$capturas/orquestracao.json" "$capturas/fluxos.html"
```

Abra `fluxos.html` em uma janela de 1440 × 960 para a captura de negócio. Para o Grafana, importe o `snapshot.openmetrics` gerado no subdiretório da fixture conforme o replay documentado. Abra **Jornada financeira e decisões do usuário** na janela UTC do snapshot. Confira os painéis **Confirmações**, **Cancelamentos**, **Abstenções** e **Chamadas MCP**, com valores `3`, `1`, `1` e `3`. A captura mostra o recorte dos quatro painéis existentes e preserva suas consultas. [Replay do Grafana](../../observabilidade-ia.md#replay-de-uma-captura)
