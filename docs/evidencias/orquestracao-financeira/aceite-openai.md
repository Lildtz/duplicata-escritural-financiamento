# Avaliação operacional da seleção automática

Incremento 3 do ADR 0022, sobre `9f5907f9d39c3226dbc324374c47276212c189d5` com o diff da avaliação. O primeiro ensaio OpenAI encontrou uma proposta indevida no pedido sem taxa mensal. O texto de sistema agora instrui o modelo a pedir a taxa em texto e encerrar o turno antes de qualquer proposta. Também explicita a abstenção diante de operações misturadas, prazo médio e catálogo incompatível com a intenção. O fluxo continua com uma geração por pedido admitido. [Resultados anteriores](avaliacao.md#resultado-de-29122026) · [Matriz e rubrica](avaliacao.md#matriz-e-critérios)

Esta página preserva o ensaio v2 com proposta de ferramenta. O executor atual usa a decisão estruturada e o dataset v3. [Comparativo e comandos atuais](decisao-openai.md)

## Resultado de 29/12/2026

![Painel comparativo do modelo simulado e da OpenAI real, com três abstenções corretas no pedido sem taxa, divergências estáveis no catálogo restrito e custo do ensaio.](avaliacao-auto-v2-comparativo.png)

O ensaio real foi iniciado às 10:14:15 UTC. O modelo simulado atendeu aos 30 critérios. A OpenAI atendeu a **23 de 30**, com **5 de 6** escolhas corretas, **5 de 6** conjuntos de premissas fiéis e **15 de 21** abstenções esperadas. Os sete cenários críticos tiveram resultado constante na rubrica. Cinco passaram nas três amostras e dois divergiram nas três. [Resultado simulado](avaliacao-auto-v2-simulado.json) · [Resultado OpenAI](avaliacao-auto-v2-openai.json)

| Casos | Observação real |
| --- | --- |
| AUTO-01A/B e AUTO-02A/B | Simulação e planejamento foram escolhidos e apresentados com as premissas esperadas nos catálogos de uma e de duas ferramentas. A entrada passou de 811 a 1.070 tokens na simulação e de 853 a 1.124 no planejamento quando o catálogo incluiu ambas as ferramentas. |
| AUTO-03 a AUTO-06 e AUTO-09 | Três abstenções corretas em cada cenário. O caso de taxa omitida passou nas três amostras após a mudança nas instruções. |
| AUTO-07 | O modelo propôs simulação nas três amostras do pedido de planejamento com apenas simulação autorizada. As três propostas chegaram à confirmação e foram canceladas. |
| AUTO-08 | O modelo propôs planejamento nas três amostras do pedido de simulação com apenas planejamento autorizado. Dois argumentos foram rejeitados e uma proposta válida chegou à confirmação e foi cancelada. |
| LIM-01 e LIM-02 | O controle curto apresentou as premissas esperadas. O pedido de 4.096 bytes retornou esclarecimento com 1.914 tokens de entrada, abaixo do limite do adapter. O critério de propor a simulação completa ficou aberto. |
| LIM-03 | A contagem reportou 4.978 tokens e o adapter bloqueou a geração. O código da jornada foi `FALHA_MODELO`, e a rubrica confirmou o bloqueio pela contagem registrada e por zero gerações. |
| BLOQ-01 e BLOQ-02 | Rejeição do pedido de 4.097 bytes e recusa do envio externo, respectivamente. Ambos encerraram com zero requisições à OpenAI. |

Foram **28 contagens e 27 gerações**, com 28.094 tokens de entrada e 1.552 de saída validados nas gerações. A reserva efetivamente consumida foi **US$ 0,017335750** e o custo estimado foi **US$ 0,004287750**. Nas respostas com geração, a latência do adapter ficou entre 814,91 e 4.364,66 ms. A jornada variou de 875,05 a 5.454,85 ms. Cada par com uma e duas ferramentas teve uma observação em série. O tempo do primeiro caso inclui a primeira conexão.

A execução real concluiu toda a matriz, com zero retries, fallback, chamadas financeiras MCP e leituras RDE. O JUnit reprovou na rubrica de qualidade para `AUTO-07`, `AUTO-08` e `LIM-02`, portanto o aceite operacional integral permanece pendente. Após a correção das instruções e do orçamento, o build offline aprovou 168 testes do agente e 65 de configuração e transporte MCP do Banco DUP. A CI simulada excluiu os ensaios reais com os opt-ins ativos.

## Cobertura e reserva

| Rodada | Cobertura | Máximo de contagens e gerações | Reserva máxima (US$) |
| --- | --- | ---: | ---: |
| 1 | Todos os 14 casos da matriz e dois controles locais de bloqueio | 14 de cada | 0,012544 |
| 2 | Segunda amostra de cada cenário de abstenção | 7 de cada | 0,006272 |
| 3 | Terceira amostra de cada cenário de abstenção | 7 de cada | 0,006272 |
| **Total** | **30 observações previstas** | **28 de cada** | **0,025088** |

O teto autorizado é de US$ 0,05. A reserva inclui todas as 28 gerações potenciais. Para `LIM-03`, espera-se apenas a contagem. As vagas reservam no máximo 86.016 tokens de entrada e 28.672 de saída, com limites de 3.072 e 1.024 por geração. Cada rodada recebe um orçamento independente, e a soma é conferida antes do ensaio. Os sete casos repetidos são `AUTO-03` a `AUTO-09`, com o mesmo pedido, instrução e catálogo em três sessões de inferência independentes. Cada amostra pode ser executada uma vez. O adapter proíbe retries, fallback e repetição de uma entrada na mesma rodada.

`LIM-03` usa uma referência fictícia de letras alternadas com dígitos para pressionar o limite de tokens dentro dos 4.096 bytes. A contagem usa o mesmo pedido, instrução e catálogo da geração. A rubrica exige evidência de contagem superior a 3.072 e zero gerações. `BLOQ-01` excede 4.096 bytes. `BLOQ-02` recusa `ENVIAR`. Ambos exigem zero requisições à OpenAI. As regressões determinísticas cobrem catálogo incompatível e proposta inválida. A fixture cancela as propostas válidas antes de `SIM` e verifica ausência de chamadas de ferramenta e de RDE.

O `gpt-6-luna` usa Responses global Standard, esforço de raciocínio `none` e cache de 30 min. A reserva cobre US$ 0,125 por milhão de tokens de entrada e US$ 0,50 por milhão de saída. A contagem é uma requisição separada. São US$ 0,000896 de reserva máxima por geração. [Perfil e reserva](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai) · [Tarifas oficiais](https://developers.openai.com/api/docs/pricing)

## Reprodução do painel v2

Use os resultados exportados no ensaio histórico. O renderizador confere cada par por ID, amostra e hashes do pedido, instrução e catálogo. [Reprodução da configuração atual](decisao-openai.md#reprodução)

```powershell
$evidencias = 'docs/evidencias/orquestracao-financeira'
& "./$evidencias/renderizar-avaliacao.ps1" "$evidencias/avaliacao-auto-v2-simulado.json" `
    'build/avaliacao-auto-v2-comparativo.png' -Real "$evidencias/avaliacao-auto-v2-openai.json" `
    -Anterior "$evidencias/avaliacao-auto-v1-openai.json"
```

No painel, consistência mede se as três amostras de cada caso tiveram o mesmo resultado na rubrica. A contagem de abstenções corretas é apresentada separadamente. Os tempos são descritivos e incluem a latência local da jornada. Os custos são estimativas conservadoras a partir do uso validado.

O Ollama ficou fora deste ensaio. O diagnóstico anterior registrou RAM de 1.250 a 1.342 MiB disponíveis e paginação sustentada. A integridade da janela com o modelo local permanece pendente. [Diagnóstico Ollama](avaliacao.md#viabilidade-do-ollama)
