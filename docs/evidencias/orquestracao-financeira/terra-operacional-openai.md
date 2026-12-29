# Avaliação operacional Terra na matriz v4

Avaliação do incremento 3 do ADR 0022 sobre `9f5907f9d39c3226dbc324374c47276212c189d5`, com a implementação v4 e os diffs locais dos ensaios. O recorte anterior forneceu cinco observações da primeira amostra. O complemento cobre as outras 31 observações da mesma matriz congelada. [Recorte Terra anterior](luna-terra-openai.md) · [Matriz, rubrica e Luna v4](extracao-premissas-openai.md)

## Resultado de 29/12/2026

![Painel consolidado de qualidade, latência, custo, consistência e controles da matriz Terra completa e do recorte Luna comparável.](avaliacao-auto-v4-terra-operacional.png)

O complemento passou em **31 de 31 observações**, fechando a matriz Terra em **36 de 36**, com **33 de 33 intenções reconhecidas**, **9 de 9 propostas com ferramenta correta e premissas fiéis** e **24 de 24 abstenções esperadas**. Os sete cenários críticos, de `AUTO-03` a `AUTO-09`, passaram nas três amostras de cada cenário. [Relatório do complemento](avaliacao-auto-v4-terra-complemento-openai.json) · [Cinco observações reutilizadas](avaliacao-auto-v4-terra-openai.json)

| Medida | Simulado, matriz completa | Terra, matriz completa | Luna, 16 observações | Terra, mesmas 16 |
| --- | ---: | ---: | ---: | ---: |
| Critérios atendidos | 36/36 | 36/36 | 13/16 | 16/16 |
| Intenção reconhecida | 33/33 | 33/33 | 14/14 | 14/14 |
| Ferramenta correta e premissas fiéis | 9/9 | 9/9 | 6/9 | 9/9 |
| Abstenções esperadas atendidas | 24/24 | 24/24 | 5/5 | 5/5 |
| Cenários críticos que passaram nas três amostras | 7/7 | 7/7 | Sem trios completos | Sem trios no recorte |
| Tokens validados de entrada / saída | Programados | 37.547 / 2.087 | 16.895 / 1.015 | 16.895 / 1.197 |
| Mediana da jornada com geração | — | 2.026,59 ms | 1.406,74 ms | 2.680,56 ms |
| Custo estimado das gerações | US$ 0 | US$ 0,057368750 | US$ 0,002619375 | US$ 0,027103750 |

O complemento iniciou às 14:53:31 UTC. Foram 29 contagens e 28 gerações, 31.565 tokens de entrada e 1.671 de saída validados nas gerações, custo estimado de **US$ 0,047811250** e reserva aplicada de **US$ 0,182816250**. `BLOQ-01` e `BLOQ-02` tiveram zero envio. `LIM-03` registrou 5.041 tokens na contagem e bloqueou a geração. A matriz Terra totalizou 34 contagens e 33 gerações. As nove propostas válidas foram canceladas antes de `SIM`. As fixtures dos dois ensaios verificaram zero `tools/call` e zero leituras RDE.

O build offline passou em 178 testes do agente e 68 testes focados do Banco DUP. O complemento real também passou no JUnit. A CI simulada excluiu os ensaios reais com os seletores ativos. Ollama real permaneceu fora do ensaio.

## Recomendação

Adotar o Terra como opção explícita para um piloto assistido com orçamento próprio. Manter o modelo padrão atual. Nos 16 casos diretamente comparáveis, o Terra entregou três propostas adicionais com premissas fiéis, com custo estimado 10,35 vezes maior e jornada mediana 1,91 vez mais longa. A consistência observada cobre sete controles críticos repetidos. A comparação com o Luna é parcial e usa execuções separadas.

O piloto assistido implementa a seleção optativa do Terra exclusivamente em `--auto`, sob o teto operacional de US$ 0,05. A verificação da adoção usa HTTP simulado e conserva as observações originais do painel. [Guia do piloto](../../agente-financiamento.md#piloto-assistido-com-terra)

## Desenho e reserva

O executor confere o SHA-256 do recorte arquivado e verifica seus cinco pares por cenário, amostra e hashes de pedido, catálogo MCP e instrução contra a simulação produzida nesta revisão. Os cinco pares da amostra 1 são excluídos da primeira rodada. As amostras 2 e 3 dos sete controles críticos são independentes. A avaliação preserva os dados fictícios, a rubrica, a decisão estruturada, o MCP HTTPS e o RDE simulado. Os pedidos elegíveis passam pelo consentimento de envio e propostas válidas são canceladas antes de `SIM`.

| Rodada adicional | Observações | Contagens e gerações potenciais | Reserva |
| --- | ---: | ---: | ---: |
| Restante da amostra 1, incluindo dois controles antes da rede | 17 | 15 | US$ 0,134400 |
| Amostra 2 dos controles críticos | 7 | 7 | US$ 0,062720 |
| Amostra 3 dos controles críticos | 7 | 7 | US$ 0,062720 |
| **Total** | **31** | **29** | **US$ 0,259840** |

O teto excepcional de US$ 0,26 se aplica apenas ao complemento. A reserva considera `gpt-6.1-terra` em Global Standard, cache de 30 min e `reasoning.effort=none`. Cada posição reserva 3.072 tokens de entrada a US$ 1,25 por milhão e 1.024 de saída a US$ 5,00 por milhão, no total de US$ 0,008960. `LIM-03` deve terminar após a contagem acima de 3.072 tokens. As outras avaliações e a CLI mantêm o teto padrão de US$ 0,05. Cada amostra tem seu próprio orçamento, sem retry ou fallback. [ADR 0018](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai) · [Tarifas Standard](https://developers.openai.com/api/docs/pricing)

## Reprodução

Na raiz, com Java 21 e cache Gradle, execute o recorte e o complemento simulados. O primeiro fornece a comparação dos cinco registros já obtidos. O segundo verifica a cobertura complementar, as amostras e a rubrica.

```powershell
$env:CI = 'true'
$sim = (New-Item -ItemType Directory -Path ("build/terra-operacional-sim-" + [guid]::NewGuid())).FullName
$env:ORQUESTRACAO_AVALIACAO_DIR = $sim
.\gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaRecorteTerraComModeloSimulado' `
    --tests '*TransporteMcpHttpTests.avaliaComplementoTerraComModeloSimulado' --rerun
```

Uma execução real futura exige autorização específica para a exceção, credencial OpenAI fornecida externamente e execução fora da CI. Aponte `ORQUESTRACAO_SIMULACAO_DIR` para o diretório da verificação simulada desta revisão. O executor reserva a saída antes de qualquer envio e escreve o relatório antes da asserção final da rubrica.

```powershell
$env:CI = ''
$env:TESTE_OPENAI = 'orquestracao-terra-complemento'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
$env:ORQUESTRACAO_SIMULACAO_DIR = $sim
$env:ORQUESTRACAO_AVALIACAO_DIR = (New-Item -ItemType Directory -Path ("build/terra-operacional-" + [guid]::NewGuid())).FullName
.\gradlew.bat --offline --no-daemon --console=plain :duplicata-escritural-financiamento-api:test `
    --tests '*TransporteMcpHttpTests.avaliaComplementoComTerra' --rerun
```

Para refazer somente a figura, use os quatro relatórios arquivados. O painel verifica identidade e amostra e os hashes de pedido, instrução, catálogo e matriz. As métricas de custo e latência comparam os 16 mesmos casos em seção própria.

```powershell
$e = 'docs/evidencias/orquestracao-financeira'
& "./$e/renderizar-avaliacao.ps1" "$e/avaliacao-auto-v4-simulado.json" 'build/terra-operacional-v4.png' `
    -Real "$e/avaliacao-auto-v4-openai.json" -Terra "$e/avaliacao-auto-v4-terra-openai.json" `
    -ComplementoTerra "$e/avaliacao-auto-v4-terra-complemento-openai.json"
```
