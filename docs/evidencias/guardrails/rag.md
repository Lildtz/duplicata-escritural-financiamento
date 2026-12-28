# Evidências do catálogo e da síntese regulatória

Base `32144781393c48df3aa224b335abce861a24b150` com o diff local do incremento 3. A fixture usa notas e respostas de teste e um servidor Ollama simulado em loopback.

## Fluxos da CLI

A primeira consulta usa uma revisão com digest aprovado e exibe a síntese informativa. A segunda recebe uma resposta com uma referência fora do contexto. A fixture confirma o descarte de todas as afirmações e a preservação da evidência regulatória recuperada. A terceira consulta pede uma data fora da cobertura e se abstém. Por fim, a CLI recusa um catálogo cujo manifesto coincide com o TSV modificado, mas cujo digest difere do aprovado. Os dois últimos cenários fazem zero requisições ao Ollama.

![Transcrição com uma síntese aceita, uma síntese descartada sem perda das evidências, a abstenção por falta de cobertura e a revisão recusada.](cli-catalogo-sintese.png)

## Replay no Grafana

O recorte apresenta uma síntese gerada, uma síntese descartada e uma consulta sem cobertura. A amostra é de **23/12/2026 às 20:19:18.935 UTC**. O Grafana 13.3.1 e o `promtool` 3.13.5 retornaram os mesmos totais. A captura foi renderizada com Chrome 159.0.8154.113. A recusa do catálogo ocorre antes da consulta e consta na transcrição.

![Painel Grafana com uma síntese gerada, uma síntese descartada e uma consulta sem cobertura.](grafana-catalogo-sintese.png)

## Reprodução

O comando abaixo usa a fixture da evidência histórica do incremento 3. No incremento 4, a mesma fixture usa o catálogo fictício Zafira e acrescenta a rejeição de conteúdo incompatível. Na revisão atual, a consulta da síntese descartada retorna duas ocorrências, preservando uma síntese aceita e uma consulta sem cobertura. [Reprodução consolidada](consolidacao.md#reprodução)

Execute na raiz com Java 21 e as dependências no cache.

```powershell
$env:CI = 'true'
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$capturas = (New-Item -ItemType Directory -Path ("build/guardrails-rag-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --no-daemon -I infra/local/grafana/tests/capturas-ia.init.gradle `
    "-Dia.evidencias.diretorio=$capturas" :duplicata-escritural-regulacao-mcp:test `
    --tests '*SinteseRegulatoriaTests.evidenciaCatalogoAprovadoSinteseValidaEBloqueios'
$transcricao = Get-ChildItem $capturas -Recurse -Filter guardrails-rag.txt | Select-Object -First 1
Get-Content -Encoding utf8 $transcricao.FullName
$snapshot = (Get-ChildItem $transcricao.Directory.FullName -Recurse -Filter snapshot.openmetrics |
    Select-Object -First 1).FullName
```

Renderize ou capture a transcrição para reproduzir o recorte da CLI. Para o Grafana, importe `$snapshot` em uma TSDB descartável, selecione uma janela UTC de 60 s terminando no timestamp da amostra e use as consultas instantâneas no Grafana Explore ou em três painéis Stat temporários. [Replay de uma captura](../../observabilidade-ia.md#replay-de-uma-captura)

| Painel | PromQL | Esperado |
| --- | --- | --- |
| Síntese gerada | `ia_jornada_seconds_count{jornada="regulatoria",etapa="sintese",resultado="gerada"}` | 1 |
| Síntese descartada | `ia_jornada_seconds_count{jornada="regulatoria",etapa="sintese",resultado="indisponivel"}` | 1 na captura histórica, 2 na fixture atual |
| Consulta sem cobertura | `ia_jornada_seconds_count{jornada="regulatoria",etapa="consulta",resultado="sem_cobertura_temporal"}` | 1 |
