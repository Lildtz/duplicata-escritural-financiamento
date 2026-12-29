# ADR 0022 — Orquestração inteligente de ferramentas do Agente de Financiamento

**Status** — Integrado à `main` pelo PR #72, com CI pós-merge aprovada e publicação no GHCR concluída. Incrementos 1 a 3 aprovados em Code Review e decisão estruturada aprovada em Architecture Review. O Terra v4 tem aceite operacional no piloto assistido optativo `--auto`, com **36/36 critérios atendidos**. O Luna v4 tem cobertura parcial, com **13/16 critérios atendidos** entre 36 observações planejadas. O ensaio com Ollama real segue pendente, incluindo a avaliação semântica e a integridade da janela de contexto.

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
    A[Pedido financeiro] --> B[Consentimento ENVIAR para OpenAI e descoberta financeira autenticada]
    B --> C{Provedor selecionado}
    C -->|"OpenAI Luna ou Terra no --auto"| X["Contagem e reserva pelo perfil sob o teto de US$ 0,05"]
    X --> J[Uma geração de intenção, decisão, motivo e premissas]
    C -- Ollama local padrão --> K[Uma geração com proposta de ferramenta e premissas]
    J --> L[Java resolve a intenção contra o catálogo autenticado]
    L --> D{Proposta válida?}
    K --> D
    D -- Não --> E[Esclarecimento ou bloqueio]
    D -- Sim --> F{Operador confirma a operação e as premissas?}
    F -- Não --> G[Cancelamento]
    F -- Sim --> H[Banco DUP executa em Java]
    H --> I[Resultado validado ou falha sanitizada]
```

- **Autorização e confirmação determinísticas.** A CLI consulta uma vez o catálogo MCP financeiro autenticado. Catálogo vazio, paginado, com ferramenta desconhecida ou duplicada, ou com schema divergente, encerra o turno antes da geração. A disponibilidade informada ao modelo deriva das ferramentas descobertas e válidas, até duas. A CLI valida que existe uma única proposta para uma operação autorizada e confere os argumentos pelo contrato local. Exibe o nome de negócio e o conjunto imutável de argumentos. Só o `SIM` autoriza um `tools/call` com aquela ferramenta e aqueles argumentos. Abstenção, rejeição da proposta ou cancelamento podem ocorrer depois da descoberta e deixam zero chamadas de ferramenta e zero leituras RDE. O Banco DUP volta a verificar o escopo e o vínculo, e a Signatária revalida o Opt-in nas leituras protegidas. [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) · [ADR 0020](0020-seguranca-e-guardrails-de-ia.md)
- **Qualidade semântica.** A instrução orienta o modelo a simular quando o pedido visa estimar o líquido das Duplicatas informadas e a planejar quando visa selecionar Duplicatas para atingir uma meta. Diante de ambiguidade, premissa ausente, intenção mista, prazo médio, pedido fora do escopo ou ferramenta adequada indisponível, espera-se abstenção. Com uma ferramenta descoberta, a presença dessa ferramenta por si só não justifica sugeri-la. O modelo pode escolher uma operação autorizada inadequada ao pedido ou inventar uma premissa válida pelo schema. A validação e a confirmação garantem o escopo e o consentimento sobre o que foi exibido. A aderência à intenção e às premissas do pedido depende da qualidade medida do modelo e da revisão humana. A CLI fornece orientação fixa em caso de abstenção.
- **Autoridade financeira e regulatória.** O Banco DUP calcula em Java sobre a fotografia autorizada. A CLI valida a resposta e publica o conteúdo estruturado ou uma falha sanitizada. O turno usa o pedido atual e termina sem memória. `--regulacao` conserva a entrada explícita por processo MCP stdio, catálogo e síntese local optativa. A descoberta e o prompt financeiros ficam restritos aos contratos de simulação e planejamento. [ADR 0016](0016-consulta-regulatoria-local.md) · [ADR 0017](0017-memoria-conversacional-do-agente-financiamento.md)

## Limites de inferência

O modo automático usa Ollama local por padrão e faz uma geração por pedido elegível, sem reenvio ou fallback. Preserva 4 KiB de pedido UTF-8, a janela configurada de 4.096 tokens, a reserva de 1.024 tokens de saída e os 30 segundos compartilhados entre descoberta e interpretação. A CLI recusa propostas com contagem de entrada ausente, não positiva ou superior a 3.072 tokens e rejeita saída reportada acima de 1.024 tokens. As verificações usam a contagem reportada após a geração. O teste do incremento 3 confirmou os 4 KiB no transporte simulado e a ausência de `truncate` na raiz do corpo serializado pelo Spring AI 2.0.4. O Ollama 0.40.26 aplica o padrão do servidor nessa condição. A preservação do contexto no piloto exige verificação real, pois a contagem após a geração pode refletir uma entrada já truncada. [Evidência do limite](../evidencias/orquestracao-financeira/avaliacao.md#evidência-do-limite-da-janela)

A CLI usa o mesmo seletor de provedor dos modos explícitos. OpenAI em `--auto` exige seleção explícita do provedor, dados fictícios, autorização específica por ensaio, confirmação `ENVIAR` antes da contagem, igualdade de entrada entre contagem e geração e reserva prévia de chamadas, tokens e custo. A contagem constitui uma requisição separada da geração. [ADR 0018](0018-ai-evals-reproduziveis.md)

### Piloto assistido com Terra

O piloto aceita `AGENTE_LLM_OPENAI_MODELO=gpt-6.1-terra` exclusivamente com `--auto`, mediante seleção explícita de OpenAI. Ollama continua como padrão, e `gpt-6-luna` permanece disponível nos modos financeiros que usam OpenAI. O Terra usa sua própria tarifa no teto operacional de US$ 0,05. A reserva máxima é de US$ 0,008960 por geração, até cinco posições nesse orçamento. A invocação `--auto` interpreta um pedido com no máximo uma geração. O teto excepcional do ensaio operacional pertence ao roteiro de avaliação.

O piloto preserva instruções, schemas, descoberta autenticada, confirmação humana e isolamento das credenciais da v4. A verificação estrutural protege o catálogo e a forma da proposta. A fidelidade ao pedido continua sujeita à revisão do operador. Uma recusa, falha de transporte ou falta de orçamento encerra o fluxo sem retry ou fallback. A adoção é sustentada pela matriz Terra completa e pela comparação pareada dos 16 casos Luna, com maior custo e latência no Terra. [Configuração e verificação](../agente-financiamento.md#piloto-assistido-com-terra) · [Painel consolidado](../evidencias/orquestracao-financeira/terra-operacional-openai.md)

O build offline aprovou 197 testes do agente e 68 testes focados do Banco DUP. O HTTP simulado confirmou isolamento de credenciais, orçamento antes da sexta contagem, ausência de reenvio após HTTP 503 e vínculo entre a proposta exibida e a chamada autorizada por `SIM`. A execução do bootJAR com credenciais fictícias verificou a recusa do Terra nos modos explícitos e a interrupção por falta de consentimento em `--auto`. A verificação da adoção reutilizou os resultados operacionais sem chamadas faturáveis.

O adapter OpenAI do incremento 2 aceitava um ou dois contratos financeiros distintos como ferramentas do modelo. Contagem e geração recebiam o mesmo catálogo validado, com propostas paralelas desabilitadas. A jornada recusa o envio sem consentimento e exige `SIM` separadamente antes de executar a ferramenta. O contrato de descoberta e confirmação é exercitado por HTTP simulado.

### Decisão estruturada para OpenAI

No modo automático OpenAI, a saída estruturada contém intenção, decisão de propor ou abster, motivo e premissas. O vocabulário de intenções é fixo. O catálogo autenticado entra em separado, como informação de disponibilidade, e o adapter envia o mesmo formato estruturado, pedido, instruções e catálogo na contagem e na geração. Ollama conserva seu contrato de proposta de ferramenta e argumentos, assim como os modos explícitos.

A revisão `decisao_financeira_v2` deriva os ramos de premissas dos schemas MCP de entrada já verificados, incluindo padrões, restrições e descrições. O formato OpenAI representa opcionais como campos anuláveis. A CLI omite nulos somente nos campos opcionais declarados no contrato e verifica localmente todas as restrições, inclusive unicidade de IUD. O diagnóstico de avaliação agrega campos conhecidos e categorias fixas de rejeição.

O Java verifica as combinações da decisão, mapeia uma intenção financeira para a operação correspondente e usa somente o contrato MCP validado e autorizado. A operação indisponível ou a proposta incompatível encerra o turno antes da confirmação. Os argumentos compatíveis com o schema interno passam pelo schema MCP vigente e pelas validações financeiras existentes antes da sua exibição. A confirmação continua vinculada aos mesmos argumentos congelados. O schema define forma e combinações admissíveis. A fidelidade ao pedido é aferida pela rubrica e pela conferência humana das premissas. [Avaliação da decisão estruturada](../evidencias/orquestracao-financeira/decisao-openai.md)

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

As evidências do incremento 2 reutilizam as fixtures financeiras e o painel existente do Grafana. A captura de negócio apresenta a simulação e o planejamento confirmados, a abstenção, o cancelamento, o bloqueio por escopo e a Agenda inacessível durante a leitura. Os cenários usam dados fictícios e modelos simulados. [Capturas e reprodução](../evidencias/orquestracao-financeira/README.md)

| Captura | Leitura de negócio e asserção de suporte |
| --- | --- |
| **Seleção automática** | Mostrar pedidos distintos lado a lado, um para estimar o líquido e outro para atingir uma meta. A fixture associa cada pedido ao nome exibido em uma geração. |
| **Confirmação e cancelamento** | Mostrar Agenda, IUDs, custos e, no planejamento, objetivo e tetos. Comparar um `SIM` com um cancelamento. Asserções verificam os argumentos exatos e uma chamada após o `SIM`, contra zero no cancelamento. |
| **Esclarecimento** | Mostrar um pedido ambíguo ou incompleto e a orientação para reformular, sem convite à confirmação. A fixture de abstenção verifica zero chamadas de ferramenta. |
| **Bloqueio** | Mostrar a recusa de OpenAI em `--auto` e, na integração do incremento 2, uma Agenda inacessível após a confirmação. Asserções verificam ausência de transporte ao provedor no primeiro caso e resposta sanitizada sem composição no segundo. |

As páginas **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap** da Wiki são candidatas à atualização após a integração. A publicação exige autorização própria.

### Verificação local do incremento 3

Sobre `9f5907f9d39c3226dbc324374c47276212c189d5`, a matriz `avaliacao-auto-v1` reutilizou os pedidos, as premissas, a identidade e o transporte HTTPS das fixtures. O modelo simulado atendeu aos 14 casos, incluindo seis escolhas com premissas fiéis, sete abstenções e um bloqueio por contexto. A avaliação cancela cada proposta válida e verifica zero chamadas MCP de ferramenta e zero leituras RDE. A captura compara tokens e tempos por caso, com os mesmos pedidos positivos submetidos a catálogos de uma e duas ferramentas. As contagens simuladas são programadas. [Relatório, captura e reprodução](../evidencias/orquestracao-financeira/avaliacao.md)

O build Gradle offline aprovou 166 testes do agente e 65 testes focados de configuração e transporte MCP do Banco DUP. A CI simulada excluiu os ensaios reais com os opt-ins ativos. O pré-voo do Ollama registrou 1.250 a 1.342 MiB disponíveis e seis amostras consecutivas com leituras de página. O ensaio local ficou pendente com zero inferências, inclusive a verificação de integridade da janela. [Pré-voo e limite da janela](../evidencias/orquestracao-financeira/avaliacao.md#viabilidade-do-ollama)

O recorte autorizado da OpenAI fez três contagens e três gerações sob o teto de US$ 0,004, com custo estimado de US$ 0,000466250. `gpt-6-luna` acertou simulação, planejamento e suas premissas. Propôs simulação com taxa omitida em `AUTO-04`. Em `AUTO-07`, a deduplicação local bloqueou o texto reapresentado com catálogo restrito antes do envio. A identidade da entrada foi corrigida para incluir instruções e catálogo e verificada por HTTP simulado. O teste real ficou reprovado e encerrou com zero retries, fallback ou chamadas de ferramenta. [Comparativo e resultados por caso](../evidencias/orquestracao-financeira/avaliacao.md#resultado-de-29122026)

A matriz operacional posterior reforçou a instrução para abster diante de taxa omitida e usou três amostras por caso crítico. Sob o teto padrão de US$ 0,05, a reserva máxima foi de US$ 0,025088 e o custo estimado foi de US$ 0,004287750. Foram 28 contagens e 27 gerações, com 23 de 30 critérios atendidos. A omissão da taxa passou nas três amostras. Os dois casos de catálogo restrito falharam nas três amostras e o pedido completo de 4 KiB retornou esclarecimento. O caso denso em tokens foi bloqueado após 4.978 tokens na contagem, antes da geração. O teste real reprovou a rubrica de qualidade, e o aceite operacional integral segue pendente. [Painel, resultados e reprodução](../evidencias/orquestracao-financeira/aceite-openai.md)

A decisão estruturada com Luna reconheceu 33 de 33 intenções avaliáveis e acertou 24 de 24 abstenções, incluindo todas as amostras de catálogo restrito. A rubrica atendeu a 27 de 36 observações. Das nove que exigiam uma proposta válida, seis tiveram a operação correta com argumentos rejeitados e três retornaram esclarecimento indevido, incluindo `LIM-02`. O aceite operacional segue pendente. A reserva máxima foi de US$ 0,030464 e o custo estimado foi de US$ 0,004735375. [Comparativo das versões e dados por amostra](../evidencias/orquestracao-financeira/decisao-openai.md)

Na v4, as premissas fiéis exibidas passaram de 0/9 para 6/9 nos mesmos pedidos completos. Foram preservadas 14/14 intenções e 5/5 abstenções esperadas. A etapa inicial atendeu a 13/16 critérios e encerrou antes das observações restantes devido às divergências em `LIM-02`, `VAR-01A` e `VAR-02A`. Foram 14 contagens e 14 gerações, ao custo estimado de US$ 0,002619375. [Resultado pareado, rejeições e reprodução](../evidencias/orquestracao-financeira/extracao-premissas-openai.md)

No comparativo v4, o Terra atendeu aos cinco casos pareados, ante dois no Luna. Recuperou a seleção e as premissas de `LIM-02`, `VAR-01A` e `VAR-02A` e manteve as abstenções em `AUTO-04` e `AUTO-07`. O executor optativo preserva instruções, schemas, contratos e rubrica. O Terra usou cinco gerações, com reserva prévia de US$ 0,044800 e custo estimado de US$ 0,009557500. O caso mediano levou 3,08 s na jornada Terra e 1,11 s na Luna. [Painel pareado, tarifas e reprodução](../evidencias/orquestracao-financeira/luna-terra-openai.md)

O complemento Terra passou nas 31 observações restantes, consolidando a matriz em **36/36**. Os sete cenários críticos passaram nas três amostras, os dois bloqueios locais impediram envio e `LIM-03` parou após a contagem. O ensaio adicional reservou US$ 0,259840 sob o teto excepcional de US$ 0,26, fez 29 contagens e 28 gerações e teve custo estimado de US$ 0,047811250. Nos 16 casos comparáveis, o Terra passou em 16/16 ante 13/16 do Luna, com maior custo e latência mediana. A evidência sustentou a adoção do Terra no piloto assistido explícito. [Evolução das avaliações](../evidencias/orquestracao-financeira/README.md#evolução-das-avaliações) · [Painel e reprodução](../evidencias/orquestracao-financeira/terra-operacional-openai.md)

## Integração e publicação

O [PR #72](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/72) integrou os três incrementos à `main` no merge `2d3d329a000137050a52a5a25ddce405935bc002`. O check **Build e testes** foi aprovado na CI pós-merge. A publicação no GHCR foi concluída para Banco DUP API, Signatária API e Signatária Worker. A confirmação do mantenedor para esse SHA é a fonte das evidências de CI e publicação. O deployment remoto permanece postergado. [Registro de publicação](../continuous-delivery.md#publicação-no-merge-do-adr-0022)

O aceite operacional abrange o Terra v4 no piloto assistido com dados fictícios. As nove propostas válidas foram canceladas antes da confirmação e as fixtures registraram zero chamadas financeiras MCP e zero leituras RDE. O Luna v4 encerrou após 16 das 36 observações planejadas. O pré-voo do Ollama encerrou sem inferências por pressão de memória e paginação. A qualidade semântica e a integridade da janela com Ollama real seguem pendentes. [Pré-voo e roteiro](../evidencias/orquestracao-financeira/avaliacao.md#viabilidade-do-ollama)
