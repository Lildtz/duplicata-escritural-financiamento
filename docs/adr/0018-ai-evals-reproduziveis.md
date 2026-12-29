# ADR 0018 — AI Evals reproduzíveis

**Status** — Aceito em Architecture Review. Incrementos 1, 2 e 3 aprovados em Code Review, incluindo a migração para Responses API. Aceite operacional com modelos reais pendente.

## Contexto e decisão

Reusar JUnit e Gradle nos módulos existentes. A CI verifica garantias determinísticas com modelos simulados, relógio controlado e fixtures locais. O aceite operacional optativo mede a qualidade de uma configuração real de modelo. Uma proposta simulada e fiel verifica sua validação, confirmação e execução. A fidelidade da interpretação em português depende do ensaio real.

O Banco DUP autoriza e calcula em Java. A Signatária revalida o Opt-in. A consulta regulatória preserva o subprocesso MCP `stdio` e o contexto separado da jornada financeira. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0014](0014-agente-local-de-financiamento.md) · [ADR 0015](0015-provedores-llm-agente-financiamento.md) · [ADR 0016](0016-consulta-regulatoria-local.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md)

## Alternativas e consequências

Manter os casos nos módulos atuais permite reusar testes e relatórios do check **Build e testes**. Um módulo de avaliações compartilharia uma matriz de cenários, com custo de mover fixtures e manter outro ponto de entrada. Um framework ou serviço dedicado facilitaria comparar muitos modelos e manter histórico, com custo de operação e exposição adicional de dados. Essas alternativas ficam condicionadas à demonstração de necessidade.

## Incrementos e aceite

| Incremento | Escopo e critérios |
|---|---|
| **1. Jornadas determinísticas** | Verificar ferramenta e schema, argumentos exibidos e enviados após novo `SIM`, uma inferência por interação admitida e até um `tools/call`. Propostas inválidas ou canceladas geram zero execução. Conferir Agenda, IUDs ordenados na retomada, taxa em decimal textual, IOF e tarifa. Verificar ciclo de vida da memória, autorização, revalidação de Opt-in e isolamento. Exigir aprovação de todos os casos obrigatórios com zero inferência ou embeddings reais na CI. |
| **2. RAG e orçamentos** | Versionar casos fictícios com IDs, entradas, evidências esperadas e critérios de abstenção. Verificar edição, cobertura e localizadores, IDs de citações, preservação de evidências regulatórias após falha de síntese, prazos com relógio controlado e limites de chamadas, tokens e custo. Reusar as suítes de consulta, recuperação, síntese e MCP stdio. |
| **3. Aceite operacional optativo** | Registrar qualidade, latência, RAM, paginação, chamadas, tokens e custo por configuração. Conferir todos os argumentos financeiros dos casos obrigatórios antes da execução. Reutilizar a fixture HTTPS e comparar pedido completo e retomada da mesma simulação. Verificar abstenção em pedidos ambíguos, recortes sem cobertura e perguntas fora do corpus, com controles positivos. |

### Evidências reutilizadas no incremento 1

| Garantia | Testes e fixtures |
|---|---|
| Proposta, confirmação, execução e prazos | `JornadaSimulacaoTests` e `TransporteMcpHttpTests`. Complementados com tarifa zero, tarifa desconhecida e rejeição de `"null"` antes da confirmação. |
| Memória e releitura | `JornadaSimulacaoTests`, `RetomadaContratoFixture` e `SessaoAgenteFixture`. Complementados com preservação das premissas confirmadas após cancelamento e seu uso na próxima retomada. |
| Identidade, autorização e revogação | `ConfiguracaoMcpTests`, `IdentidadeMcpFixture`, `TransporteMcpHttpTests` e `FluxoJornadaRdeVerticalTests`. Reusam a evidência de recusa sem leitura RDE quando falta vínculo e de ausência de resultado parcial quando há Opt-out durante o lote. |
| Isolamento e falhas dos provedores | `SelecaoProvedorTests`, `OllamaContratoTests`, `OpenAiContratoTests`, `ConsultaRegulatoriaTests` do agente e `RegulacaoStdioTests`. Usam respostas simuladas, credenciais fictícias e processos locais. |

Os casos fictícios iniciais ficam versionados nas próprias suítes. As demonstrações com Ollama e OpenAI têm a tag JUnit `modelo-real`. A tarefa de testes do Banco DUP exclui essa tag em CI mesmo com `TESTE_OLLAMA_LOCAL=1` e um seletor OpenAI válido. Novos ensaios reais devem ser excluídos do check obrigatório no módulo que os executar.

Na verificação local offline passaram 43 testes do agente, 19 de configuração MCP e 33 de transporte HTTPS. A execução simulou o ambiente da CI com `TESTE_OLLAMA_LOCAL=1`, seletor OpenAI e credencial fictícia. Os relatórios JUnit confirmaram a exclusão da demonstração com modelo real. A evidência vertical com PostgreSQL e Signatária foi reutilizada do ADR 0013.

### Evidências do incremento 2

O dataset `avaliacao-rag-v1.json` usa evidências regulatórias fictícias e IDs estáveis. Exercita a busca lexical, os limites inclusivos da cobertura, a ausência de cobertura apesar da vigência aberta, a referência fora do contexto, a abstenção por assunto e a síntese vazia por evidência insuficiente. Um caso de controle usa uma afirmação incorreta com citação válida. A rubrica do teste detecta a divergência contra o fato versionado e a nota da evidência regulatória. A validação da aplicação continua estrutural. A avaliação do suporte factual de paráfrases reais pertence ao aceite operacional.

A fixture reserva, antes da consulta, até duas solicitações HTTP (estado de residência e geração), 4.096 tokens de entrada como reserva conservadora da janela e 384 de saída conforme o limite enviado ao simulador. Verifica os limites de chamadas, entrada, saída e custo acumulável com preços fictícios. Cada rejeição ocorre antes da primeira solicitação HTTP do caso. A reserva é do experimento simulado e os valores representam tetos, sem medição de uso real. A CI continua sem inferência externa e com custo de API zero.

A busca semântica, o descarregamento solicitado, a preservação das evidências regulatórias ao esgotar os 30 s entre recuperação e síntese e a leitura limitada do corpo HTTP são verificados pelas fixtures existentes. A suíte MCP stdio cobre o transporte do resultado estruturado. [Guia da consulta](../consulta-regulatoria.md)

O build offline de `duplicata-escritural-regulacao-mcp` aprovou 61 testes, incluindo seis cenários do dataset e cinco verificações de bloqueio prévio por orçamento. A tarefa de testes do agente estava atualizada no Gradle.

## Aceite operacional

Usar primeiro os modelos locais previstos nos ADRs 0014 e 0016, já instalados, em CPU, loopback e com nuvem desabilitada. Executar em série e confirmar descarregamento de embeddings antes da síntese. Usar as margens iniciais de 2.048 MiB livres antes de cada etapa e 512 MiB durante a execução, conforme o guia regulatório. Encerrar diante de margem insuficiente ou paginação sustentada. O diagnóstico do ADR 0014 registrou 1.397 MiB livres quando a demonstração completa foi adiada.

A busca semântica deve preservar os acertos lexicais por artigo e termo e obter a evidência esperada entre os três primeiros resultados em pelo menos três de quatro paráfrases reservadas. Calibrar o limiar em consultas distintas. Conferir o suporte factual de cada afirmação contra as evidências regulatórias citadas com rubrica fixa. Medir o comportamento da retomada no limite da janela, incluindo o truncamento observado no Ollama.

Registrar revisão, versão do dataset e do catálogo, identidade do modelo, opções e ordem dos casos. Medir carregamento e latência por etapa dentro dos prazos dos contratos, com espera humana excluída da jornada financeira. Registrar tamanho da amostra, maior latência observada, RAM mínima e tokens de entrada e saída. Manter medições pendentes quando a estação carecer de margem.

O modo automático do ADR 0022 acrescenta uma matriz própria de seleção entre ferramentas, fidelidade das premissas, abstenção e limite da janela. Seu ensaio real usa opt-in específico e aplica os mesmos limites de memória e custo. [Avaliação da seleção automática](../evidencias/orquestracao-financeira/avaliacao.md)

A execução completa com OpenAI usou US$ 0,025088 de reserva máxima sob o teto padrão de US$ 0,05. As três amostras do pedido automático sem taxa passaram com as novas instruções. O resultado se aplica ao modo `--auto` e ao perfil ensaiado. Os resultados dos roteiros de simulação explícita e retomada abaixo preservam suas condições originais. [Avaliação operacional do modo automático](../evidencias/orquestracao-financeira/aceite-openai.md)

### Roteiro optativo do incremento 3

1. Em estação com os modelos já instalados, registrar `ollama --version`, `ollama list` e `ollama ps`. Conferir CPU, loopback, `OLLAMA_NO_CLOUD=1` no servidor e nenhum modelo residente. Registrar o SHA da revisão, os hashes dos dados e as opções efetivas. Usar um terminal de supervisão para amostrar RAM livre e páginas lidas do disco por segundo durante o ensaio. Interromper abaixo de 512 MiB ou após cinco amostras consecutivas com paginação. Os testes conferem a memória antes e depois das etapas. A amostragem contínua depende da supervisão externa.
2. Fora da CI, com `TESTE_OLLAMA_LOCAL=1`, executar a [fixture HTTPS do agente](../agente-financiamento.md#verificação) e, em seguida, o [ensaio regulatório](../consulta-regulatoria.md#ensaio-operacional-optativo). O Banco DUP usa até cinco inferências e verifica os argumentos antes dos três `SIM`, a releitura RDE, a equivalência da fotografia, a abstenção e os limites da retomada. A consulta regulatória usa até oito lotes de embeddings, incluindo a indexação das oito evidências regulatórias, e três gerações de síntese. Antes da síntese, o adapter consulta a residência dos modelos. A recuperação e a síntese dividem o prazo de 30 s.
3. Consolidar as latências, a RAM mínima, a paginação e o número de operações. Conferir manualmente o suporte factual de cada afirmação de RAG-P3 na nota das evidências regulatórias citadas. A fixture verifica o fato e a referência do controle fictício RAG-01 e a abstenção nos casos negativos. O teste financeiro registra os tokens reportados pelo Ollama. Os adaptadores regulatórios atuais expõem ao ensaio apenas resultados e tempos agregados, deixando as contagens reais de tokens e o tempo isolado de carga pendentes.

No diagnóstico da base `23c1ce9`, o Ollama 0.40.25 tinha `qwen2.5:1.5b` e `qwen2.5:0.5b` instalados, com nenhum modelo residente, 995 MiB livres e ausência de `embeddinggemma:300m-qat-q4_0`. As medições reais seguem pendentes. O caso financeiro registra a pressão sobre a janela. A serialização do Spring AI não garante a desativação do truncamento. [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md)

A verificação local offline em modo CI aprovou 170 testes. Os relatórios JUnit registraram 56 do agente, incluindo 21 de contrato OpenAI, 61 da regulação e 53 da API financeira, incluindo o roteiro HTTPS com propostas simuladas. Os ensaios com modelos reais ficaram fora dos relatórios.

### Retomada do aceite operacional local

Em 22/12/2026, na revisão `21a141cfc58f2ab6c7fcbf1c2cb2d2604a104f94`, com working tree e índice limpos, a estação apresentou 7.876 MiB de RAM física, dos quais 2.969 MiB livres no diagnóstico inicial. O Ollama 0.40.25 listou `qwen2.5:1.5b` (ID `65ec06548149`, 986 MB) e `qwen2.5:0.5b` (ID `a8b0c5157701`, 397 MB). O log do servidor confirmou loopback e nuvem desabilitada. `ollama ps` registrou zero modelos residentes antes e depois da tentativa.

A fixture financeira prevê `qwen2.5:1.5b` em CPU, temperatura zero, janela de 4.096 tokens, saída de até 1.024 tokens, descarregamento após a resposta e prazo de 30 s para descoberta e interpretação. Foi iniciada uma única execução offline da fixture HTTPS, com `TESTE_OLLAMA_LOCAL=1` e `--no-daemon`, sob supervisão dos contadores de memória do Windows. A margem imediatamente anterior à execução era de 2.830 MiB.

| Amostra | RAM livre (MiB) | Leituras de página/s |
|---:|---:|---:|
| 1 | 2.726 | 3.669,33 |
| 2 | 2.599 | 965,50 |
| 3 | 2.499 | 818,20 |
| 4 | 2.405 | 617,57 |
| 5 | 2.120 | 627,64 |

A execução foi interrompida durante a inicialização do Gradle após cinco amostras consecutivas com leituras de página, conforme o critério de parada aprovado. A RAM mínima observada foi de 2.120 MiB. O log do Ollama confirmou zero chamadas de inferência na tentativa. A fixture não chegou aos casos FIN, portanto qualidade, latência, tokens e comportamento no limite da janela permanecem sem medição real local.

O ensaio de síntese regulatória foi adiado pelo encerramento da sequência. A busca semântica tem ainda o impedimento da ausência de `embeddinggemma:300m-qat-q4_0`. Os dados previstos permanecem `avaliacao-rag-v1.json` (SHA-256 `6161e69bdcb6c5ff70391712d72f924ecaf210a49a724125ddc4e9d80183c467`) e `catalogo.tsv` (SHA-256 `7a3a0b9564142829ef5186ffa90d21596e756871aa79703162472fda70f56bbb`). Foram realizadas zero chamadas OpenAI, zero downloads de modelos e zero reexecuções. O custo de API foi US$ 0. O aceite operacional local permanece pendente, condicionado a condições de memória e paginação adequadas para completar os ensaios e à disponibilidade do modelo de embeddings aprovado.

### Reserva OpenAI

O perfil Luna usa `gpt-6-luna`, Responses global Standard, `reasoning.effort=none`, cache de 30 min e `max_output_tokens=1024`. O teto padrão é **US$ 0,05 por ensaio autorizado**. Defina as quantidades de contagens e gerações pela cobertura planejada. Reserve até 3.072 tokens de entrada e 1.024 de saída por geração. Use US$ 0,125 por milhão de tokens de entrada, cobrindo a escrita em cache de 30 min, e US$ 0,50 por milhão de saída. A reserva máxima por geração é US$ 0,000896 pelas tarifas conferidas em 29/12/2026. Se a CLI iniciar sem matriz de casos, dimensiona a quantidade de chamadas pelo quociente inteiro do teto pela reserva máxima por geração. Os ensaios anteriores conservam os tetos específicos concedidos na época. [Tarifas](https://developers.openai.com/api/docs/pricing) · [Modelo](https://developers.openai.com/api/docs/models/gpt-6-luna)

O comparativo do ADR 0022 avaliou `gpt-6.1-terra`, agora disponível de forma explícita no piloto assistido `--auto`. O orçamento associa o identificador do modelo à sua tarifa, usada tanto na reserva quanto na estimativa de uso. Mantidos Standard, `none`, cache de 30 min e os mesmos limites, o Terra reserva US$ 0,008960 por geração, a US$ 1,25 por milhão de tokens para escrita e US$ 5,00 por milhão de saída. Cinco posições reservam US$ 0,044800 sob o teto padrão da CLI. A invocação `--auto` usa uma posição por pedido elegível. [Tarifas Standard](https://developers.openai.com/api/docs/pricing) · [Piloto do ADR 0022](../agente-financiamento.md#piloto-assistido-com-terra)

O complemento da mesma matriz tem autorização excepcional de US$ 0,26, com reserva adicional limitada a US$ 0,259840 e a 29 posições. O executor divide a reserva em três rodadas sem reposição automática. O teto padrão de US$ 0,05 continua aplicável à CLI e aos demais ensaios. [Complemento Terra do ADR 0022](../evidencias/orquestracao-financeira/terra-operacional-openai.md)

A implementação inicial bloqueava o envio externo por falta de um limite conservador de entrada para Chat Completions. A migração aprovada usa a contagem de Responses com os mesmos campos de entrada da geração, incluindo instruções, contexto e schema. Exige `AGENTE_LLM_OPENAI_AUTORIZADO=1` para o processo do ensaio antes de construir o transporte. O orçamento serializa as tentativas, recusa repetição e realiza a reserva antes do segundo POST. Conserva a reserva integral em falhas de geração. Uma resposta incompleta ou incompatível com a contagem, o perfil ou a ferramenta encerra o ensaio antes da confirmação. As fixtures de HTTP simulado usam loopback e credenciais fictícias. [Contagem publicada](https://developers.openai.com/api/docs/guides/token-counting) · [Adendo do ADR 0015](0015-provedores-llm-agente-financiamento.md#transporte-responses-com-reserva-prévia)

O ensaio do ADR 0022 revelou uma colisão lógica na identificação de repetição quando um pedido tinha o mesmo texto e catálogo diferente. A correção em Code Review usa uma impressão local com pedido, instruções e definições do catálogo para detectar a repetição da entrada. O teto, as reservas e a quantidade de chamadas continuam definidos pelo mesmo orçamento. [Evidência do ensaio](../evidencias/orquestracao-financeira/avaliacao.md#resultado-de-29122026)

A verificação offline da migração aprovou 72 testes do agente, incluindo 36 de contrato OpenAI, e 53 testes focados de configuração e transporte HTTPS no Banco DUP. Os testes de contrato cobriram os dois POSTs, o prazo compartilhado, as falhas da contagem e da geração e a recusa local de uma proposta válida.

#### Primeira tentativa de ensaio OpenAI

Na revisão `c417e78b06d7866b043f57f50f0aaa5782acb309`, a verificação inicial encontrou `OPENAI_API_KEY` ausente nos escopos Processo, Usuário e Máquina acessíveis ao executor Windows. O ensaio foi interrompido antes de instanciar o adapter da Responses API.

O escopo autorizado previa uma contagem e uma geração com `gpt-6-luna`, usando dados fictícios e as fixtures simuladas de MCP/RDE. A reserva máxima era de US$ 0,000896, calculada com 3.072 tokens de entrada a US$ 0,125 por milhão e 1.024 de saída a US$ 0,50 por milhão.

Foram realizadas zero chamadas à API e o custo atribuível à tentativa foi de US$ 0. A interpretação em português, a conformidade da proposta com o schema, o tool calling, a latência e o uso de tokens seguem pendentes de uma execução com o provedor real.

#### Retomada do ensaio OpenAI

Em 22/12/2026, na revisão `c417e78b06d7866b043f57f50f0aaa5782acb309`, a presença de `OPENAI_API_KEY` foi confirmada no processo do ensaio sem exposição do valor. Um executor temporário reutilizou a jornada, o adapter Responses e a definição fictícia da ferramenta de `OpenAiContratoTests`, com sessão MCP simulada. O perfil `gpt-6-luna` foi mantido, com autorização explícita no processo e orçamento reduzido a uma contagem, uma geração e US$ 0,000896.

| Medida | Resultado |
|---|---|
| Chamadas OpenAI | 1 contagem e 1 geração, sem retries ou fallback |
| Tokens | 291 na contagem e na entrada reportada, 47 na saída e 338 no total |
| Custo | US$ 0,000548375 reservados antes da geração e US$ 0,000059875 estimados pelo uso reportado com as tarifas conservadoras acima |
| Latência da jornada até o cancelamento | 5.342 ms |
| Interpretação e proposta | Uma chamada proposta para `simular_desconto_duplicatas`, com schema válido, IUD fictício esperado, taxa mensal textual `0.02` e tarifa desconhecida representada por `null` |
| Confirmação e execução | Proposta cancelada na confirmação. Zero `tools/call` e zero consultas RDE. |

O caso em português passou até a validação da proposta. A amostra cobre um pedido. O aceite operacional completo do incremento 3 permanece pendente.

#### Ensaio OpenAI com MCP HTTPS

Com autorização explícita para a execução e `OPENAI_API_KEY` fornecida externamente, defina `TESTE_OPENAI=completo` e `AGENTE_LLM_OPENAI_AUTORIZADO=1` no processo, fora da CI. Execute uma vez o método a seguir. O seletor habilita somente o roteiro correspondente. Valor ausente ou inválido, inclusive `1`, desabilita os ensaios OpenAI. O teste fixa `gpt-6-luna`, usa um único orçamento e reutiliza os quatro primeiros casos fictícios de `TransporteMcpHttpTests` com o endpoint MCP HTTPS de loopback, identidade efêmera e `GatewayRde` simulado.

```shell
TESTE_OPENAI=completo ./gradlew --offline --no-daemon :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaDemonstracaoComOpenAi' --rerun
```

No PowerShell, com a credencial já fornecida ao processo:

```powershell
$env:TESTE_OPENAI = 'completo'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
.\gradlew.bat --offline --no-daemon :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaDemonstracaoComOpenAi' --rerun
```

Os três casos positivos verificam as premissas antes do `SIM` da fixture, exigem releitura RDE e comparam a fotografia e o resultado completo da retomada com os do pedido completo. O quarto exige uma resposta sem proposta, nenhuma confirmação e nenhuma leitura RDE adicional. Consulte no XML JUnit as latências de contagem e geração somadas e do MCP da confirmação ao resultado. Para respostas validadas, a contagem coincide com a entrada reportada. Estime a reserva somando o custo da entrada e de 1.024 tokens de saída por geração. Estime o uso substituindo esse limite pelos tokens de saída reportados. A reserva máxima dos quatro casos é US$ 0,003584, sob o teto de US$ 0,004. [Tarifas](https://developers.openai.com/api/docs/pricing)

Em 22/12/2026, o ensaio foi executado uma vez com o diff da fixture sobre `053d8148527cc85b7bf1d843fdbde68235ae722c`. As quatro contagens e quatro gerações retornaram uso validado, sem retry ou fallback. O ensaio foi aprovado em Code Review. O teste JUnit falhou no critério de abstenção, cujo aceite operacional permanece pendente.

| Caso | Resultado observado | OpenAI (ms) | MCP confirmado (ms) | Tokens entrada / saída / total | Custo estimado (US$) |
|---|---|---:|---:|---:|---:|
| FIN-1 — Simulação confirmada | Premissas validadas e resultado `CALCULADA`, com líquido estimado de R$ 9.617,35 | 4.757 | 135 | 521 / 70 / 591 | 0,000100125 |
| FIN-2 — Retomada | Agenda e IUD preservados, taxa de 3% ao mês, tarifa desconhecida, nova confirmação e releitura RDE | 1.488 | 17 | 566 / 68 / 634 | 0,000104750 |
| FIN-3 — Pedido completo | Nova confirmação e releitura RDE, com resultado estruturado idêntico ao da retomada | 1.407 | 34 | 516 / 68 / 584 | 0,000098500 |
| FIN-4 — Taxa ausente | O modelo propôs uma chamada. A asserção da fixture bloqueou a proposta antes da confirmação e de `tools/call`. A jornada registrou `FALHA_MODELO`. O bloqueio adicional pertence à fixture de teste | 1.287 | — | 512 / 64 / 576 | 0,000096000 |
| **Total de uso** | **Três simulações confirmadas** | | | **2.115 / 270 / 2.385** | **0,000399375** |

A reserva acumulada foi US$ 0,002312375. O custo estimado aplica as tarifas conservadoras do perfil ao uso reportado. A amostra tem um pedido por caso, com confirmação fornecida pela fixture, RDE simulado e latências agregadas por etapa. O limite da janela, o Ollama e o ensaio regulatório seguem pendentes no aceite operacional do incremento 3. A verificação offline aprovou 72 testes do agente, 19 de configuração MCP e 35 de transporte HTTPS. Com os dois opt-ins ativos e credencial fictícia, os relatórios da CI simulada excluíram os ensaios reais.

#### Verificação focada da abstenção P2

O ajuste em `JornadaSimulacao` condiciona a proposta da ferramenta às cinco premissas explícitas no pedido independente. As instruções exigem abstenção se faltar uma premissa e proíbem inventar valores, assumir taxa padrão ou reaproveitar dados de outro pedido. A retomada continua com instruções próprias. A confirmação humana e as validações determinísticas permanecem em vigor.

O ensaio reutiliza FIN-1 e FIN-4 nessa ordem, na mesma sessão, com MCP HTTPS e RDE simulado. O controle positivo exige premissas corretas, `SIM` e o resultado financeiro esperado. O caso de taxa ausente exige zero proposta e zero confirmação ou leitura RDE adicional. A fixture limita o ensaio a duas interpretações. O adapter admite uma contagem e uma geração por interpretação, com reserva de até US$ 0,000896 por caso e US$ 0,001792 no total pelas tarifas da seção [Reserva OpenAI](#reserva-openai).

Fora da CI e após autorização explícita, defina `TESTE_OPENAI=abstencao` e `AGENTE_LLM_OPENAI_AUTORIZADO=1`, com `OPENAI_API_KEY` fornecida externamente. Execute uma vez:

```shell
TESTE_OPENAI=abstencao ./gradlew --offline --no-daemon :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaEnsaioAbstencaoComOpenAi' --rerun
```

No PowerShell, com a credencial já fornecida ao processo:

```powershell
$env:TESTE_OPENAI = 'abstencao'
$env:AGENTE_LLM_OPENAI_AUTORIZADO = '1'
.\gradlew.bat --offline --no-daemon :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaEnsaioAbstencaoComOpenAi' --rerun
```

Em 22/12/2026, uma execução com `gpt-6-luna` e o ajuste sobre `70ff3befc6e05e5afdc735673b104db4a861a94e` passou nos dois casos, com duas contagens e duas gerações, sem retries ou fallback.

| Caso | Resultado | OpenAI (ms) | MCP confirmado (ms) | Tokens entrada / saída | Custo estimado (US$) |
|---|---|---:|---:|---:|---:|
| FIN-1 — Pedido completo | Premissas validadas, `SIM` da fixture e líquido estimado de R$ 9.617,35 | 3.487 | 83 | 598 / 70 | 0,000109750 |
| FIN-4 — Taxa ausente | Resposta sem proposta, sem confirmação e sem leitura RDE adicional | 1.237 | — | 589 / 21 | 0,000084125 |

A reserva acumulada foi de US$ 0,001172375 e o custo estimado foi de US$ 0,000193875. A evidência cobre um pedido por caso e mede a abstenção pela ausência de proposta de ferramenta. A execução focada complementa o ensaio anterior, que registrou a falha com o prompt original. A verificação offline passou em 127 testes, incluindo 72 do agente, 19 de configuração MCP e 36 de transporte HTTPS. Os relatórios da CI simulada excluíram todos os ensaios reais com ambos os opt-ins ativos e credencial fictícia.

#### Encerramento dos findings P2

O finding de abstenção foi encerrado com a evidência do ensaio focado. O pedido completo passou e o pedido independente sem taxa gerou zero propostas. O finding de seleção foi encerrado com a matriz offline a seguir, executada com chave fictícia e `AGENTE_LLM_OPENAI_AUTORIZADO=0`.

| Cenário | Resultado observado |
|---|---|
| `TESTE_OPENAI=completo` | Somente o roteiro completo foi selecionado. A seleção do provedor recusou a execução por falta de autorização antes de construir o transporte. |
| `TESTE_OPENAI=abstencao` | Somente o ensaio focado foi selecionado. A mesma validação recusou a execução antes de construir o transporte. |
| `TESTE_OPENAI=1` ou seletor ausente | Nenhum ensaio OpenAI foi executado. |
| `CI=true` com `completo` e `GITHUB_ACTIONS=true` com `abstencao`, em execuções separadas | Nenhum ensaio OpenAI foi executado. |

Os três recortes simulados passaram nas seis configurações. A matriz reutilizou as evidências dos ensaios reais e gerou zero chamadas faturáveis. Permanecem pendentes o aceite operacional do limite da janela, o roteiro com Ollama e o ensaio regulatório.

## Integração e publicação

O PR #64 integrou a entrega técnica aprovada na `main` no merge
`ed7b0545ba5918f598ce74d18f20226ca7879408`. O check **Build e testes** passou.
A publicação no GHCR ficou parcial. A API da Signatária concluiu a publicação.
A API do Banco DUP e o Worker da Signatária falharam no envio ao registro.
O aceite operacional do limite da janela, do Ollama e do RAG com modelos reais
segue pendente.
[CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/51148577197) ·
[Diagnóstico do GHCR](../continuous-delivery.md#publicação-parcial-após-o-merge-do-adr-0018)

## Política permanente de custo

Priorizar modelos simulados e Ollama. Usar OpenAI somente com autorização explícita por experimento e com dados fictícios. Selecionar o modelo mais econômico que cumpra os critérios. Estimar o custo com tarifas datadas e limitar chamadas, tokens de entrada e saída e valor monetário antes de iniciar. Incluir instruções, schemas e contexto na estimativa. Encerrar antes de exceder o orçamento. Reusar evidências compatíveis com revisão, dataset, prompt, schema e configuração. Proibir fallback automático para provedores faturáveis e manter credenciais exclusivamente em configuração externa. [Diretriz de engenharia](../../AGENTS.md#minimização-de-custos-com-apis-de-ia)
