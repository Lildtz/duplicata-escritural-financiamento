# Observabilidade de IA no Grafana

O painel **Banco DUP — Observabilidade de IA** é provisionado na pasta **Duplicata local** e usa o datasource existente `duplicata-prometheus`. Ele mostra latência média, tentativas e resultados da inferência, tokens reportados, custo estimado, bloqueios de orçamento, etapas MCP, decisões do usuário e resultados do RAG.

As métricas são totais da JVM desde o início da execução. Selecione uma janela UTC que termine no timestamp da amostra importada. Cada painel avalia uma consulta instantânea no fim da janela. A latência média divide a soma pela contagem da mesma operação ou etapa. Os painéis mantêm **Sem dados** quando a captura não contém a série. Custo estimado só existe quando o adapter contabiliza uso OpenAI. O tempo da confirmação inclui a espera do usuário, excluída do prazo ativo da simulação.

A entrega está integrada à `main` pelo [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66). Consulte as [capturas do ensaio simulado](evidencias/observabilidade/README.md), a [correlação sanitizada](evidencias/observabilidade/correlacao.md) e a [semântica dos sinais](adr/0019-observabilidade-de-ia.md).

[Glossário do projeto](glossario.md)

## Reprodução dos cenários

Na raiz do repositório, com Java 21, as dependências Gradle no cache e os executáveis de negócio parados, execute em PowerShell. As três fixtures reutilizam modelos simulados, dados fictícios e endpoints de loopback. O primeiro recorte simula o contrato OpenAI e calcula uma estimativa sobre os tokens reportados pelo simulador, com custo faturado zero.

```powershell
$env:CI = 'true'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$capturas = (New-Item -ItemType Directory -Path ("build/ia-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))).FullName
$gradleIa = @('--offline', '--no-daemon', '--max-workers=1', '-Dorg.gradle.jvmargs=-Xmx384m',
    '-I', 'infra/local/grafana/tests/capturas-ia.init.gradle', "-Dia.evidencias.diretorio=$capturas")
& .\gradlew.bat @gradleIa `
    :duplicata-escritural-agente-financiamento:test --tests '*OpenAiContratoTests.reservaQuatroParesDeTentativasERecusaRepeticaoAntesDaContagem' `
    :duplicata-escritural-regulacao-mcp:test --tests '*RegulacaoStdioTests.usaRecuperacaoESinteseSimuladasEPreservaFichasEmFalhaPeloStdio' `
    :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.correlacionaTurnoConfirmadoComBancoESinalizaCancelamentoEAbstencao'
Get-ChildItem -LiteralPath $capturas -Recurse -Filter snapshot.openmetrics
```

O init script limita a JVM de testes a 320 MiB de heap e mantém as saídas das fixtures em `build/`. A CI continua desativando a coleta nas entradas normais das CLIs. As fixtures selecionadas acionam a captura explicitamente. Execute os testes antes de iniciar o replay e mantenha apenas um Prometheus e um Grafana de evidência ativos por vez.

| Recorte | Fixture | Identificação do arquivo |
|---|---|---|
| Inferência e orçamento | Responses local com contagem, geração e recusas por orçamento | Contém `ia_orcamento_bloqueios_total` |
| Jornada financeira | MCP HTTPS real da fixture com modelo e RDE simulados | Contém `jornada="financeira"` |
| Recuperação e síntese | MCP stdio do regulatório com Ollama simulado | Contém `ia_recuperacao_fichas_count` |

## Replay de uma captura

Use um volume vazio por snapshot. O replay usa as versões e os arquivos de provisionamento do Compose local, com serviços descartáveis, portas de loopback diferentes e configuração Prometheus sem scrapes. O volume operacional do Compose fica separado. O Grafana de evidência permite visualização anônima exclusivamente nessa instância descartável com dados fictícios, sem criação de administrador. Mantenha a configuração de acesso do [Grafana operacional local](../infra/local/README.md#grafana--entrega-443).

Preencha `$snapshot` com o caminho absoluto de um dos arquivos produzidos. Nas execuções seguintes, selecione outro arquivo e use novos nomes de rede e volume.

```powershell
$rede = 'duplicata-ia-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$prom = "$rede-prometheus"
$graf = "$rede-grafana"
$volume = "$rede-tsdb"
$infraGrafana = (Resolve-Path 'infra/local/grafana').Path
$config = Join-Path $capturas 'prometheus-replay.yml'
[IO.File]::WriteAllText($config, "scrape_configs: []`n")
$timestamp = ((Get-Content -LiteralPath $snapshot | Where-Object { $_ -like 'ia_*' } | Select-Object -First 1) -split ' ')[-1]
docker network create $rede
docker volume create $volume
docker run --rm --pull never --network none --memory 128m `
    --mount "type=bind,source=$snapshot,target=/snapshot.openmetrics,readonly" `
    --mount "type=volume,source=$volume,target=/prometheus" `
    --entrypoint /bin/promtool prom/prometheus:v3.13.5 `
    tsdb create-blocks-from openmetrics /snapshot.openmetrics /prometheus
docker run -d --pull never --memory 128m --name $prom --network $rede --network-alias prometheus `
    --publish 127.0.0.1:19090:9090 `
    --mount "type=bind,source=$config,target=/etc/prometheus/prometheus.yml,readonly" `
    --mount "type=volume,source=$volume,target=/prometheus" prom/prometheus:v3.13.5 `
    --config.file=/etc/prometheus/prometheus.yml --storage.tsdb.path=/prometheus --storage.tsdb.retention.time=365d
docker run -d --pull never --memory 320m --cpus 2 --name $graf --network $rede --publish 127.0.0.1:13000:3000 `
    --mount "type=bind,source=$infraGrafana/provisioning,target=/etc/grafana/provisioning,readonly" `
    --mount "type=bind,source=$infraGrafana/dashboards,target=/var/lib/grafana/dashboards,readonly" `
    -e GF_AUTH_ANONYMOUS_ENABLED=true -e GF_AUTH_ANONYMOUS_ORG_ROLE=Viewer `
    -e GF_AUTH_DISABLE_LOGIN_FORM=true -e GF_SECURITY_DISABLE_INITIAL_ADMIN_CREATION=true `
    -e GF_USERS_ALLOW_SIGN_UP=false -e GF_ANALYTICS_REPORTING_ENABLED=false `
    -e GF_ANALYTICS_CHECK_FOR_UPDATES=false -e GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES=false `
    -e GF_PLUGINS_PREINSTALL_DISABLED=true grafana/grafana:13.3.1
```

Abra o endereço impresso abaixo no navegador. O painel usa UTC. Abra a seção correspondente ao recorte. As outras seções começam recolhidas para limitar as consultas do navegador.

```powershell
$ate = [long]([decimal]::Parse($timestamp, [Globalization.CultureInfo]::InvariantCulture) * 1000)
"http://127.0.0.1:13000/d/duplicata-observabilidade-ia?orgId=1&kiosk&from=$($ate - 60000)&to=$ate"
```

Aguarde os serviços responderem em `/api/v1/status/buildinfo` do Prometheus e `/api/health` do Grafana. Confira as consultas do JSON provisionado com o `promtool` e a API do datasource do Grafana. As duas leituras devem devolver os mesmos vetores no timestamp da captura, inclusive vetores vazios. O exemplo preserva as aspas das labels no Windows PowerShell e no PowerShell 7.

```powershell
$dashboard = Get-Content -Raw "$infraGrafana/dashboards/observabilidade-ia.json" | ConvertFrom-Json
foreach ($alvo in $dashboard.panels.panels.targets | Where-Object { $_.expr }) {
    $expressaoCli = if ($PSVersionTable.PSVersion.Major -lt 7) { $alvo.expr.Replace('"', '\"') } else { $alvo.expr }
    docker exec $prom /bin/promtool query instant --format=json "--time=$timestamp" http://localhost:9090 $expressaoCli
    $expr = [Uri]::EscapeDataString($alvo.expr)
    $leitura = Invoke-RestMethod "http://127.0.0.1:13000/api/datasources/proxy/uid/duplicata-prometheus/api/v1/query?time=$timestamp&query=$expr"
    $leitura.data.result | ConvertTo-Json -Depth 6
}
```

Ao terminar o recorte, pare e remova apenas os dois containers descartáveis deste replay. A limpeza do volume de evidência é opcional e só se aplica ao nome recém-criado em `$volume`.

```powershell
docker stop $graf $prom
docker rm $graf $prom
docker network rm $rede
```
