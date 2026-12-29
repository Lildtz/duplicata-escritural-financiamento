# ADR 0022 — Orquestração inteligente de ferramentas do Agente de Financiamento

**Status** — Decisão formalizada. Incremento 1 aprovado em Code Review. Incremento 2 aprovado em Code Review. Incremento 3 pendente.

**Base** — `origin/main` em `6056efe172704ecd122da8d21e714f81b2db1399`.

## Contexto e decisão

A CLI estabelece a ferramenta de acordo com o modo escolhido pelo operador. A simulação estima o líquido das Duplicatas informadas. O planejamento procura uma composição para uma meta de líquido dentro das restrições informadas. O novo modo optativo `--auto` recebe uma linha de texto e permite que o agente proponha uma das duas operações e suas premissas na mesma geração. A invocação padrão, `--planejar` com texto ou JSON, `--sessao` e `:retomar` preservam os contratos atuais. [ADR 0021](0021-planejamento-inteligente-de-financiamento.md)

No piloto, execute `java -jar JAR_DO_AGENTE --auto`, informe o pedido e confira o nome da operação e as premissas antes de digitar `SIM`.

| Alternativa | Trade-off |
| --- | --- |
| Somente modos explícitos | Menor contexto e seleção previsível. O operador precisa traduzir seu objetivo para uma opção da CLI. |
| Regras de intenção em Java | Seleção reproduzível para padrões previstos. Paráfrases, negativas e pedidos mistos exigem manutenção de regras linguísticas. |
| **Propor ferramenta e premissas na mesma geração** | Reusa a interpretação e a validação existentes. Dois schemas aumentam a entrada quando ambos estiverem autorizados e a qualidade da escolha exige avaliação própria. |
| Classificar e extrair em gerações separadas | Permite instruções mais estreitas por etapa e exige chamadas, latência e tratamento de falhas adicionais. |

## Fluxo e responsabilidades

```mermaid
flowchart LR
    A[Pedido financeiro] --> B[Descoberta financeira autenticada]
    B --> C[O agente sugere uma operação e premissas]
    C --> D{Proposta válida?}
    D -- Não --> E[Esclarecimento ou bloqueio]
    D -- Sim --> F{Operador confirma a operação e as premissas?}
    F -- Não --> G[Cancelamento]
    F -- Sim --> H[Banco DUP executa em Java]
    H --> I[Resultado validado ou falha sanitizada]
```

- **Autorização e confirmação determinísticas.** A CLI consulta uma vez o catálogo MCP financeiro autenticado. Catálogo vazio, paginado, com ferramenta desconhecida ou duplicada, ou com schema divergente, encerra o turno antes da geração. O modelo recebe apenas definições locais para ferramentas descobertas e válidas, até duas. A CLI valida que existe uma única proposta para um desses nomes e confere os argumentos pelo contrato local. Exibe o nome de negócio e o conjunto imutável de argumentos. Só o `SIM` autoriza um `tools/call` com aquela ferramenta e aqueles argumentos. Abstenção, rejeição da proposta ou cancelamento podem ocorrer depois da descoberta e deixam zero chamadas de ferramenta e zero leituras RDE. O Banco DUP volta a verificar o escopo e o vínculo, e a Signatária revalida o Opt-in nas leituras protegidas. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0020](0020-seguranca-e-guardrails-de-ia.md)
- **Qualidade semântica.** A instrução orienta o modelo a simular quando o pedido visa estimar o líquido das Duplicatas informadas e a planejar quando visa selecionar Duplicatas para atingir uma meta. Diante de ambiguidade, premissa ausente, intenção mista, prazo médio, pedido fora do escopo ou ferramenta adequada indisponível, espera-se abstenção. Com uma ferramenta descoberta, a presença dessa ferramenta por si só não justifica sugeri-la. O modelo pode escolher uma operação autorizada inadequada ao pedido ou inventar uma premissa válida pelo schema. A validação e a confirmação garantem o escopo e o consentimento sobre o que foi exibido. A aderência à intenção e às premissas do pedido depende da qualidade medida do modelo e da revisão humana. A CLI fornece orientação fixa em caso de abstenção.
- **Autoridade financeira e regulatória.** O Banco DUP calcula em Java sobre a fotografia autorizada. A CLI valida a resposta e publica o conteúdo estruturado ou uma falha sanitizada. O turno usa o pedido atual e termina sem memória. `--regulacao` conserva a entrada explícita por processo MCP stdio, catálogo e síntese local optativa. A descoberta e o prompt financeiros ficam restritos aos contratos de simulação e planejamento. [ADR 0016](0016-consulta-regulatoria-local.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md)

## Limites de inferência

O modo automático usa Ollama local por padrão e faz uma geração por pedido elegível, sem reenvio ou fallback. Preserva 4 KiB de pedido UTF-8, a janela configurada de 4.096 tokens, a reserva de 1.024 tokens de saída e os 30 segundos compartilhados entre descoberta e interpretação. A CLI recusa propostas com contagem de entrada ausente, não positiva ou superior a 3.072 tokens e rejeita saída reportada acima de 1.024 tokens. As verificações usam a contagem reportada após a geração. Continua pendente verificar com Ollama real, modelo e template do piloto, se `truncate=false` preserva integralmente pedidos no limite com os dois schemas. Uma contagem após a geração pode refletir uma entrada já truncada.

A CLI usa o mesmo seletor de provedor dos modos explícitos. OpenAI em `--auto` exige seleção explícita do provedor, dados fictícios, autorização específica por ensaio, confirmação `ENVIAR` antes da contagem, igualdade de entrada entre contagem e geração e reserva prévia de chamadas, tokens e custo. A contagem constitui uma requisição separada da geração. [ADR 0018](0018-ai-evals-reproduziveis.md)

O adapter OpenAI do incremento 2 aceita um ou dois contratos financeiros distintos. Contagem e geração recebem o mesmo catálogo validado, com propostas paralelas desabilitadas. A jornada recusa o envio sem consentimento e exige `SIM` separadamente antes de executar a ferramenta. O contrato é exercitado por HTTP simulado.

## Incrementos e critérios de aceite

| Incremento | Critérios |
| --- | --- |
| **1. Seleção e confirmação na CLI** | Reusar a jornada, os schemas locais, o cliente MCP e a validação de resposta. Com modelos simulados, verificar as duas escolhas, catálogo com uma ou ambas as ferramentas, proposta para ferramenta ausente, catálogo incompatível, abstenção, argumentos incompletos, múltiplas propostas, cancelamento, EOF, orçamento de contexto e bloqueio do provedor externo. A chamada confirmada deve usar exatamente a operação e os argumentos exibidos. Exercitar regressões dos modos explícitos e da consulta regulatória. |
| **2. Contratos e provedores** | Verificar o novo fluxo contra MCP HTTPS real com RDE simulado, escopos e vínculo, equivalência com o modo explícito, revogação e respostas incompatíveis. Verificar adaptação e orçamento de OpenAI por HTTP simulado, e a seleção explícita na CLI. A CI usa modelos simulados. |
| **3. Avaliação semântica e evidências de negócio** | Medir escolha, premissas e abstenção em pedidos fictícios, incluindo ambiguidade, premissa omitida, intenção mista, pedido regulatório e ferramenta adequada indisponível. Comparar tokens e latência com uma e duas ferramentas e verificar o limite do Ollama com pedido completo. Registrar aceite com capturas rastreáveis. |

### Verificação local do incremento 1

O comando `gradlew.bat --offline --console=plain :duplicata-escritural-agente-financiamento:build`, com `CI=true` e provedores reais desabilitados, gerou o bootJAR e aprovou 161 testes. A suíte inclui seleção e confirmação com modelo simulado, regressões dos modos explícitos e consulta regulatória isolada. Nenhuma chamada foi faturada.

As regressões existentes do Banco DUP, executadas com `gradlew.bat --offline --console=plain :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'`, aprovaram 62 testes de transporte HTTPS e configuração MCP. A integração HTTPS do fluxo automático pertence ao incremento 2.

### Verificação local do incremento 2

Após a habilitação do seletor compartilhado em `--auto`, passaram 64 regressões focadas, sendo 53 de contrato OpenAI com HTTP simulado, dez de seleção de provedor e uma da jornada HTTPS. A fixture distingue o consentimento `ENVIAR` da confirmação financeira e exporta o líquido efetivamente retornado pela simulação. O snapshot revisado preserva as contagens da captura do Grafana.

O build offline do agente aprovou 167 testes e gerou o bootJAR. As suítes `TransporteMcpHttpTests` e `ConfiguracaoMcpTests` do Banco DUP aprovaram 63 testes. O novo cenário HTTPS comparou os resultados dos modos automático e explícito e verificou cancelamento, abstenção, proposta fora do escopo e falha sanitizada de leitura. `OllamaContratoTests` verificou uma única requisição com duas ferramentas e os limites configurados. `OpenAiContratoTests` verificou os dois nomes no catálogo, a igualdade das entradas, a recusa antes de qualquer requisição e o bloqueio da geração com contagem acima de 3.072 tokens. Os provedores usados nas verificações foram simulados. [Capturas e reprodução](../evidencias/orquestracao-financeira/README.md)

## Plano de evidências visuais

As evidências do incremento 2 reutilizam as fixtures financeiras e o painel existente do Grafana. A captura de negócio apresenta a simulação e o planejamento confirmados, a abstenção, o cancelamento, o bloqueio por escopo e a Agenda inacessível durante a leitura. Os cenários usam dados fictícios e modelos simulados. A avaliação semântica com modelo local real e o ensaio no limite da janela pertencem ao incremento 3. [Capturas e reprodução](../evidencias/orquestracao-financeira/README.md)

| Captura | Leitura de negócio e asserção de suporte |
| --- | --- |
| **Seleção automática** | Mostrar pedidos distintos lado a lado, um para estimar o líquido e outro para atingir uma meta. A fixture associa cada pedido ao nome exibido em uma geração. |
| **Confirmação e cancelamento** | Mostrar Agenda, IUDs, custos e, no planejamento, objetivo e tetos. Comparar um `SIM` com um cancelamento. Asserções verificam os argumentos exatos e uma chamada após o `SIM`, contra zero no cancelamento. |
| **Esclarecimento** | Mostrar um pedido ambíguo ou incompleto e a orientação para reformular, sem convite à confirmação. A fixture de abstenção verifica zero chamadas de ferramenta. |
| **Bloqueio** | Mostrar a recusa de OpenAI em `--auto` e, na integração do incremento 2, uma Agenda inacessível após a confirmação. Asserções verificam ausência de transporte ao provedor no primeiro caso e resposta sanitizada sem composição no segundo. |

As páginas **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap** da Wiki são candidatas à atualização após a integração. A publicação exige autorização própria.
