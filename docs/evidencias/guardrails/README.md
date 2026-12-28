# Evidências do envio externo no ADR 0020

[Capturas financeiras e replay consolidado dos guardrails](consolidacao.md)

Base `5f74e75e3fbd040f9b2dce732fe49b50fcf76563` com o diff local do incremento 2. A fixture usa dados fictícios, servidor HTTP de loopback para a OpenAI e uma sessão MCP simulada. A URL mostrada no aviso da CLI é o destino configurado no modo normal. A fixture direciona a contagem e a geração para o simulador.

## Fluxos da CLI

Dois turnos autorizam o envio com `ENVIAR`. O primeiro cancela a simulação na confirmação financeira. O segundo confirma com `SIM` e recebe `SEM_ITENS`. A retomada seguinte é recusada antes da contagem e descarta as premissas. Uma nova tentativa de retomada e uma nova sessão começam sem contexto. A fixture verifica quatro requisições no total, duas contagens e duas gerações, e uma única chamada MCP. A regressão `recusaOuEofBloqueiaTudoAntesDaContagem` isola a recusa e exige zero requisições e zero interações MCP.

![Transcrição da fixture mostrando dois turnos autorizados, cancelamento financeiro, uma simulação confirmada e recusa do envio na retomada.](cli-envio-openai.png)

## Replay no Grafana

O Grafana 13.3.1 mostra dois envios autorizados, um recusado e uma chamada MCP. O snapshot registra os totais desde o início da JVM. A amostra é de **23/12/2026 às 19:56:35.118 UTC**. As três consultas retornaram o mesmo resultado no datasource do Grafana e no `promtool` 3.13.5. A captura foi renderizada com Chrome 159.0.8154.113.

![Grafana com dois envios autorizados, um envio recusado e uma chamada MCP.](grafana-envio-openai.png)

## Reprodução

Execute a partir da raiz, com Java 21 e as dependências no cache.

```powershell
$env:CI = 'true'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:OPENAI_API_KEY = ''
$capturas = (New-Item -ItemType Directory -Path ("build/guardrails-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --no-daemon -I infra/local/grafana/tests/capturas-ia.init.gradle `
    "-Dia.evidencias.diretorio=$capturas" :duplicata-escritural-agente-financiamento:test `
    --tests '*OpenAiContratoTests.evidenciaEnvioAutorizadoRecusaRetomadaEIsolaSessoes' `
    --tests '*OpenAiContratoTests.recusaOuEofBloqueiaTudoAntesDaContagem'
$transcricao = Get-ChildItem $capturas -Recurse -Filter envio-openai.txt | Select-Object -First 1
Get-Content -Encoding utf8 $transcricao.FullName
$snapshot = (Get-ChildItem $transcricao.Directory.FullName -Recurse -Filter snapshot.openmetrics |
    Select-Object -First 1).FullName
```

Para reproduzir o recorte da CLI, renderize ou capture a transcrição exibida pelo comando. As assertivas de ordem e contagem constam nas duas fixtures. Para o Grafana, importe `$snapshot` em uma TSDB descartável conforme o guia de replay. Defina uma janela UTC de 60 s terminando no timestamp da amostra. Consulte as expressões a seguir como consultas instantâneas no Grafana Explore ou em três painéis Stat temporários. [Replay de uma captura](../../observabilidade-ia.md#replay-de-uma-captura)

| Painel | PromQL | Esperado |
| --- | --- | --- |
| Envios autorizados | `ia_jornada_seconds_count{jornada="financeira",etapa="envio_externo",resultado="autorizado"}` | 2 |
| Envios recusados | `ia_jornada_seconds_count{jornada="financeira",etapa="envio_externo",resultado="recusado"}` | 1 |
| Chamadas MCP | `ia_jornada_seconds_count{jornada="financeira",etapa="mcp_chamada"}` | 1 |
