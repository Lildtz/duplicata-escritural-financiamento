# Luna e Terra na decisão estruturada v4

Comparação do incremento 3 do ADR 0022 sobre `9f5907f9d39c3226dbc324374c47276212c189d5`, com os diffs locais da v4 e do comparativo. O ensaio seleciona os três pedidos completos que receberam abstenção indevida no Luna (`LIM-02`, `VAR-01A`, `VAR-02A`) e dois controles em que a abstenção é esperada (`AUTO-04`, taxa mensal ausente, e `AUTO-07`, planejamento indisponível). O Luna usa os cinco resultados da amostra 1 do ensaio anterior. [Resultado Luna v4](avaliacao-auto-v4-openai.json) · [Matriz e rubrica](extracao-premissas-openai.md)

## Resultado de 29/12/2026

![Painel dos cinco pedidos no Luna e no Terra, por intenção, ferramenta, premissas, abstenção, tokens, latência e custo estimado.](avaliacao-auto-v4-luna-terra.png)

O Terra passou nos cinco casos. Em `LIM-02`, `VAR-01A` e `VAR-02A`, selecionou a ferramenta esperada e exibiu premissas fiéis. O Luna havia se abstido nos três com o motivo `PREMISSA_AUSENTE`. Os dois modelos reconheceram as cinco intenções e se abstiveram corretamente em `AUTO-04` e `AUTO-07`. A fixture cancelou as três propostas Terra antes de `SIM` e verificou zero `tools/call` e zero leituras RDE. [Resultado Terra](avaliacao-auto-v4-terra-openai.json)

| Medida nos cinco pares | Luna, resultado anterior | Terra, novo ensaio |
| --- | ---: | ---: |
| Critérios atendidos | 2/5 | 5/5 |
| Intenção reconhecida | 5/5 | 5/5 |
| Ferramenta correta em pedidos completos | 0/3 | 3/3 |
| Premissas fiéis exibidas | 0/3 | 3/3 |
| Abstenções esperadas atendidas | 2/2 | 2/2 |
| Tokens de entrada / saída | 5.982 / 232 | 5.982 / 416 |
| Mediana da contagem | 294,76 ms | 328,97 ms |
| Mediana da geração | 775,51 ms | 2.682,42 ms |
| Mediana da jornada | 1.112,93 ms | 3.079,81 ms |
| Custo estimado das cinco gerações | US$ 0,000863750 | US$ 0,009557500 |

O ensaio Terra iniciou às 14:40:08 UTC. Foram cinco contagens e cinco gerações, com US$ 0,033077500 de reserva aplicada conforme as contagens. O build offline aprovou 177 testes do agente e 67 testes focados do Banco DUP. O recorte simulado passou nos cinco casos, e a CI simulada excluiu os modelos reais com os seletores de ensaio ativos.

O recorte concentra divergências conhecidas e tem uma observação por modelo e pedido. As medições são descritivas, obtidas em execuções separadas. A avaliação operacional posterior reutiliza os cinco resultados Terra e apresenta a cobertura e a consistência da matriz completa. [Avaliação operacional Terra](terra-operacional-openai.md)

## Controle da comparação e reserva

O recorte reutiliza a mesma fixture fictícia, com descoberta MCP HTTPS, `GatewayRde` simulado, a rubrica v4 e o mesmo texto, instruções e contratos. O teste HTTP simulado compara os corpos de contagem e geração de ambos os modelos. A única diferença esperada no corpo de cada chamada é `model`. O painel verifica os hashes do pedido, instrução, catálogo MCP e variações congeladas, junto com ID e amostra. Os guardrails de envio e de execução permanecem independentes. Cada caso consome no máximo uma contagem e uma geração. A fixture autoriza o envio por `ENVIAR` e cancela propostas válidas antes de `SIM`.

Para `gpt-6.1-terra` Global Standard, com cache de 30 minutos e `reasoning.effort=none`, a escrita de cache custa US$ 1,25 por milhão de tokens e a saída, US$ 5,00 por milhão. A reserva trata toda a entrada como escrita de cache, inclusive os tokens que podem custar menos. Os limites v4 de 3.072 tokens de entrada e 1.024 de saída reservam **US$ 0,008960 por geração**, ou **US$ 0,044800 para as cinco**, antes de construir o adapter. A tarifa do Luna continua em US$ 0,125 e US$ 0,50 respectivamente. O teto autorizado é US$ 0,05. O comparativo apresenta custo estimado a partir do uso validado, sob a mesma hipótese conservadora de escrita de cache. [Tarifas Standard](https://developers.openai.com/api/docs/pricing) · [Configuração Terra](https://developers.openai.com/api/docs/models/gpt-6.1-terra) · [ADR 0018](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai)

O Terra fica restrito ao executor optativo do ensaio, fora da CI. A aplicação conserva a configuração atual. O adapter desabilita retry e fallback e exige o modelo solicitado e o nível Standard na resposta.

## Reprodução

Na raiz, com Java 21 e o cache Gradle, valide o recorte e o contrato HTTP sem rede externa.

```powershell
$env:CI = 'true'
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/auto-v4-terra-sim-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --console=plain :duplicata-escritural-agente-financiamento:test `
    --tests '*OpenAiContratoTests.recorteTerraMudaApenasModeloNoHttpEUsaSuaTarifa' `
    :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.avaliaRecorteTerraComModeloSimulado' --rerun
```

Para um novo ensaio, obtenha autorização específica, disponibilize `OPENAI_API_KEY` externamente e execute fora da CI.

```powershell
$env:CI = ''
$env:TESTE_OPENAI = 'orquestracao-terra'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/auto-v4-terra-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --no-daemon --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaRecorteComTerra' --rerun
```

O executor escreve o relatório antes da asserção da rubrica. Para reproduzir a figura com os resultados arquivados, sem chamadas faturáveis:

```powershell
$e = 'docs/evidencias/orquestracao-financeira'
& "./$e/renderizar-avaliacao.ps1" "$e/avaliacao-auto-v4-openai.json" 'build/luna-terra-v4.png' `
    -Terra "$e/avaliacao-auto-v4-terra-openai.json"
```
