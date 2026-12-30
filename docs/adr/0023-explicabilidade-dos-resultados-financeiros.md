# ADR 0023 — Explicabilidade dos resultados financeiros

**Status** — Aprovado em revisão arquitetural em 29/12/2026. Incremento 1 tecnicamente concluído, com Code Review aprovado e P2 encerrado. O incremento 1 foi integrado pelo PR #74, com CI pós-merge aprovada e três imagens publicadas no GHCR. Os incrementos 2 e 3 permanecem condicionados à demonstração de benefício adicional para o público de negócio e a nova revisão.

**Base** — `origin/main` em `cd0ad587e660c211e5dcdd807790ad1e8dd15204`.

## Problema e estado atual

Quem analisa uma simulação precisa entender quanto receberia, quais custos foram considerados e por que o líquido pode estar indisponível. No planejamento, precisa entender se a meta foi atingida **entre as Duplicatas consultadas**, qual restrição ou evidência explica o desfecho e quanto faltou quando há diagnóstico monetário. A resposta da CLI exige leitura do contrato JSON para responder a essas perguntas.

| Componente | O que já existe e será reutilizado |
| --- | --- |
| Banco DUP e MCP | Java calcula a simulação e o planejamento sobre a fotografia autorizada. Os resultados carregam estados, motivos e os valores calculáveis. Os schemas e a autorização por ferramenta e vínculo delimitam a chamada. [Simulação](0012-simulacao-de-desconto-de-duplicatas.md) · [Planejamento](0021-planejamento-inteligente-de-financiamento.md#evolução-do-mcp-e-da-cli) |
| CLI | `JornadaSimulacao` confirma a proposta, invoca a ferramenta uma vez, valida `structuredContent` e serializa o resultado para o `stdout`. A validação confere o estado, a coerência com as premissas e o recorte. `ValidacaoPlanejamento` trata as invariantes específicas do planejamento. As falhas MCP são apresentadas com código e mensagem sanitizada. [Guardrails financeiros](0020-seguranca-e-guardrails-de-ia.md#encerramento-do-p2) · [Guia do agente](../agente-financiamento.md) |
| Evidências de negócio | O ADR 0021 já apresenta meta, líquido, diferença, custos, concentração, prazos, exclusões e cobertura em HTML estático, com cinco capturas produzidas após as asserções da fixture HTTPS. O relatório continua como referência de planejamento. [Painel de negócio](0021-planejamento-inteligente-de-financiamento.md#painel-visual-de-negócio) · [Reprodução](../evidencias/planejamento-financiamento/README.md#reprodução) |
| Agente e provedores | O ADR 0022 avalia seleção de ferramenta, premissas e abstenção antes da chamada. O aceite assistido do Terra cobre essa etapa. A fidelidade e a compreensão de uma explicação depois do resultado exigem avaliação própria. [Aceite do ADR 0022](0022-orquestracao-inteligente-de-ferramentas-do-agente-de-financiamento.md#integração-e-publicação) |

## Alternativas e trade-offs

| Alternativa | Benefício | Custo e limite |
| --- | --- | --- |
| Manter JSON e relatório atual | Preserva o caminho de menor custo e as evidências já publicadas. | A leitura dos resultados na CLI continua dependente do contrato. O painel documenta cenários fictícios de planejamento. |
| **Resumo determinístico em Java** | Expõe desfecho, motivos e cobertura no momento do uso. O mesmo resultado produz o mesmo texto. A verificação é local e exata, com custo de inferência zero para o resumo. | Exige manutenção de rótulos e frases curtas por estado. A ordem de leitura é predefinida. |
| **Explicação com composição assistida por modelo** | Pode dar destaque ao fato mais útil entre os motivos já comprovados e organizar os detalhes de leitura. | Acrescenta uma inferência, latência, dependência do provedor e avaliação semântica. O benefício depende de comparação com o resumo Java. |
| Prosa livre gerada a partir do JSON | Permite paráfrases e contextualização mais flexíveis. | Um schema válido ou uma referência existente pode acompanhar uma afirmação falsa. A validação factual de prosa aberta e a exposição de dados ampliam o custo e o risco. Fica fora do piloto. |

## Decisão aprovada

O incremento aprovado oferece **resumo determinístico optativo** com `--resumo` na simulação avulsa, em `--planejar` e em `--auto`. A CLI usa em Java o mesmo resultado validado que publica como JSON em `stdout`. O resumo segue em `stderr` apenas quando solicitado. Planejamento com entrada JSON continua dispensando o modelo de interpretação. Os códigos de saída, a confirmação, a segurança e os contratos do Banco DUP, da Signatária, da RDE e do MCP são preservados. O relatório do ADR 0021 mantém seu gerador e suas capturas. [Uso na CLI](../agente-financiamento.md#resumo-de-negócio-optativo)

| Resultado | Leitura de negócio proposta |
| --- | --- |
| Simulação calculada | Expor líquido estimado quando presente, com saldo remanescente, desconto, IOF e tarifa conforme retornados. Se houver antecipação calculada e líquido indisponível, exibir o motivo correspondente. Tarifa zero continua distinta de tarifa ausente. |
| Planejamento atendido ou insuficiente | Expor meta e, quando disponível, líquido e diferença retornados. Identificar a melhor composição admissível como diagnóstico do recorte. Quando faltar composição admissível, apresentar o motivo e os limites informados que o resultado sustenta, com os valores da composição ausentes. |
| Sem itens, impedimento ou indeterminação | Mostrar o estado e os motivos aplicáveis. Distinguir a falta de evidência financeira de um impedimento comprovado e da ausência de itens. |
| Falha, recusa ou resultado incompatível | Preservar as mensagens sanitizadas e o comportamento de encerramento. Uma recusa de acesso usa a mesma apresentação para Agenda inexistente, alheia ou revogada. |

Nas respostas válidas, explicitar a data comercial da fotografia e o recorte conforme os dados disponíveis. Usar português de negócio e formatação de BRL a partir dos decimais retornados. As ausências permanecem ausências. Os rótulos distinguem valor nominal, saldo remanescente, líquido estimado e diagnóstico. O caráter histórico da simulação e a ausência de decisão de crédito acompanham a leitura. A explicação usa causas expressas pelo resultado e preserva a distinção entre Duplicata inelegível, excluída e elegível fora da composição. Cálculo, arredondamento financeiro, critérios de seleção e decisão permanecem no Banco DUP.

A fixture de insuficiência exibe **meta de R$ 800,00**, **melhor líquido admissível no recorte de R$ 486,87** e **R$ 313,13 de falta para a meta**. A data da fotografia e os detalhes do diagnóstico vêm em seguida. [Captura e asserções](../evidencias/explicabilidade-financeira/README.md)

### Experimento condicionado de composição assistida

Se a avaliação de negócio identificar uma dificuldade de compreensão que o resumo fixo não resolveu, avaliar uma etapa optativa e posterior ao resultado, inicialmente com modelo simulado e depois com Ollama local se houver viabilidade. Java projeta somente categorias de fatos aprovadas para o resultado corrente e fornece referências efêmeras, locais ao turno. O modelo devolve uma seleção ordenada de referências para o detalhamento. Java verifica formato, tamanho, referências únicas e presentes no recorte, além de pertinência ao estado, e renderiza as frases com os valores da resposta original. A conclusão principal, a cobertura e os motivos essenciais são obrigatórios e escolhidos por Java. A relevância da ordem sugerida depende de avaliação com leitores de negócio. Relações causais livres, recomendações, previsões e texto arbitrário do modelo ficam fora do piloto.

A composição assistida recebe somente os fatos mínimos permitidos. Usar categorias e referências opacas sempre que bastarem, mantendo no Java os valores, as datas exatas, os identificadores, o pedido original e as premissas privadas. A etapa opera sem catálogo de ferramentas, memória, persistência ou reconsulta. Só é elegível após um resultado calculável ou diagnóstico monetário válido. Recusa, incompatibilidade ou ausência de resultado financeiro permanecem no caminho determinístico. O JSON validado é entregue antes da inferência. A composição tenta uma única geração, com prazo próprio e contagens de entrada e saída limitadas. Timeout, abstenção, saída inválida ou orçamento insuficiente preservam integralmente o resumo determinístico e o resultado financeiro. A telemetria usa apenas etapa, desfecho, motivo finito, duração e contagens agregadas. Usar os mecanismos existentes de observabilidade e testes antes de acrescentar métricas ou painéis. [Observabilidade de IA](0019-observabilidade-de-ia.md) · [Fronteiras de confiança](0020-seguranca-e-guardrails-de-ia.md#fronteiras-de-confiança)

O piloto proposto usa dados fictícios e custo de API zero. A CI fica isolada de provedores reais. Qualquer ensaio externo posterior exige autorização específica para a nova finalidade e consentimento sobre destino e categorias da projeção antes de enviá-la, inclusive na contagem. O consentimento da interpretação e a confirmação financeira `SIM` cobrem etapas distintas. Reutilizar o controle de orçamento se houver aprovação externa, com o modelo mais econômico que passe nos critérios, estimativa prévia para contagens e gerações, limites de tokens de entrada e saída e reserva acumulada de até **US$ 0,05** por ensaio, somando as etapas faturáveis. Encerrar antes de uma chamada acima do saldo. Preservar destino fixo, credencial externa, `store=false` e bloqueio de fallback faturável. O aceite do Terra no ADR 0022 vale para a orquestração assistida. [Política de custo](0018-ai-evals-reproduziveis.md#política-permanente-de-custo)

## Incrementos e critérios de aceite

| Incremento | Aceite proposto |
| --- | --- |
| **1. Resumo Java e evidências** | Reusar a resposta validada no ponto de apresentação da CLI. Verificar paridade do JSON e dos códigos de saída com e sem apresentação, mesma chamada financeira e zero inferências adicionais. Cobrir os estados, incluindo simulação calculada sem líquido, tarifa zero, insuficiência com e sem diagnóstico, bloqueio e resposta adulterada. Comparar os valores e as ausências contra as asserções das fixtures. |
| **2. Composição assistida, condicionada a benefício adicional demonstrado** | Reusar o ponto de apresentação, fixtures e mecanismos locais de inferência. Exigir zero chamadas adicionais a MCP e RDE. Testar referência inventada, duplicada ou de outro turno, texto ou valor injetado, sugestão incompatível, limites, timeout e abstenção. Os casos bloqueados devem produzir zero inferências de explicação. Testes de contrato com provedor simulado comprovam a projeção mínima, a preservação do JSON e o retorno ao resumo em todas as falhas. A CI mantém zero chamadas a provedores reais mesmo com seletores externos habilitados no ambiente de teste. |
| **3. Aceite de negócio, condicionado a benefício adicional demonstrado** | Comparar as apresentações com os mesmos resultados fictícios, em ordem alternada entre leitores de negócio. Medir acerto e tempo para localizar o desfecho, explicar o motivo, dizer quanto falta quando calculável e reconhecer o recorte histórico. Exigir fidelidade integral nos cenários críticos e correção da dificuldade observada no incremento 1 sem reduzir o acerto nas demais perguntas. Registrar divergências, latência e custo de apresentação. Só propor adoção assistida com ganho demonstrado e aceite operacional do modelo escolhido. A entrega do resumo Java tem aceite independente. |

## Evidências visuais reproduzíveis

`TransporteMcpHttpTests.evidenciaResumoFinanceiro` reutiliza as fixtures de simulação e do painel do ADR 0021. O teste coleta o texto efetivo do `stderr` em simulação com tarifa zero, simulação sem líquido, planejamento insuficiente com diagnóstico e consulta bloqueada. As quatro capturas priorizam o desfecho, o motivo e o alcance da consulta, com rótulos legíveis independentemente da cor. O gerador aplica a apresentação visual ao texto da CLI. [Capturas e reprodução](../evidencias/explicabilidade-financeira/README.md) · [Relatório do ADR 0021](../evidencias/planejamento-financiamento/README.md)

Em eventual fase assistida, acrescentar comparativo pareado e captura da sugestão descartada com preservação do resumo. Se houver ensaio real autorizado, registrar versão do modelo, configuração, entradas fictícias e rubrica. A captura é reproduzível a partir da saída registrada. A qualidade em nova inferência se verifica repetindo a rubrica. Grafana serve como evidência operacional quando a etapa produzir um sinal pertinente.

## Verificação local do incremento 1

Com `CI=true` e modelos simulados, a compilação e o bootJAR do agente passaram com 197 testes. As suítes HTTPS e de configuração MCP do Banco DUP passaram com 69 testes. A fixture confirma a paridade do JSON, a sequência de leituras e a distinção entre tarifa zero e ausente. A regressão de `--auto` exercita planejamento e simulação com resumo e preserva as sete chamadas de interpretação do roteiro. O bootJAR também foi exercitado com entradas rejeitadas nos três modos e uma combinação de opções inválida, com código de saída 1 e sem resultado financeiro.

```powershell
.\gradlew.bat --offline --console=plain :duplicata-escritural-agente-financiamento:build `
    :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'
```

### Encerramento do P2

A publicação do JSON precede a formatação do resumo. Se a formatação falhar, a CLI emite somente `Resumo financeiro indisponível.` em `stderr` e preserva o código de saída da jornada. `PublicacaoResultadoTests` verifica a preservação do JSON e a sanitização da mensagem. As regressões HTTPS focadas de resumo e `--auto` passaram. A saída textual das quatro evidências coincide byte a byte com a original, mantendo as capturas.

No bootJAR, o planejamento com a fixture HTTPS retornou código 0 e JSON idêntico com e sem `--resumo`. Entradas rejeitadas retornaram código 1 nos três modos, com os mesmos canais de saída em cada par. A CLI também rejeitou com código 1 a combinação com `--sessao`, com `--regulacao`, com ambos os modos `--auto` e `--planejar`, com opção desconhecida e a repetição de `--resumo`.

## Integração e publicação

O [PR #74](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/74) integrou o incremento 1 à `main` no merge `20e09bd015222f0cfda0642761266bd2834012ab`. O check **Build e testes** da CI pós-merge foi aprovado. O GHCR publicou as imagens Banco DUP API, Signatária API e Signatária Worker dessa revisão. O deployment remoto permanece postergado. [Registro de publicação](../continuous-delivery.md#publicação-no-merge-do-adr-0023)

## Impactos documentais e aprovação

- O índice registra a aprovação, e o roadmap registra o incremento aprovado em Code Review com o P2 encerrado. O guia do agente documenta o uso e os diagramas da CLI mostram a saída optativa depois da validação.
- O README aponta para o guia e para as capturas. A reprodução reutiliza a política de avaliações do ADR 0018 e a validação do ADR 0020. Os ADRs 0021 e 0022 preservam o histórico de suas entregas.
- A proposta da Wiki inclui as quatro capturas em **Capacidades e contratos** e referências em **Arquitetura** e **Estado e roadmap**. A publicação depende de aprovação e autorização próprias. [Proposta da Wiki](../evidencias/explicabilidade-financeira/proposta-wiki.md)

A aprovação cobre a apresentação determinística nos três modos e seus critérios de aceite. Os incrementos 2 e 3 exigem evidência de que a composição assistida melhora a compreensão em relação ao resumo Java. A revisão deve considerar as respostas e o tempo de leitura nos mesmos cenários fictícios. A fronteira cabe na CLI e no fluxo síncrono existente.
