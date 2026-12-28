# Evidências consolidadas do ADR 0020

Base `f578cec80c2175815561bc2d224c9f06665b1f82` com o diff local do incremento 4. As capturas usam somente dados fictícios e modelos simulados. Os ensaios financeiros usam MCP HTTPS com RDE simulado ou uma sessão MCP de fixture. O ensaio regulatório usa catálogo fictício e Ollama simulado em loopback.

O Grafana 13.3.1 e o Prometheus com `promtool` 3.13.5 reproduziram o snapshot HTTPS e o consolidado com amostra em **28/12/2026 às 12:44:23.982 UTC**. As nove consultas do recorte financeiro e a consulta dos guardrails retornaram vetores idênticos no `promtool`, na API do Prometheus e no datasource do Grafana. As quatro imagens foram renderizadas com Chrome 159.0.8154.113.

## Capturas do incremento 1

Em `TransporteMcpHttpTests.correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao`, o modelo simulado propõe premissas fictícias. A confirmação exibe exatamente os argumentos da chamada. A fixture confirma uma resposta `CALCULADA`, um cancelamento com taxa proposta na ausência de taxa no pedido, uma abstenção e rejeições por argumentos ou ferramenta incompatíveis. O span MCP correlaciona a única chamada de simulação à leitura no RDE simulado. As asserções proíbem confirmação nos casos rejeitados e exigem nenhuma leitura RDE antes da confirmação.

![Transcrição financeira com premissas confirmadas, cálculo, cancelamento, abstenção e proposta inválida](cli-financeiro.png)

`JornadaSimulacaoTests.descartaRespostaDeOutraAgendaAntesDeAtualizarAMemoria` confirma que somente o primeiro resultado é publicado. O segundo turno recebe uma resposta para outra Agenda, emite `RESPOSTA_MCP_INVALIDA` e descarta a memória da sessão. O snapshot correspondente registra `resposta_mcp_invalida=1` em **28/12/2026 às 12:43:57.088 UTC**.

![Transcrição da resposta incompatível, com rejeição, memória vazia e somente a resposta válida publicada](cli-resposta-incompativel.png)

O snapshot original da fixture HTTPS é importado separadamente. Na linha **Jornada financeira e decisões do usuário**, há uma confirmação positiva, um cancelamento, uma abstenção, duas rejeições antes da confirmação e uma chamada MCP.

![Grafana com uma chamada MCP confirmada e os resultados de cancelamento, abstenção e rejeição](grafana-financeiro.png)

## Replay consolidado dos guardrails

A tabela **Bloqueios por motivo** soma `ia_guardrails_bloqueios_total` por `jornada` e `motivo`. A importação alinha os contadores das fixtures ao último timestamp e usa uma label `job` exclusiva por captura somente no replay. Os valores são as contagens observadas nos testes selecionados, incluindo repetições justificadas pela matriz abaixo.

![Grafana com os dez motivos financeiros e quatro regulatórios dos guardrails](grafana-guardrails.png)

| Fixture com snapshot | Contagens esperadas |
| --- | --- |
| `TransporteMcpHttpTests.correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao` | 1 abstenção, 1 proposta inválida, 1 argumento inválido e 1 cancelamento financeiro. |
| `JornadaSimulacaoTests.retomadaInvalidaOuCanceladaNaoExecutaFerramenta` | 2 alterações de recorte, 1 abstenção, 1 argumento inválido e 1 cancelamento financeiro. |
| `JornadaSimulacaoTests.descartaRespostaDeOutraAgendaAntesDeAtualizarAMemoria` | 1 resposta MCP inválida. |
| `JornadaSimulacaoTests.recusaDerivaNosSchemasDescobertos` | 1 contrato MCP incompatível, com zero interações do modelo. |
| `OpenAiContratoTests.evidenciaEnvioAutorizadoRecusaRetomadaEIsolaSessoes` | 1 cancelamento financeiro e 1 recusa de envio. A recusa mantém o total em duas contagens e duas gerações simuladas. |
| `OpenAiContratoTests.adapterRecusaPromptSemConsentimentoEChaveNoConteudo` e `bearerMcpNoPedidoFicaForaDaOpenAi` | 1 envio sem confirmação e 2 credenciais no pedido, com zero requisições ao mock HTTP. |
| `SinteseRegulatoriaTests.evidenciaCatalogoAprovadoSinteseValidaEBloqueios` | 1 catálogo recusado, 1 data sem cobertura, 1 síntese inválida e 1 referência inválida. Os dois primeiros bloqueios ocorrem antes do Ollama. Os demais preservam as evidências recuperadas. |

Total esperado de **20 bloqueios em 14 séries**, com 16 bloqueios financeiros e quatro regulatórios.

## Reprodução

Na raiz do repositório, use Java 21, cache Gradle e as imagens do replay local. Execute em PowerShell com os seletores de modelos reais desativados. As saídas das fixtures ficam em um novo diretório em `build/`.

```powershell
$env:CI = 'true'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$env:OPENAI_API_KEY = ''
$capturas = (New-Item -ItemType Directory -Path ("build/guardrails-0020-" + [guid]::NewGuid())).FullName
$gradleIa = @('--offline', '--no-daemon', '--max-workers=2', '--console=plain',
    '-I', 'infra/local/grafana/tests/capturas-ia.init.gradle', "-Dia.evidencias.diretorio=$capturas")
& .\gradlew.bat @gradleIa `
    :duplicata-escritural-agente-financiamento:test `
    --tests '*JornadaSimulacaoTests.retomadaInvalidaOuCanceladaNaoExecutaFerramenta' `
    --tests '*JornadaSimulacaoTests.descartaRespostaDeOutraAgendaAntesDeAtualizarAMemoria' `
    --tests '*JornadaSimulacaoTests.recusaDerivaNosSchemasDescobertos' `
    --tests '*OpenAiContratoTests.evidenciaEnvioAutorizadoRecusaRetomadaEIsolaSessoes' `
    --tests '*OpenAiContratoTests.adapterRecusaPromptSemConsentimentoEChaveNoConteudo' `
    --tests '*OpenAiContratoTests.bearerMcpNoPedidoFicaForaDaOpenAi' `
    :duplicata-escritural-regulacao-mcp:test --tests '*SinteseRegulatoriaTests.evidenciaCatalogoAprovadoSinteseValidaEBloqueios' `
    :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao'
if ($LASTEXITCODE -ne 0) { throw 'As fixtures falharam' }
Get-ChildItem -LiteralPath $capturas -Recurse -Filter '*.txt'
```

Renderize `guardrails-financeiro.txt` e `resposta-incompativel.txt` para os recortes financeiros. Para o painel do incremento 1, importe o snapshot no subdiretório ao lado de `guardrails-financeiro.txt` e abra **Jornada financeira e decisões do usuário**. [Replay de uma captura](../../observabilidade-ia.md#replay-de-uma-captura)

| Sinal no snapshot HTTPS | PromQL | Esperado |
| --- | --- | --- |
| Confirmação e cancelamento financeiro | `sum by (resultado) (ia_jornada_seconds_count{jornada="financeira",etapa="confirmacao"})` | `confirmada=1`, `cancelada=1` |
| Resultados dos turnos | `sum by (resultado) (ia_jornada_seconds_count{jornada="financeira",etapa="turno"})` | `sucesso=1`, `cancelada=1`, `abstencao=1`, `rejeitada=2` |
| Chamada financeira | `sum(ia_jornada_seconds_count{jornada="financeira",etapa="mcp_chamada"})` | 1 |

Para o painel do incremento 4, extraia somente a família de métricas do painel e preserve uma série por captura. Alinhe as amostras ao último timestamp para que a consulta instantânea reúna toda a suíte sem depender da duração do build.

```powershell
$origens = @(Get-ChildItem -LiteralPath $capturas -Recurse -Filter snapshot.openmetrics | Sort-Object FullName)
if ($origens.Count -ne 12) { throw "Esperados 12 snapshots, obtidos $($origens.Count)" }
$invariante = [Globalization.CultureInfo]::InvariantCulture
$padrao = '^(ia_guardrails_bloqueios_total\{jornada="(?:financeira|regulatoria)",motivo="[a-z_]+")\} ([0-9.]+) ([0-9.]+)$'
$amostras = for ($i = 0; $i -lt $origens.Count; $i++) {
    foreach ($linha in (Get-Content -LiteralPath $origens[$i].FullName)) {
        if ($linha -match $padrao) {
            [pscustomobject]@{
                Serie = ('{0},job="fixture-{1}"}} {2}' -f $Matches[1], ($i + 1), $Matches[2])
                Instante = [decimal]::Parse($Matches[3], $invariante)
            }
        }
    }
}
$instante = ($amostras | Sort-Object Instante | Select-Object -Last 1).Instante.ToString($invariante)
$series = $amostras | ForEach-Object { "$($_.Serie) $instante" }
$snapshot = Join-Path $capturas 'bloqueios-consolidados.openmetrics'
[IO.File]::WriteAllText($snapshot, ((@('# TYPE ia_guardrails_bloqueios counter') + $series + '# EOF') -join "`n") + "`n")
```

Importe `$snapshot` em uma TSDB nova, abra **Guardrails de IA** no mesmo dashboard e selecione uma janela UTC de 60 s terminando no timestamp da amostra. Confira `sum by (jornada, motivo) (ia_guardrails_bloqueios_total)` no `promtool` e no datasource do Grafana. [Replay de uma captura](../../observabilidade-ia.md#replay-de-uma-captura)

As regressões de decisão, cardinalidade, dados sensíveis e falha do registry são executadas no build completo. A consulta do Grafana é coberta pelo `indicadores.test.yml` do check **Build e testes**, incluindo agregação entre origens e ausência de amostras. [Observabilidade de IA](../../observabilidade-ia.md#motivos-de-bloqueio) · [Workflow de CI](../../../.github/workflows/ci.yml)

Em 28/12/2026, `.\gradlew.bat --offline clean build --no-daemon --console=plain --max-workers=1` concluiu com 1.529 testes aprovados, conforme os relatórios JUnit. Os oito casos de `promtool test rules` e o `actionlint 1.7.12` passaram na validação local do check. O check passou na CI pós-merge do [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68). [Registro de integração](../../adr/0020-seguranca-e-guardrails-de-ia.md#integração-e-publicação)
