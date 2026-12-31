# Observabilidade de IA no Grafana

O painel **Banco DUP — Observabilidade de IA** é provisionado na pasta **Duplicata local** e usa o datasource existente `duplicata-prometheus`. Ele mostra latência média, tentativas e resultados da inferência, tokens reportados, custo estimado, bloqueios de orçamento, etapas MCP, decisões do usuário, resultados do RAG e motivos de bloqueio dos guardrails.

As métricas são totais da JVM desde o início da execução. Selecione uma janela UTC que termine no timestamp da amostra importada. Cada painel avalia uma consulta instantânea no fim da janela. A latência média divide a soma pela contagem da mesma operação ou etapa. Os painéis mantêm **Sem dados** quando a captura não contém a série. Custo estimado só existe quando o adapter contabiliza uso OpenAI. O tempo da confirmação inclui a espera do usuário, excluída do prazo ativo da simulação.

O dashboard original foi integrado à `main` pelo [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66). O [PR #68](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/68) acrescentou a tabela de motivos de bloqueio do ADR 0020. Consulte as [capturas do ensaio simulado](evidencias/observabilidade/README.md), a [correlação sanitizada](evidencias/observabilidade/correlacao.md) e a [semântica dos sinais](adr/0019-observabilidade-de-ia.md).

No modo web do ADR 0025, a preparação e a execução ocorrem em requisições distintas. As etapas `preparacao_web` e `execucao_web` medem cada requisição ativa. `confirmacao` registra a decisão recebida pelo servidor web. A espera entre os POSTs fica fora dessas durações. [ADR 0025](adr/0025-interface-conversacional-do-agente-financiamento.md)

[Glossário do projeto](glossario.md)

## Motivos de bloqueio

`ia_guardrails_bloqueios_total` aumenta uma vez por decisão instrumentada. Tem somente as labels próprias `jornada` e `motivo`. Os valores são definidos em Java, com até dez séries na JVM do agente financeiro e quatro na JVM do regulatório. Pedidos, argumentos, respostas, identificadores de negócio, credenciais, mensagens de erro, datas solicitadas, conteúdo de fichas e digests ficam fora das séries e dos spans.

| Jornada | Motivo | Decisão observada |
| --- | --- | --- |
| `financeira` | `abstencao` | A interpretação concluiu sem propor ferramenta. |
| `financeira` | `proposta_invalida` | Resposta ausente ou incompatível com a ferramenta, o limite de saída ou a exigência de uma única proposta. |
| `financeira` | `argumentos_invalidos` | Argumentos ausentes ou incompatíveis com o limite de tamanho, a leitura estrita ou o schema local. |
| `financeira` | `recorte_alterado` | A retomada alterou a Agenda ou a lista ordenada de IUDs. |
| `financeira` | `contrato_mcp_incompativel` | Divergência na verificação local de versão, catálogo ou schema MCP. |
| `financeira` | `resposta_mcp_invalida` | Saída MCP rejeitada pela validação do schema, do estado ou das premissas confirmadas. |
| `financeira` | `confirmacao_cancelada` | A confirmação financeira foi negada. |
| `financeira` | `envio_externo_recusado` | A confirmação do envio externo foi negada ou encerrada. |
| `financeira` | `envio_externo_sem_confirmacao` | O adapter recusou iniciar a contagem sem consentimento no contexto. |
| `financeira` | `credencial_no_pedido` | A CLI detectou o Bearer MCP ou o adapter detectou a chave OpenAI no corpo a enviar. |
| `regulatoria` | `catalogo_recusado` | O carregamento rejeitou o catálogo local inválido ou indisponível. |
| `regulatoria` | `sem_cobertura_temporal` | A consulta terminou com correspondência sem cobertura verificada para a data. |
| `regulatoria` | `sintese_invalida` | O envelope do modelo, o JSON gerado ou uma afirmação violou a validação. |
| `regulatoria` | `referencia_invalida` | Uma referência estava fora do contexto ou repetida na afirmação. |

A tabela **Bloqueios por motivo**, na seção **Guardrails de IA**, consulta `sum by (jornada, motivo) (ia_guardrails_bloqueios_total)` no fim da janela. Ela soma os totais das séries presentes, preserva a ausência de amostras e usa os valores acumulados do snapshot. Abstenções, cancelamentos e rejeições registram decisões dos controles. Falhas de transporte, prazos e orçamento mantêm seus sinais próprios. Uma falha de registro suprime o snapshot do processo pelo mecanismo de isolamento existente.

As regressões JUnit verificam decisões e efeitos, cardinalidade, proteção de dados e falhas de registro. O passo **Executar testes PromQL** do check **Build e testes** confere a expressão do painel e testa o agrupamento por jornada e motivo, além do vetor vazio quando há somente atividade de sucesso. [ADR 0020](adr/0020-seguranca-e-guardrails-de-ia.md#incremento-4--observabilidade-e-consolidação) · [Evidências e replay consolidado](evidencias/guardrails/consolidacao.md)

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
docker run -d --pull never --memory 384m --cpus 2 --name $graf --network $rede --publish 127.0.0.1:13000:3000 `
    --mount "type=bind,source=$infraGrafana/provisioning,target=/etc/grafana/provisioning,readonly" `
    --mount "type=bind,source=$infraGrafana/dashboards,target=/var/lib/grafana/dashboards,readonly" `
    -e GF_AUTH_ANONYMOUS_ENABLED=true -e GF_AUTH_ANONYMOUS_ORG_ROLE=Viewer `
    -e GF_AUTH_DISABLE_LOGIN_FORM=true -e GF_SECURITY_DISABLE_INITIAL_ADMIN_CREATION=true `
    -e GF_USERS_ALLOW_SIGN_UP=false -e GF_ANALYTICS_REPORTING_ENABLED=false `
    -e GF_ANALYTICS_CHECK_FOR_UPDATES=false -e GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES=false `
    -e GF_PLUGINS_PREINSTALL_DISABLED=true -e GF_UNIFIED_ALERTING_ENABLED=false grafana/grafana:13.3.1
```

Abra o endereço impresso abaixo no navegador. O painel usa UTC. Abra a seção correspondente ao recorte. As outras seções começam recolhidas para limitar as consultas do navegador.

```powershell
$ate = [long]([decimal]::Parse($timestamp, [Globalization.CultureInfo]::InvariantCulture) * 1000)
"http://127.0.0.1:13000/d/duplicata-observabilidade-ia?orgId=1&kiosk&from=$($ate - 60000)&to=$ate"
```

Aguarde os serviços responderem em `/api/v1/status/buildinfo` do Prometheus e `/api/health` do Grafana. Confira as consultas do JSON provisionado com o `promtool` e a API do datasource do Grafana. As duas leituras devem devolver os mesmos vetores no timestamp da captura, inclusive vetores vazios. O exemplo preserva as aspas das labels no Windows PowerShell e no PowerShell 7.

```powershell
$dashboard = Get-Content -Raw "$infraGrafana/dashboards/observabilidade-ia.json" | ConvertFrom-Json
foreach ($alvo in ($dashboard.panels | ForEach-Object { $_.panels } |
        ForEach-Object { $_.targets } | Where-Object { $_.expr })) {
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
