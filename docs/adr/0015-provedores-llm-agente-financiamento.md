# ADR 0015 — Seleção do provedor de LLM do Agente de Financiamento

**Status** — Aceito em Architecture Review. Os três incrementos foram aprovados em Code Review e integrados à `main` pelo PR #56. O aceite operacional com LLMs reais permanece pendente.

## Contexto

O agente local do [ADR 0014](0014-agente-local-de-financiamento.md) usa Ollama e já recebe um `ChatModel` em sua jornada. A evolução prevista no [roadmap](../roadmap.md#múltiplos-provedores-de-llm) permite usar OpenAI por escolha explícita e mantém o fluxo padrão de inferência local sem cobrança por chamada.

## Decisão

- A CLI compõe um único `ChatModel` por execução. A configuração carrega opções e transporte do provedor selecionado. `ClienteMcpFinanciamento` mantém a sessão HTTPS, o Bearer e a descoberta dos schemas. `JornadaSimulacao` interpreta, valida, confirma e coordena a execução pelo MCP.
- A seleção externa usa `AGENTE_LLM_PROVEDOR=ollama|openai`. A ausência do seletor usa Ollama local, com os parâmetros do ADR 0014. Valor vazio ou desconhecido encerra a inicialização. A seleção de OpenAI exige `AGENTE_LLM_OPENAI_MODELO` e `OPENAI_API_KEY`. A presença da chave por si só é inerte. Falhas encerram a execução com diagnóstico seguro, sem reenvio automático ou troca de provedor.
- A entrega original usou `spring-ai-openai:2.0.4` e o transporte oficial `openai-java-client-okhttp:4.101.0`. O `ChatModel` usava Chat Completions via HTTPS, timeout de 30 s, retries do SDK zerados, `store=false` e 1.024 tokens em `max_completion_tokens`. O transporte controla redirecionamentos e o corpo de uso único impede reenvios do próprio cliente HTTP, inclusive em 503 com `Retry-After: 0`. [Spring AI 2.0.4](https://raw.githubusercontent.com/spring-projects/spring-ai/v2.0.4/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatModel.java) · [Transporte atual](#transporte-responses-com-reserva-prévia)
- O piloto OpenAI usa dados fictícios. A CLI informa antes da entrada que o pedido e a definição da ferramenta serão enviados para inferência externa potencialmente faturável. A confirmação posterior autoriza a execução MCP. A chave OpenAI e o Bearer MCP ficam restritos a seus respectivos transportes. Prompts, argumentos, respostas e credenciais ficam fora de logs e traces. A documentação do piloto registra a possibilidade de retenção em logs de monitoramento de abuso do provedor. [Controles de dados da OpenAI](https://developers.openai.com/api/docs/guides/your-data)
- O `ChatModel` recebe uma ferramenta somente descritiva. A jornada exige uma única proposta com nome e argumentos válidos, apresenta as premissas e executa até um `tools/call` com os mesmos argumentos após `SIM`. A CLI valida e apresenta o resultado estruturado em Java. O Banco DUP aplica autorização e cálculo determinístico. A Signatária revalida o Opt-in. [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md) · [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md)

## Alternativas e trade-offs

A composição explícita reaproveita o contrato existente e permite testar qual cliente é construído em cada execução. Starters com autoconfiguração reduziriam o código de montagem e ampliariam a configuração efetiva a verificar, inclusive os retries do SDK. Uma interface própria ou um roteador duplicaria a abstração do Spring AI para uma escolha feita na inicialização. O custo da opção escolhida é manter o mapeamento de opções por provedor e verificar seus contratos HTTP. OpenAI acrescenta latência, dependência externa e custo por uso.

## Transporte Responses com reserva prévia

A migração foi aprovada em Code Review. O aceite operacional com a OpenAI permanece pendente.

O incremento 3 do ADR 0018 substitui Chat Completions no adapter OpenAI por `POST /v1/responses/input_tokens` e `POST /v1/responses`, usando o SDK OkHttp 4.101.0 existente. A contagem de Responses inclui as instruções, o pedido, as premissas retomadas e o schema da ferramenta. O adapter verifica a equivalência dos campos de entrada antes da contagem e mantém `ChatModel` na fronteira com a jornada.

A seleção OpenAI exige autorização explícita do ensaio antes da primeira solicitação externa. A contagem é gratuita e consome parte do prazo de interpretação. A geração fica condicionada à contagem válida, ao prazo restante e à reserva prévia. Descoberta MCP, contagem e geração dividem os mesmos 30 s. Permanecem o limite de 23 s para o MCP e os 70 s ativos, excluída a espera pelo `SIM`. [Contagem e cobrança](https://help.openai.com/en/articles/4936856-understanding-and-counting-tokens) · [Reserva OpenAI](0018-ai-evals-reproduziveis.md#reserva-openai)

A geração usa `max_output_tokens=1024`, `store=false` e uma função descritiva com escolha automática e chamadas paralelas desabilitadas. A jornada valida os argumentos contra o schema MCP e pede um novo `SIM`. Cada interação envia no máximo uma geração e executa até um `tools/call` local. O adapter usa corpo de uso único nos dois POSTs, sem retry, redirecionamento ou fallback. A retomada mantém as premissas na CLI. O aceite operacional do transporte requer autorização própria e continua pendente.

## Incrementos e aceite

| Incremento | Escopo e verificação |
| --- | --- |
| 1. Isolar a construção do Ollama | Compor o Ollama na CLI e manter a injeção de `ChatModel` na jornada. Reusar o contrato HTTP simulado e ajustar a fixture optativa para a nova composição. |
| 2. Selecionar o provedor | Verificar padrão Ollama, chave isolada inerte, rejeição antecipada de configuração inválida e seleção explícita de OpenAI. Usar HTTP simulado e chave fictícia para verificar schema, opções, credenciais isoladas e uma única tentativa em falhas, sem fallback. |
| 3. Revalidar a jornada comum | Exercitar confirmação, propostas inválidas, resultado estruturado, segurança e limites com modelo e RDE simulados. Verificar o orçamento compartilhado de 30 s entre descoberta MCP e interpretação, conforme o ADR 0014. O tempo de descoberta deve reduzir o prazo disponível ao modelo. Esgotar o orçamento deve encerrar a etapa sem confirmação nem `tools/call`. Manter a espera pela confirmação fora dos 70 s de processamento ativo e o limite de 23 s para a chamada MCP. |

A implementação anterior concedia até 30 s à interpretação após a descoberta. O incremento 3 usa o mesmo início monotônico para computar os 30 s desde a descoberta e os 70 s de processamento ativo. O modelo recebe o tempo que restou da descoberta. Se a etapa inicial esgotar o prazo, a jornada retorna `TEMPO_MODELO_ESGOTADO` antes da confirmação. A espera por confirmação continua fora do prazo ativo.

## Evidências do incremento 1

O Gradle Wrapper em modo offline compilou o agente e gerou o bootJAR. Passaram 2 testes em `OllamaContratoTests`, 19 em `ConfiguracaoMcpTests` e 29 em `TransporteMcpHttpTests`. A demonstração optativa com Ollama real ficou desabilitada. A verificação abrangeu o contrato HTTP simulado do Ollama e a regressão de configuração e transporte MCP.

## Evidências do incremento 2

O Gradle Wrapper em modo offline gerou o bootJAR e aprovou 65 testes focados. A suíte do agente aprovou 8 testes de seleção, 7 de contrato OpenAI e 2 de contrato Ollama. A regressão MCP aprovou 19 testes de configuração e 29 de transporte, com a demonstração de Ollama real desabilitada.

Os contratos usam credenciais fictícias e HTTP simulado. A seleção e os testes de transporte verificam o padrão Ollama, a habilitação explícita de OpenAI, o isolamento das credenciais, o schema, o limite de tokens, a proteção do prompt em DEBUG e uma única tentativa em 429, 503 com `Retry-After: 0` e timeout. Redirecionamentos HTTP 302 e 307 são recusados. A validação operacional com modelos reais tem evidência separada.

## Evidências do incremento 3

O Gradle Wrapper em modo offline gerou o bootJAR do agente e aprovou 12 casos focados. Os seis casos de `JornadaSimulacaoTests` verificaram esgotamento na descoberta, uso do tempo restante, cancelamento sem reenvio, rejeição de proposta no limite de 30 s, espera de confirmação e propostas ausentes ou múltiplas. O teste anterior de expiração de 30 s por HTTPS foi substituído pela regressão focada com relógio controlado.

Seis casos de `TransporteMcpHttpTests` revalidaram confirmação, rejeição de proposta inválida, resultado estruturado, schemas e logs, TLS e autorização com modelo e RDE simulados. A revisão reutiliza a evidência dos contratos dos provedores registrada no incremento 2. A validação operacional com modelos reais permanece separada.

## Integração, publicação e aceite operacional

O [PR #56](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/56) integrou os três commits à `main` no merge `97c1c407e459bdea737032f34c4986b582283a3e`. O check **Build e testes** foi aprovado na revisão candidata `2900f91db4b0986cd2f363758c79d8936f35a767`, com build completo e testes PromQL. A CI pós-merge foi aprovada para o SHA do merge. [CI do PR](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50523446974)

A publicação das imagens do merge do PR #56 no GHCR terminou com falha. A recuperação foi validada na revisão do PR #58, com os três digests da plataforma confirmados. A CLI é executada pelo bootJAR e fica fora da matriz de imagens. [Publicação do PR #56](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50532058158) · [Aceite da recuperação](../continuous-delivery.md#aceite-operacional-da-recuperação-do-ghcr)

O aceite operacional permanece pendente para Ollama e OpenAI reais. A demonstração optativa com Ollama ficou pendente por limitação de RAM. A integração OpenAI foi validada com HTTP simulado e credenciais fictícias.

O [guia da CLI](../agente-financiamento.md), o README e os diagramas registram a seleção de provedores. A proposta de atualização da Wiki para **Home**, **Arquitetura**, **Capacidades e contratos** e **Estado e roadmap** usa o merge do PR #56 como base e está preparada para publicação após a integração da consolidação documental. A publicação exige autorização própria.
