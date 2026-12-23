# ADR 0019 — Observabilidade de IA

**Status** — Aceito em revisão arquitetural. Incremento 1 aprovado em Code Review, com o finding P2 encerrado. Incremento 2 aceito localmente, com os dois findings P2 aprovados em Code Review. Incremento 3 aprovado em Code Review. Entrega técnica concluída e integrada à `main`, com CI pós-merge aprovada e publicação concluída no GHCR.

## Contexto e decisão

O agente financeiro e o executável regulatório precisam indicar tempo, resultados e consumo de inferência. O processo local pode terminar entre dois scrapes. O Banco DUP e a Signatária já usam Micrometer, Prometheus, Grafana provisionado e testes PromQL. O ADR 0018 oferece cenários fictícios reproduzíveis e define autorização e limites para provedores faturáveis. [Observabilidade](../observabilidade.md) · [ADR 0018](0018-ai-evals-reproduziveis.md)

Reutilizar o registry Prometheus do Micrometer dentro de cada CLI e capturar os totais em OpenMetrics ao encerrar o processo, com ativação explícita. Para inspecionar uma execução, importar o snapshot com o `promtool` já adotado. O modo normal conserva o ciclo de vida, a saída e os códigos da CLI. Um listener sujeito a scrape exigiria coordenação do encerramento de cada processo. Somente logs estruturados deixariam as métricas agregadas dependentes de outro mecanismo de consulta. A coleta em lote resolve o ciclo de vida curto com diagnóstico disponível após a execução. Uma saída forçada ou uma operação ainda em curso durante a finalização pode deixar a execução sem evidência completa.

## Incremento 1 — Inferência e orçamento

| Sinal | Semântica |
|---|---|
| `ia_inferencia_seconds_{count,sum}` | Um Timer por tentativa no adapter de inferência. Operações `contagem` e `geracao` na OpenAI, `geracao` no Ollama do agente e `geracao` e `embedding` no Ollama regulatório. Resultados `sucesso`, `resposta_invalida`, `timeout` e `falha`. O resultado descreve a fronteira da inferência, inclusive sua validação no adapter, e pode diferir do resultado da jornada. A verificação de residente e as consultas de identidade do modelo no Ollama regulatório ficam fora da medição. |
| `ia_tokens_total` | Tokens reportados por operação e direção. Embeddings contabilizam a entrada. Na CLI financeira, exigir ambos os campos da geração. Para Ollama, os metadados produzidos pelo Spring AI confirmam a presença dos dois campos quando também há motivo de término. Contagens preliminares OpenAI são chamadas distintas e ficam fora dos totais de geração. |
| `ia_uso_indisponivel_total` | Gerações e embeddings sem uso validável. Inclui falhas de transporte. O valor zero reportado continua sendo zero no contador de tokens quando os demais metadados são válidos. |
| `ia_custo_estimado_dolares_total` | Estimativa conservadora OpenAI em USD com o uso validado do modelo e tier autorizados. O cálculo inteiro em nanodólares reutiliza as tarifas de 22/12/2026 do orçamento e é convertido para USD na publicação da métrica. Resposta com proposta inválida pode ter uso válido. A estimativa é diagnóstico e a reserva continua sendo o controle de gastos. Para Ollama local o custo de API é inaplicável. [Tarifas e limites](0018-ai-evals-reproduziveis.md#reserva-openai) |
| `ia_orcamento_bloqueios_total` | Recusa do controle OpenAI antes da contagem ou antes da geração, incluindo repetição ou encerramento do experimento. O bloqueio não cria uma tentativa de inferência para a operação recusada. |

As únicas labels próprias são `provedor`, `operacao`, `resultado` e `direcao`, com os valores acima e direções `entrada` e `saida`. O timer publica contagem, soma e o gauge auxiliar de máximo do registry. O teto teórico, contando essas três séries por combinação do timer, é de 45 séries para o agente e 29 para o regulatório, sem buckets nem exemplares. Prompts, argumentos, respostas, dados financeiros, credenciais, IDs, nomes de modelos e mensagens de exceção ficam fora dos snapshots. A ativação dos medidores não autoriza chamadas, cria retries ou altera reservas, prazos e regras de negócio. A CI segue com modelos simulados e ignora a ativação de exportação pelo ambiente.

### Captura e leitura do incremento 1

1. Configure `IA_METRICAS_DIRETORIO` com o caminho absoluto de um diretório existente, privado e fora dos arquivos versionados. Execute a CLI com dados fictícios. O agente repassa ao subprocesso regulatório somente essa opção adicional do ambiente. A instrumentação mantém o stdout stdio reservado ao protocolo.
2. Cada JVM com medições cria um subdiretório exclusivo `agente-*` ou `regulacao-*` e publica `snapshot.openmetrics` por renomeação atômica. Use somente o arquivo final. Falha na inicialização desativa a coleta. Falha de registro invalida o conjunto de medições do processo, e a captura é suprimida se houver inferência em curso. Falhas de exportação não publicam um arquivo final. Esses casos preservam o resultado, as exceções e as decisões de orçamento da jornada. O timestamp Unix em segundos com milissegundos identifica o instante da captura. A unicidade do subdiretório protege inclusive processos que encerram no mesmo milissegundo. O caminho é metadado de arquivo e fica fora das séries.
3. Importe **um arquivo por diretório TSDB vazio** com `promtool tsdb create-blocks-from openmetrics <snapshot> <tsdb>`, antes de iniciar o Prometheus. Use a imagem existente `prom/prometheus:v3.13.5`, uma configuração sem jobs de scrape para a inspeção e a TSDB isolada do volume operacional. Consulte a amostra com `promtool query instant --time=<timestamp> <url-prometheus> ia_inferencia_seconds_count`. Uma média da execução é a soma da duração dividida pela contagem das mesmas operações. [Importação OpenMetrics](https://prometheus.io/docs/prometheus/latest/storage/#backfilling-from-openmetrics-format)
4. Cada arquivo contém **totais desde o início da JVM**, com uma amostra final por série. Leia a amostra no timestamp da captura. Para comparar execuções, consulte cada snapshot de forma independente. Use um novo diretório TSDB também ao reproduzir uma importação. Concatenar arquivos, importar dois snapshots na mesma TSDB ou calcular `rate()`, `increase()` ou delta entre processos confunde reinício, repetição e consumo real. A ausência de uma série indica ausência de medição para aquela combinação.

**Viabilidade anterior à instrumentação.** Em 22/12/2026, o Micrometer Prometheus `1.17.4` gerou a amostra OpenMetrics com timestamp explícito. Em container sem rede externa, o `promtool` `3.13.5` criou um bloco e o Prometheus da mesma imagem devolveu 123 tokens, uma inferência e soma de 0,025 s. O teste usou valores sintéticos e uma TSDB temporária sem coleta ativa.

**Verificação local do incremento 1.** Os builds Gradle offline passaram com 73 testes do agente e 63 testes regulatórios. A verificação dos chamadores executou 55 testes focados de configuração e transporte MCP no Banco DUP. A execução simulou a CI com os seletores de ensaios reais ativos, credencial fictícia e autorização OpenAI desativada. Um processo regulatório com Ollama simulado produziu um snapshot ao encerrar. Após a importação isolada, o Prometheus apresentou uma geração, 42 tokens de entrada e sete de saída. Com `CI=true` e a mesma opção de captura, o processo não gerou outro snapshot.

**Encerramento do finding P2.** Passaram 94 testes focados offline com modelos simulados, 45 do agente e 49 do módulo regulatório. As regressões verificaram a preservação dos resultados, das exceções e das recusas de orçamento diante de falhas da telemetria. Também verificaram a supressão da captura após falha de registro ou durante uma inferência e a ausência de arquivo final em caso de falha de exportação.

## Incremento 2 — Jornadas e correlação

O timer `ia_jornada_seconds_{count,sum,max}` mede uma ocorrência por etapa executada. As labels próprias são `jornada`, `etapa` e `resultado`, com valores fixos no código ou derivados de enums internos. A descoberta MCP inclui a negociação e a leitura do catálogo de ferramentas. A confirmação mede a espera pela entrada local e essa espera continua excluída do prazo ativo da simulação.

| Componente | Etapas | Resultados observáveis |
|---|---|---|
| Agente financeiro | `turno`, `mcp_descoberta`, `interpretacao`, `confirmacao`, `mcp_chamada` | Sucesso, proposta rejeitada, abstenção sem proposta, confirmação, cancelamento, recusa da ferramenta, timeout e falha. Só se mede `mcp_chamada` após uma confirmação válida. |
| Cliente regulatório do agente | `consulta_cliente`, `mcp_descoberta`, `mcp_chamada` | Sucesso ou falha por etapa e timeout no limite do subprocesso. |
| Regulatório | `mcp_servidor`, `consulta`, `recuperacao_lexical`, `recuperacao_semantica`, `sintese` | Resultado da recuperação, ausência de evidências ou cobertura, recuperação indisponível, síntese gerada, abstenção da síntese e falha de síntese com as evidências regulatórias preservadas. O servidor também mede as chamadas recusadas. A síntese sem evidências regulatórias é registrada quando solicitada. |

O resumo `ia_recuperacao_fichas_{count,sum,max}` registra uma amostra por consulta regulatória concluída. A amostra é o tamanho da lista final de evidências regulatórias recuperadas, depois do filtro temporal e do limite de recuperação, entre zero e cinco. Uma falha de síntese conserva a amostra das evidências regulatórias retornadas. Consultas rejeitadas antes da recuperação e falhas sem resultado ficam fora da contagem. O resumo tem uma única combinação, sem labels.

| Componente | Combinações máximas de `jornada`, `etapa` e `resultado` | Séries de jornada | Séries de quantidade |
|---|---|---:|---:|
| Agente financeiro | `turno` (6), `mcp_descoberta` (2), `interpretacao` (5), `confirmacao` (3), `mcp_chamada` (4) | 60 | 0 |
| Cliente regulatório do agente | `consulta_cliente` (3), `mcp_descoberta` (2), `mcp_chamada` (2) | 21 | 0 |
| Regulatório | `mcp_servidor` (3), `consulta` (6), `recuperacao_lexical` (4), `recuperacao_semantica` (4), `sintese` (5) | 66 | 3 |

Cada combinação publica três séries no Micrometer Prometheus 1.17.4, a contagem `_count`, a soma `_sum` e o gauge auxiliar `_max`. O teto teórico somado dos dois modos do agente é de 81 séries, com até 60 no modo financeiro e 21 no modo regulatório por JVM. O executável regulatório tem até 69 por JVM. Esses limites cobrem somente as métricas deste incremento, sem buckets, quantis ou exemplares.

A coleta usa a ativação e o registry do incremento 1. Cada JVM mantém as próprias séries. A captura pode incluir `spans.jsonl` ao lado de `snapshot.openmetrics`, com um registro por span concluído, contendo estágio, resultado, início UTC, duração, `traceId`, `spanId` e `parentSpanId`. Os registros ficam em memória até o encerramento, com limite de 4.096 spans por JVM. Ao ultrapassar o limite, a captura conserva as métricas e suprime o arquivo de spans. Falha de registro de métrica ou etapa em curso suprime a captura do processo. Os spans das CLIs usam o SDK OpenTelemetry local e o diretório explícito da captura, sem exportador de rede.

Cada interação financeira ou consulta regulatória do agente inicia um trace. O cliente HTTPS injeta apenas `traceparent`. A API do Banco DUP reutiliza a observação HTTP do Spring na thread do adaptador MCP, inclusive durante as chamadas RDE. No stdio, o agente envia apenas `traceparent` em `params._meta` de `tools/call`. O servidor usa o contexto W3C válido como pai do span da ferramenta e cria uma raiz local quando o contexto está ausente ou inválido. O stdout do subprocesso permanece reservado ao protocolo. IDs técnicos ficam exclusivamente nos logs de spans e no contexto de propagação. Prompts, argumentos, respostas, identificadores de negócio, credenciais, conteúdo de evidências regulatórias, baggage e mensagens de exceção ficam fora da telemetria adicionada.

**Verificação local.** Passaram 199 testes offline com modelos simulados e fixtures do ADR 0018, sendo 79 do agente, 64 do regulatório e 56 da configuração e do transporte MCP do Banco DUP. O transporte HTTPS verifica o trace até a leitura RDE da simulação confirmada. Os casos de cancelamento, abstenção e proposta rejeitada verificam a ausência de chamadas financeiras. No stdio são verificadas a relação pai-filho, as etapas de recuperação e síntese, a preservação das evidências regulatórias em falha do modelo e a ausência de dados de negócio nos artefatos de telemetria. Uma consulta lexical com as duas CLIs empacotadas confirmou dois snapshots separados, spans pai e filho no mesmo trace e supressão das capturas com `CI=true`.

### Aceite do incremento 2

Os dois findings P2 foram aprovados em Code Review. Cinco regressões focadas passaram offline com as fixtures simuladas. O aceite local reúne essas evidências e a verificação do incremento registrada acima.

- **Quantidade efetiva de evidências regulatórias.** A regressão stdio confirma o resumo de consultas com zero ou mais evidências regulatórias e inclui as evidências regulatórias preservadas após falha de síntese. A falha injetada no registro do resumo preserva o resultado da consulta e impede a publicação da captura incompleta.
- **Teto de séries.** Os testes de saturação confirmam 60 séries no agente financeiro, 21 no cliente regulatório e 69 no executável regulatório, contando `_count`, `_sum` e `_max`. As regressões financeira e stdio confirmam que pedidos, evidências regulatórias e identificadores de trace distintos reutilizam as séries existentes.

## Incremento 3 — Dashboard e evidências visuais

A revisão transversal de nomenclatura foi aprovada. Os rótulos seguem o [glossário](../glossario.md), com os identificadores MCP e métricas preservados.

O Grafana provisiona **Banco DUP — Observabilidade de IA** pelo datasource existente. O dashboard usa consultas instantâneas para ler os totais da JVM e calcular a latência média por etapa. A inspeção usa uma TSDB e um snapshot por replay, separados do volume operacional. Séries ausentes conservam a indicação **Sem dados**.

As três fixtures offline geraram capturas para inferência e orçamento, jornada financeira via HTTPS e recuperação e síntese via stdio. As 20 expressões PromQL foram executadas com `promtool` em cada captura. Os 60 vetores coincidiram com os resultados do Prometheus e do datasource do Grafana. As imagens do navegador local registram os recortes com dados fictícios e modelos simulados, com revisão, versões, janela UTC e instruções de reprodução. [Capturas e validação](../evidencias/observabilidade/README.md) · [Reprodução](../observabilidade-ia.md)

A atualização da Wiki permanece condicionada à integração e à autorização de publicação, com prioridade para **Arquitetura**, **Consulta regulatória** e **Estado e roadmap**.

## Integração e publicação

O [PR #66](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/66) integrou os três incrementos à `main` por Merge Commit, preservando o histórico incremental. A CI pós-merge foi aprovada para `fb6d5667f927814267df19685fd3a57ef4a1169d`. A publicação no GHCR concluiu para a API de Financiamento do Banco DUP e para a API e o Worker da Signatária.

A publicação nesta revisão recuperou os dois componentes afetados pelas falhas do ADR 0018. A causa do erro anterior `unknown blob` permanece indeterminada. [Registro de Continuous Delivery](../continuous-delivery.md#recuperação-da-publicação-no-merge-do-adr-0019)
