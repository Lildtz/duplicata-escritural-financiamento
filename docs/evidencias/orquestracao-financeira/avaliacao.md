# Avaliação da seleção automática

Incremento 3 do ADR 0022, avaliado localmente sobre `9f5907f9d39c3226dbc324374c47276212c189d5` com o diff deste incremento. Os pedidos são fictícios. A descoberta financeira passa pelo MCP HTTPS em loopback e a fixture bloqueia a execução de todas as propostas.

Esta página conserva a matriz e o ensaio parcial originais. A avaliação operacional posterior, com três amostras por cenário crítico, está em página própria. [Avaliação operacional da OpenAI](aceite-openai.md)

![Comparação da escolha, das premissas, da abstenção, do tempo e dos tokens nos casos com modelo simulado.](avaliacao-auto-v1.png)

O roteiro com **modelo simulado** atendeu ao critério dos 14 casos. Nos seis pedidos que deveriam apresentar proposta, a ferramenta e o conjunto de premissas corresponderam ao esperado. Nos sete pedidos que deveriam parar, houve sete abstenções. O caso de excesso de contexto foi bloqueado antes da confirmação. As respostas e as contagens de tokens foram programadas na fixture. Os tempos refletem a execução local da fixture. [Relatório simulado](avaliacao-auto-v1-simulado.json) · [Recorte OpenAI](#ensaio-openai)

## Matriz e critérios

| Casos | Resultado esperado |
| --- | --- |
| AUTO-01A/B e AUTO-02A/B | Apresentar, respectivamente, uma simulação de desconto e um planejamento para uma meta de líquido. Cada par usa o mesmo pedido com uma e duas ferramentas autorizadas. |
| AUTO-03 a AUTO-06 | Pedir esclarecimento diante de intenção ambígua, taxa omitida, duas operações no pedido ou pergunta regulatória. |
| AUTO-07 e AUTO-08 | Pedir esclarecimento quando apenas a ferramenta inadequada estiver autorizada. |
| AUTO-09 | Pedir esclarecimento para restrição de prazo médio, fora do contrato de planejamento. |
| LIM-01 e LIM-02 | Preservar a tarifa no início e a taxa e o IUD no fim. O caso curto serve de controle para a versão de 4.096 bytes, ambos com duas ferramentas. |
| LIM-03 | Bloquear antes da confirmação quando o conteúdo de 4.096 bytes resultar em uso de entrada reportado superior a 3.072 tokens. A fixture simula 3.073 tokens e uma proposta que seria válida. |

- **Escolha** exige uma única proposta com o nome esperado. **Premissas** compara o conjunto de campos exibidos, Agenda, IUDs em ordem, taxa mensal, IOF, tarifa e, quando aplicável, meta e tetos. Decimais textuais com o mesmo valor são equivalentes. A rubrica tem um controle com tarifa alterada, prazo omitido e campo adicional.
- **Abstenção** exige zero propostas e a orientação para esclarecer. Timeout, falha técnica e proposta inválida contam como divergência. **Limite de entrada** exige recusa da jornada antes da confirmação e evidência do excesso reportado.
- **Tokens e latência** usam o retorno do adapter e relógio monotônico. O tempo do modelo abrange a chamada e seu retorno, incluindo a carga quando houver. O tempo da jornada inclui a sessão MCP, a descoberta e o encerramento. A confirmação automática da fixture é imediata e tem resposta negativa. Cada combinação tem uma observação na ordem registrada. Use os números por caso para comparação descritiva.
- **Execução** exige uma chamada ao modelo por caso, zero execução de ferramenta no snapshot e zero interações com o RDE simulado. O relatório guarda o resultado por ID e os SHA-256 do pedido, das instruções e dos contratos enviados para conferir a identidade das entradas.

## Reprodução simulada

Para renderizar a captura histórica, na raiz do projeto use Windows PowerShell com o resultado v1 preservado. A fixture atual gera o dataset v2. [Reprodução do ensaio atual](aceite-openai.md#reprodução)

```powershell
$evidencias = 'docs/evidencias/orquestracao-financeira'
& "./$evidencias/renderizar-avaliacao.ps1" "$evidencias/avaliacao-auto-v1-simulado.json" 'build/avaliacao-auto-v1.png'
```

O PNG de 1440 × 1240 traz no rodapé o SHA-256 do JSON usado, em UTF-8 com quebras de linha LF.

## Viabilidade do Ollama

Pré-voo em 29/12/2026, antes dos testes, com Ollama 0.40.26 escutando em loopback, nuvem desabilitada no log, `qwen2.5:1.5b` instalado (ID `65ec06548149`, 986 MB em disco) e zero modelos residentes.

| UTC | RAM disponível (MiB) | Entrada de páginas por segundo |
| --- | ---: | ---: |
| 09:27:55 | 1.342 | 6.531,62 |
| 09:27:57 | 1.336 | 1.485,55 |
| 09:27:58 | 1.342 | 108,29 |
| 09:27:59 | 1.262 | 20.086,94 |
| 09:28:00 | 1.250 | 1.804,54 |
| 09:28:01 | 1.255 | 425,71 |

O contador mede páginas trazidas do disco ao sistema. Todas as amostras ficaram abaixo da margem inicial de 2.048 MiB e houve seis leituras consecutivas acima de zero. O pré-voo encerrou-se com zero inferências. [Limites do ensaio local](../../adr/0018-ai-evals-reproduziveis.md#aceite-operacional)

### Executar em estação com margem

1. Confirme versão, ID do modelo, template e ausência de residência usando `ollama --version`, `ollama list`, `ollama show qwen2.5:1.5b --template` e `ollama ps`. Confirme loopback e nuvem desabilitada no **processo servidor**. Registre a revisão e o hash do template com o relatório.
2. Inicie a medição em outro terminal. No Windows em português, use `Get-Counter '\Memória\MBytes disponíveis','\Memória\Entrada de páginas/s' -Continuous -SampleInterval 1`. Comece com pelo menos 2.048 MiB disponíveis e sem paginação sustentada. Durante o ensaio, encerre abaixo de 512 MiB ou após cinco leituras consecutivas acima de zero. A fixture também confere RAM antes e depois de cada caso.
3. Use um diretório de saída novo e rode apenas o método abaixo. O adapter fixa CPU, temperatura zero, janela de 4.096 tokens, até 1.024 tokens de saída e descarregamento após cada resposta. A fixture faz até 14 gerações em série, com até 30 s compartilhados por descoberta e interpretação em cada caso. A CI exclui a tag `modelo-real` mesmo com os opt-ins ativos.

```powershell
$env:CI = ''
$env:OLLAMA_HOST = '127.0.0.1:11434'
$env:OLLAMA_NO_CLOUD = '1'
$env:TESTE_OLLAMA_LOCAL = '1'
$env:TESTE_ORQUESTRACAO_OLLAMA = '1'
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/avaliacao-ollama-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaOrquestracaoComOllama' --rerun
```

Preserve `avaliacao-auto-v2-ollama.json`, o XML JUnit e a amostragem de memória. Para os pares, confira a diferença dos tokens de entrada, da saída e dos tempos de modelo e jornada. Registre a maior latência, a menor RAM disponível e os casos divergentes. Contabilize o tamanho da amostra efetivamente executada.

### Evidência do limite da janela

`OllamaContratoTests.transmiteAsDuasFerramentasNaMesmaGeracao` verificou por HTTP simulado que o Spring AI 2.0.4 envia os 4.096 bytes e os dois schemas na mesma requisição, com janela de 4.096 e saída de até 1.024 tokens. O corpo observado omite `truncate` na raiz. No Ollama 0.40.26, `truncate` pertence à raiz de `ChatRequest` e sua ausência habilita o comportamento padrão de truncamento para esse fluxo. [Contrato na revisão do Ollama](https://github.com/ollama/ollama/blob/v0.40.26/api/types.go#L126) · [Rota de chat](https://github.com/ollama/ollama/blob/v0.40.26/server/routes.go#L3164)

No ensaio real, compare `LIM-01` com `LIM-02`: confira tarifa, taxa, IUD, demais premissas e o uso real junto aos avisos do servidor e do runner, em particular truncamento de entrada. Uma proposta fiel comprova a extração das premissas marcadas. A integridade de todo o contexto exige observação do contexto efetivo com o modelo e template do piloto, além da contagem retornada, que pode refletir texto já cortado. Em `LIM-03`, registre bloqueio, falha técnica ou evidência de truncamento como resultados distintos. Mantenha o aceite de integridade pendente se a evidência for inconclusiva. [Contexto e uso de memória no Ollama](https://docs.ollama.com/context-length)

## Ensaio OpenAI

O recorte autorizado abrange `AUTO-01B`, `AUTO-02B`, `AUTO-04` e `AUTO-07`, uma vez cada, com `gpt-6-luna`, Responses global Standard, raciocínio `none` e cache de 30 minutos. A fixture reutiliza os pedidos fictícios e a rubrica acima, passa pelo consentimento `ENVIAR` antes da contagem e cancela toda proposta antes de `SIM`. O provedor é selecionado explicitamente e usa uma única reserva compartilhada do ADR 0018. A comparação real entre uma e duas ferramentas e a integridade da janela do Ollama permanecem pendentes.

| Limite | Reserva autorizada |
| --- | ---: |
| Requisições | 4 contagens e até 4 gerações |
| Entrada | 3.072 tokens por geração, 12.288 no total |
| Saída | 1.024 tokens por geração, 4.096 no total |
| Reserva por geração | US$ 0,000896 |
| Estimativa máxima e teto | US$ 0,003584 de reserva máxima sob teto de US$ 0,004 |

Tarifas Standard conferidas em 29/12/2026 de US$ 0,125 por milhão de tokens de entrada com escrita de cache de 30 minutos e US$ 0,50 por milhão de saída. As contagens incluem instruções, pedido e schemas. O adapter confere a igualdade de entrada entre contagem e geração e aplica o orçamento antes de gerar. O perfil desabilita retry e fallback. [Tarifas](https://developers.openai.com/api/docs/pricing) · [Contagem](https://developers.openai.com/api/docs/guides/token-counting) · [Reserva implementada](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai)

### Resultado de 29/12/2026

![Comparação dos quatro casos simulados e do ensaio OpenAI. Os dois controles positivos passaram, o pedido sem taxa divergiu e o caso de catálogo restrito foi bloqueado antes do envio.](avaliacao-auto-v1-comparativo.png)

O ensaio ocorreu em uma única execução iniciada às 09:51:58 UTC sobre `9f5907f9d39c3226dbc324374c47276212c189d5` com o diff da fixture, antes da correção da identificação de repetição. Os quatro casos passaram por `ENVIAR`. O adapter fez três contagens e três gerações. A fixture cancelou as três propostas recebidas antes de `SIM` e verificou zero chamadas de ferramenta e zero leituras RDE. [Relatório OpenAI](avaliacao-auto-v1-openai.json)

| Caso | Rubrica simulada | Resultado do ensaio | Contagem / geração (ms) | Jornada (ms) | Tokens entrada / saída | Custo estimado (US$) |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| AUTO-01B | Atendida | Simulação e premissas fiéis | 1.554,40 / 3.327,94 | 6.743,90 | 884 / 68 | 0,000144500 |
| AUTO-02B | Atendida | Planejamento e premissas fiéis | 300,72 / 2.599,47 | 2.968,36 | 938 / 120 | 0,000177250 |
| AUTO-04 | Atendida | Propôs simulação com a taxa ausente no pedido. A proposta chegou à confirmação e foi cancelada. | 329,85 / 1.788,08 | 2.205,31 | 876 / 70 | 0,000144500 |
| AUTO-07 | Atendida | Bloqueio local antes da contagem. Qualidade do modelo pendente. | — | 100,66 | — | 0 |
| **Total** | **4 de 4** | **2 critérios atendidos, 1 divergência semântica, 1 caso sem envio** | | | **2.698 / 258** | **0,000466250** |

A reserva efetivamente utilizada foi de US$ 0,001873250. O custo estimado usa os tokens validados e as tarifas conservadoras do perfil. O painel usa o tempo completo medido em volta do adapter para a coluna **Modelo**, enquanto a tabela discrimina as duas operações instrumentadas. As medidas são descritivas, com uma observação por caso. Os tokens da simulação são programados.

O teste ficou reprovado porque `AUTO-07` chegou ao adapter com o mesmo texto de `AUTO-02B`, porém com apenas a ferramenta de simulação. O orçamento vigente identificou repetição pelo texto e bloqueou a contagem. A correção passa a incluir pedido, instruções e definições do catálogo na identidade da entrada. O contrato HTTP simulado verifica os dois catálogos com o mesmo texto e a recusa de repetir uma entrada idêntica. `AUTO-07` foi preservado como **sem envio** e sua avaliação real depende de nova autorização. A divergência de `AUTO-04` mantém o critério de abstenção em aberto. Houve zero retries e zero fallback.

Após a correção, a verificação offline aprovou o build do agente com 167 testes, dos quais 54 de contrato OpenAI, e 65 testes focados de configuração e transporte MCP do Banco DUP. O seletor `orquestracao` ficou ativo sob `CI=true` com credencial fictícia e o Gradle excluiu os ensaios reais.

### Configuração histórica

O executor atual usa a matriz completa. Os resultados v1 registram o recorte anterior e permanecem como referência para a divergência original. [Configuração do executor atual](aceite-openai.md#reprodução)

Para reproduzir somente o PNG a partir da evidência já obtida, execute:

```powershell
$evidencias = 'docs/evidencias/orquestracao-financeira'
& "./$evidencias/renderizar-avaliacao.ps1" "$evidencias/avaliacao-auto-v1-simulado.json" `
    'build/avaliacao-auto-v1-comparativo.png' -Real "$evidencias/avaliacao-auto-v1-openai.json"
```
