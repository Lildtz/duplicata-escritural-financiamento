# Evidências de explicabilidade financeira

As capturas do incremento 1 do ADR 0023 mostram o texto publicado pela CLI em `stderr` com a apresentação optativa. A fixture usa transporte MCP HTTPS com RDE e modelo simulados quando aplicável. O resultado estruturado continua em `stdout`. O HTML só aplica uma apresentação visual ao texto exportado. [ADR 0023](../../adr/0023-explicabilidade-dos-resultados-financeiros.md) · [Comandos da CLI](../../agente-financiamento.md#resumo-de-negócio-optativo)

| Captura | O que observar e o que a fixture confere | Janela |
| --- | --- | --- |
| [Simulação calculada](simulacao-calculada.png) | Líquido estimado de **R$ 9.627,35**. Saldo de R$ 10.000,00, desconto de R$ 300,00, IOF de R$ 72,65 e tarifa explícita de R$ 0,00. Uma Duplicata selecionada. | 1080 × 620 |
| [Simulação sem líquido](simulacao-sem-liquido.png) | A antecipação antes de IOF e tarifa é de **R$ 9.700,00**. A tarifa desconhecida explica a ausência de líquido e o JSON também omite o valor. | 1080 × 620 |
| [Planejamento insuficiente no recorte](planejamento-insuficiente.png) | Para meta de **R$ 800,00**, o melhor líquido admissível no recorte é **R$ 486,87**. Faltam **R$ 313,13**. A composição de diagnóstico usa três das quatro Duplicatas consultadas. | 1080 × 820 |
| [Consulta bloqueada](consulta-bloqueada.png) | A segunda leitura por IUD retorna recusa simulada e encerra o lote. O texto exibe somente a mensagem sanitizada e o JSON contém `AGENDA_INACESSIVEL`. | 1080 × 340 |

As capturas foram produzidas durante a verificação local do incremento 1. O P2 preservou o texto de origem byte a byte. As quatro imagens foram integradas pelo PR #74 no merge `20e09bd015222f0cfda0642761266bd2834012ab`. As fotografias têm datas comerciais fictícias de 10/01/2026 e 10/06/2026. O painel, a fixture de Opt-out efetivo e os cenários completos de planejamento continuam documentados no ADR 0021. [Evidências de planejamento](../planejamento-financiamento/README.md) · [Proposta da Wiki](proposta-wiki.md)

## Reprodução

Execute na raiz com PowerShell, Java 21, dependências em cache, Node.js e Chrome. As capturas foram geradas com Java 21.0.12, Node.js 24.19.0 e Chrome 159.0.8154.113 em escala 1. O diretório novo isola as saídas de execuções anteriores.

```powershell
$env:CI = 'true'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$env:AGENTE_LLM_PROVEDOR = 'ollama'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$env:OPENAI_API_KEY = ''
$saida = Join-Path (Get-Location) ('build/adr-0023-' + [guid]::NewGuid())
$env:RESUMO_FINANCEIRO_EVIDENCIAS_DIR = Join-Path $saida 'resumos'
.\gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test `
    --rerun --tests '*TransporteMcpHttpTests.evidenciaResumoFinanceiro'
if ($LASTEXITCODE -ne 0) { throw 'A fixture HTTPS falhou.' }

$chrome = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$capturas = Join-Path $saida 'capturas'
node docs/evidencias/explicabilidade-financeira/renderizar.mjs $env:RESUMO_FINANCEIRO_EVIDENCIAS_DIR $capturas $chrome
if ($LASTEXITCODE -ne 0) { throw 'A captura falhou.' }
```

Os quatro TXT em `resumos` contêm a saída real da apresentação e os HTMLs em `capturas` permitem ler o mesmo conteúdo fora das imagens. A fixture compara `stdout` com e sem `--resumo` e verifica a mesma sequência de leituras RDE após confirmação. O teste usa o mesmo método de publicação da CLI e compara o texto antes de exportar. As asserções conferem a ausência de tokens, CNPJ, recibo, referência da Agenda e IUDs no resumo. As capturas usam dados fictícios e dispensam configuração de provedor real.
