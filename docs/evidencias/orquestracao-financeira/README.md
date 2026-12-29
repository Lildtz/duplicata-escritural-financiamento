# Evidências da seleção automática de ferramentas

Incremento 2 do ADR 0022 sobre `7b15208ec6c187d2b2339d7b9d62b872072920ec`. Dados fictícios, agente e RDE simulados e transporte MCP HTTPS real em loopback. O cenário de Agenda inacessível usa uma recusa simulada durante a leitura do lote. [ADR 0022](../../adr/0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md)

O incremento 3 tem um painel próprio de qualidade por pedido e comparação com uma e duas ferramentas. [Avaliação da seleção automática](avaliacao.md)

O painel consolidado do piloto assistido compara a matriz completa do Terra com os 16 casos diretamente comparáveis do Luna. Exibe qualidade, consistência, bloqueios, latência e custo. [Painel consolidado e reprodução](terra-operacional-openai.md) · [Configuração do piloto](../../agente-financiamento.md#piloto-assistido-com-terra)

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
