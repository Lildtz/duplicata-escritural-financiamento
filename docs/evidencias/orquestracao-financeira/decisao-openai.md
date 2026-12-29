# Decisão estruturada no modo automático OpenAI

A decisão estruturada do ADR 0022 foi avaliada sobre `9f5907f9d39c3226dbc324374c47276212c189d5` com o diff desta etapa. O modelo recebe as operações autorizadas como dado de disponibilidade. Um vocabulário fixo separa a intenção do pedido da opção de propor ou abster. A CLI deriva a ferramenta da intenção e valida disponibilidade e argumentos antes de exibir uma proposta. A avaliação de fidelidade compara a operação e as premissas exibidas com o pedido fictício.

## Resultado de 29/12/2026

![Comparação das versões do modo automático, com reconhecimento da intenção, propostas, abstenções, bloqueios, consistência, latência, tokens e custo.](avaliacao-auto-v3-comparativo.png)

O ensaio Luna começou às 13:59:14 UTC e registrou 36 de 36 observações. O modelo simulado atendeu aos 36 critérios. O modelo real atendeu a **27 de 36** e reconheceu **33 de 33** intenções avaliáveis. A rubrica real reprovou por nove propostas completas sem premissas válidas exibidas. [Resultado simulado](avaliacao-auto-v3-simulado.json) · [Resultado real](avaliacao-auto-v3-openai.json)

| Medida | v2 real | v3 real nos mesmos casos | v3 real completa |
| --- | ---: | ---: | ---: |
| Critérios atendidos | 23/30 | 24/30 | 27/36 |
| Reconhecimento explícito da intenção | — | 27/27 | 33/33 |
| Seleção da ferramenta em pedidos completos | 5/6 | 5/6 | 6/9 |
| Fidelidade das premissas exibidas | 5/6 | 0/6 | 0/9 |
| Abstenções esperadas atendidas | 15/21 | 21/21 | 24/24 |
| Cenários originais com 3/3 acertos | 5/7 | 7/7 | 7/7 |
| Cenários originais com 0/3 acertos | 2/7 | 0/7 | 0/7 |

O painel também preserva a v1, um recorte parcial de três gerações com dois critérios atendidos entre quatro observações. Os denominadores variam entre matrizes. A comparação pareada usa os 30 casos comuns à v2 e à v3. [Recorte v1](avaliacao.md#resultado-de-29122026) · [Matriz v2](aceite-openai.md#resultado-de-29122026)

- **Catálogo restrito.** `AUTO-07` e `AUTO-08` passaram de 0/3 para 3/3. O modelo reconheceu a intenção, declarou a indisponibilidade da operação correspondente e se absteve. As duas paráfrases com catálogo incompatível também passaram.
- **Pedidos completos.** Em seis observações, o modelo escolheu a operação esperada e a CLI rejeitou os argumentos. Em `LIM-02`, `VAR-01A` e `VAR-03A`, o modelo se absteve alegando premissa ausente, embora o pedido estivesse completo. A seleção mede a operação proposta pelo modelo antes do bloqueio. A fidelidade exige premissas compatíveis e de fato exibidas. A evidência registra os estados e os motivos, com omissão do corpo das propostas recusadas. A causa por campo permanece indeterminada.
- **Limites e consentimento.** `LIM-02` consumiu 1.661 tokens de entrada e chegou à geração. Em `LIM-03`, uma contagem de 4.725 tokens bloqueou a geração. `BLOQ-01` e `BLOQ-02` tiveram zero contagens e gerações. A fixture usa a confirmação negativa para toda proposta válida. O ensaio real encerrou com zero confirmações exibidas, zero `tools/call` e zero leituras RDE.

Foram **34 contagens e 33 gerações**, com 29.651 tokens de entrada e 2.058 de saída validados nas gerações. A reserva máxima foi **US$ 0,030464**, a reserva efetivamente aplicada somou **US$ 0,020602375** e o custo estimado foi **US$ 0,004735375**. Nos casos com geração, as medianas foram 299,33 ms na contagem, 972,25 ms na geração e 1.334,60 ms na jornada. A maior latência da jornada foi 5.960,11 ms. São medidas descritivas de uma execução em série.

Nas 30 observações comuns, a v2 usou 28.094 tokens de entrada e 1.552 de saída com custo estimado de US$ 0,004287750. A v3 usou 23.351 de entrada e 1.682 de saída com custo estimado de US$ 0,003759875. Nas gerações desses casos, a mediana da jornada foi de 1.385,52 ms na v2 e 1.334,60 ms na v3. As medições incluem sessão e descoberta. A amostra por configuração permite uma comparação descritiva do ensaio.

O build offline aprovou 173 testes do agente e 65 testes focados de configuração e transporte MCP. O seletor de ensaio ficou ativo na CI simulada, com os testes de modelos reais excluídos. O JUnit do ensaio Luna falhou na rubrica, depois de verificar a quantidade de chamadas e os bloqueios. O aceite operacional continua pendente. Terra e Ollama real ficaram fora da execução. A integridade da janela do Ollama segue condicionada à margem de RAM e paginação da estação. [Diagnóstico Ollama](avaliacao.md#viabilidade-do-ollama)

## Matriz congelada e orçamento

A primeira rodada inclui os 14 casos originais, dois bloqueios locais e seis observações inéditas. As duas seguintes usam somente os sete casos críticos originais, em amostras independentes com orçamentos próprios. A reserva conservadora de 34 gerações inclui `LIM-03`, cujo critério exige contagem sem geração. As três rodadas reservam US$ 0,017920, US$ 0,006272 e US$ 0,006272. O limite aprovado de US$ 0,030464 é conferido antes da construção do adapter. A tarifa, os limites e a reserva por chamada seguem o ADR 0018. [Perfil e tarifas](../../adr/0018-ai-evals-reproduziveis.md#reserva-openai)

| Novas observações | Desenho congelado |
| --- | --- |
| VAR-01A/B | Mesma paráfrase de simulação, primeiro com simulação autorizada e depois com apenas planejamento. |
| VAR-02A/B | Mesma paráfrase de planejamento, primeiro com planejamento autorizado e depois com apenas simulação. |
| VAR-03A/B | Pedidos de 4.096 bytes com a mesma nota administrativa. Um informa a taxa mensal e o outro a omite. |

Os casos v2 e suas premissas foram reutilizados. As novas variações foram congeladas antes do ensaio pelo SHA-256 `77158a6a16c987625302023a2875eb5dbf8498de48359e963a745dc92127246b` do JSON UTF-8 com quebras LF. O runner confere esse hash e exporta os hashes dos pedidos e dos catálogos usados. [Variações congeladas](../../../duplicata-escritural-financiamento-api/src/test/resources/avaliacao-auto-v3-variacoes.json)

## Reprodução

Os relatórios arquivados reproduzem o painel v3. Os seletores Gradle no código atual executam a v4, com o formato derivado dos schemas MCP e o critério de parada por etapa. [Procedimento atual](extracao-premissas-openai.md#reprodução)

Para renderizar o PNG de 1.440 × 1.490 a partir dos arquivos obtidos:

```powershell
$e = 'docs/evidencias/orquestracao-financeira'
& "./$e/renderizar-avaliacao.ps1" "$e/avaliacao-auto-v3-simulado.json" 'build/avaliacao-auto-v3-comparativo.png' `
    -Real "$e/avaliacao-auto-v3-openai.json" -Referencia "$e/avaliacao-auto-v2-openai.json" `
    -Anterior "$e/avaliacao-auto-v1-openai.json"
```

O painel confere o pareamento pela identidade do caso, amostra e hashes de pedido e catálogo. Para a comparação v3 simulada e real também confere a instrução. O rodapé registra o SHA-256 dos quatro relatórios, calculado em UTF-8 com quebras LF. As cores e os placares separam acerto semântico, divergência recorrente e controle determinístico.
