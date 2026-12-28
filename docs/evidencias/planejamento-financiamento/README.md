# Evidências de planejamento de financiamento

As cinco capturas do incremento 3 foram geradas com dados fictícios e modelos simulados e integradas à `main` pelo PR #70 no merge `f32fa71c0ea2df4b6cbb7fc61e1548ee6a47a0d1`. Os cenários ilustram a leitura do planejamento no recorte informado de uma fotografia histórica. A fotografia fictícia tem referência em **10/06/2026**, data comercial em São Paulo derivada de `2026-06-11T02:59:59Z`. O cenário bloqueado usa uma recusa na leitura RDE simulada. A regressão vertical do incremento 2 cobre separadamente o Opt-out efetivo na Signatária. [ADR 0021](../../adr/0021-planejamento-inteligente-de-financiamento.md)

| Cenário | Asserções e leitura de negócio | Janela |
| --- | --- | --- |
| [Objetivo atingido](atendido.png) | R$ 387,50 líquidos para meta de R$ 380,00. Três Duplicatas selecionadas, participações de 50%, 25% e 25%, teto de 60% e maior prazo de 30 dias. O IUD final 06 é inelegível por vencimento. O IUD final 01 era elegível e ficou fora da composição. O IUD final 05 está na Carteira e fora do recorte solicitado. | 1440 × 1140 |
| [Insuficiência](insuficiente.png) | Melhor composição admissível com R$ 486,87 líquidos para meta de R$ 800,00. Faltam R$ 313,13 no recorte. | 1440 × 1100 |
| [Concentração excedida](concentracao-excedida.png) | Teto nominal de 40% por Sacado. Nenhuma combinação dentro do teto e diagnóstico monetário ausente. | 1440 × 800 |
| [Indeterminação](indeterminado.png) | Saldo remanescente desconhecido em candidata. A resposta identifica a evidência faltante sem devolver composição. | 1440 × 700 |
| [Consulta bloqueada](consulta-bloqueada.png) | A segunda leitura por IUD falha e encerra o lote. Retorno sanitizado `AGENDA_INACESSIVEL`, limitado a estado, código e mensagem. | 1440 × 350 |

## Reprodução

Execute em PowerShell na raiz, com Java 21, dependências no cache do Gradle, Node.js 24 e Chrome. As capturas foram geradas com Node.js 24.19.0 e Chrome 159.0.8154.113 em escala 1.

```powershell
$env:CI = 'true'
$env:TESTE_OPENAI = ''
$env:TESTE_OLLAMA_LOCAL = ''
$env:TESTE_EMBEDDING_LOCAL = ''
$env:OPENAI_API_KEY = ''
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '0'
$saida = Join-Path (Get-Location) ("build/adr-0021-incremento-3-" + [guid]::NewGuid())
$env:PLANEJAMENTO_EVIDENCIAS_DIR = Join-Path $saida 'respostas'
.\gradlew.bat --offline :duplicata-escritural-financiamento-api:test --rerun --tests '*TransporteMcpHttpTests.evidenciaPlanejamentoParaPainel'
if ($LASTEXITCODE -ne 0) { throw 'A fixture HTTPS falhou.' }

$chrome = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
$relatorio = Join-Path $saida 'relatorio'
node docs/evidencias/planejamento-financiamento/renderizar.mjs $env:PLANEJAMENTO_EVIDENCIAS_DIR $relatorio $chrome
if ($LASTEXITCODE -ne 0) { throw 'A geração do relatório falhou.' }
```

Abra `relatorio/index.html` para navegar pelos cinco cenários. Cada visualização tem seu HTML e PNG no mesmo diretório. Os JSONs `respostas/planejamento-*.json` contêm o `structuredContent` servido pelo MCP HTTPS depois da validação da fixture. O relatório usa esses valores, as contagens e os motivos retornados. O gerador confere os cinco estados e as dimensões de cada captura. Para gerar apenas o HTML, omita o último argumento.

A fixture HTTPS verifica o schema e a equivalência entre o resultado estruturado e o conteúdo textual. Ela também compara cada resultado com a CLI em modo JSON e, para o objetivo atingido, com uma proposta de modelo simulado a partir do pedido natural. A confirmação recebe as mesmas premissas e precede as leituras RDE.

## Verificação focada

O bootJAR compilou e os relatórios JUnit registraram 248 testes aprovados, com 136 na CLI e 112 no Banco DUP. A execução usou modelos e integrações de teste.

```powershell
.\gradlew.bat --offline --console=plain `
    :duplicata-escritural-agente-financiamento:bootJar `
    :duplicata-escritural-agente-financiamento:test `
    :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests' `
    --tests '*ServicoPlanejamentoFinanciamentoTests' --tests '*Simulacao*Tests'
```

Use o mesmo ambiente da reprodução para manter os modelos reais desativados. Os relatórios JUnit ficam em `build/test-results/test` dentro dos dois módulos. A reprodução das capturas usa um diretório novo para evitar o reaproveitamento de respostas de outra execução.
