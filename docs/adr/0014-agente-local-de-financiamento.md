# ADR 0014 — Agente local para simulação de desconto de duplicatas

**Status** — Aceito em Architecture Review. Os três incrementos foram aprovados em Code Review e integrados à `main`, com CI pós-merge aprovada. O aceite operacional com LLM real permanece pendente por limitação de RAM. [Evidências da integração](#integração-e-publicação)

## Contexto

O Banco DUP precisa demonstrar a jornada de um pedido em português até uma estimativa de desconto de duplicatas. O [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md) define a simulação determinística. O [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) expõe a capacidade por MCP e preserva a autorização do Financiador para a Agenda do Sacador.

## Decisão

A evolução da seleção de provedores está registrada no [ADR 0015](0015-provedores-llm-agente-financiamento.md).

A migração do transporte optativo da OpenAI para Responses preserva o limite de 30 s compartilhado entre descoberta MCP e interpretação. Nesse provedor, a interpretação compreende uma contagem remota e até uma geração. A proposta continua local até a confirmação. [Adendo do ADR 0015](0015-provedores-llm-agente-financiamento.md#transporte-responses-com-reserva-prévia)

- Executar `duplicata-escritural-agente-financiamento` como CLI local, com uma solicitação por execução. A CLI evita um serviço HTTP adicional e mantém sua única fronteira financeira no MCP do Banco DUP. A Signatária continua responsável pela revalidação do Opt-in via RDE.
- Usar Spring AI 2.0.4 e MCP Java SDK 2.1.1. Descobrir `simular_desconto_duplicatas` por Streamable HTTP com `initialize` e `tools/list` na revisão 2025-11-25. Converter a entrada para `ToolDefinition` e preservar o schema de saída publicado. A credencial é um access token de curta duração emitido para o cliente pré-registrado. O agente confia no certificado HTTPS pelo truststore da JVM e usa Bearer exclusivamente no recurso MCP local. O Banco DUP continua responsável por validar o token, o escopo e o vínculo por `(iss, sub)`.
- Usar Ollama no incremento 3, com inferência exclusivamente local em `http://127.0.0.1:11434`, `OLLAMA_NO_CLOUD=1`, modelo local `qwen2.5:1.5b` em CPU e download automático desabilitado. A execução depende dos recursos da estação e dispensa APIs de inferência externas e cobrança por chamada. Os testes com `ChatModel` simulado mantêm a integração MCP independente do provedor.
- No fluxo completo, apresentar os argumentos interpretados em uma confirmação local, executar uma única chamada da ferramenta e formatar o resultado estruturado em Java. A interpretação do pedido pertence ao modelo. Cálculos e decisões financeiras pertencem ao caso de uso do Banco DUP. O texto final preserva a fotografia, as premissas, os estados, os motivos e a ausência de valores quando aplicável. O escopo exclui RAG, memória persistente e múltiplos agentes.

## Avaliação do Ollama para o incremento 3

Ensaios diagnósticos em 18/12/2026 com Ollama 0.40.24, Windows, IntelliJ fechado, CPU, contexto de 4.096 tokens, modelo inicialmente descarregado e prazo de 60 s. Foi usada uma solicitação fictícia em português com tarifa desconhecida, com o schema MCP de entrada e sem executar a ferramenta.

| Modelo Q4_K_M | Fidelidade e schema | Carregamento | Inferência | Ponta a ponta | RAM livre antes → mínimo | Memória reportada pelo Ollama |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| `qwen2.5:0.5b` | Inválido. IUD e IOF corretos, agenda e taxa ausentes, tarifa como string `"null"`. | 1,17 s | 7,18 s | 8,38 s | 3.130 → 2.584 MiB | 464 MiB |
| `qwen2.5:1.5b` | Válido. Agenda, IUD, taxa textual, IOF e tarifa `null` fiéis ao pedido. | 1,82 s | 11,16 s | 13,05 s | 2.917 → 1.627 MiB | 1.119 MiB |

O piloto adota `qwen2.5:1.5b` pela fidelidade observada. Os prazos são 30 s na etapa de descoberta e interpretação, 23 s para a chamada MCP e 70 s de processamento ativo. A espera pela confirmação fica fora do prazo ativo.

A CLI usa chamada síncrona direta a `OllamaChatModel` do Spring AI 2.0.4, com schema descoberto, limite de 1.024 tokens de saída, contexto de 4.096 e truncamento desabilitado. A jornada valida o nome e os argumentos antes da confirmação e mantém o Bearer exclusivo do MCP. O modelo é descarregado após a resposta. O teste de contrato do adapter usa HTTP simulado. A demonstração optativa com LLM real reutiliza a integração HTTPS do Banco DUP com `GatewayRde` simulado. O fluxo vertical com a Signatária real da fixture foi validado separadamente no [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md#validação-vertical). [Spring AI 2.0.4](https://github.com/spring-projects/spring-ai/releases/tag/v2.0.4) · [Modo local do Ollama](https://docs.ollama.com/faq#how-do-i-disable-ollamas-cloud-features)

## Incrementos e evidências

| Incremento | Aceite | Estado |
| --- | --- | --- |
| 1. Transporte | Inicializar por HTTPS autenticado, descobrir a ferramenta e verificar os schemas. Exercitar o contrato com modelo simulado, JWT inválido e certificado sem confiança. Proteger credenciais e payloads nos logs, incluindo `McpSchema`. | Aprovado em Code Review. Build local completo com 1.329 testes aprovados. |
| 2. Orquestração | Interpretar em uma chamada ao modelo, confirmar as premissas e executar no máximo um `tools/call`. Tratar falhas tipadas, sem reenvio automático, e apresentar somente o resultado estruturado válido. Limites de 4 KiB por pedido, 1.024 tokens de saída, 8 s para o modelo, 23 s para a ferramenta e 40 s de processamento ativo. | Aprovado em Code Review com modelo simulado e correção do schema de saída. |
| 3. Demonstração com LLM local | Usar Ollama local com dados fictícios e a integração HTTPS do Banco DUP com `GatewayRde` simulado. Validar argumentos em português no schema MCP e conferir valores e estados da mesma fotografia, incluindo tarifa desconhecida. Medir memória e latência nos limites da jornada. Manter a CI independente do Ollama. | Aprovado em Code Review. Contrato HTTP simulado verificado. Aceite com LLM real pendente por limitação de RAM. |

Os 46 testes MCP focados passaram na validação inicial do incremento 2. A
regressão `schemaExigeDadosInternosDoResultadoCalculado` falhou com
`fotografia` vazia e com `desconto` vazio antes da correção. Após a inclusão
dos campos obrigatórios no schema publicado, os sete testes afetados
passaram. A regressão também confirmou a aceitação de resultados válidos
com custos indisponíveis ou sem líquido estimado.

A verificação do incremento 3 registrou o bootJAR compilado, 48 testes MCP focados aprovados com GatewayRde simulado e dois testes do contrato HTTP do adapter Ollama aprovados. A demonstração optativa com LLM real ficou pendente por limitação de RAM (1.397 MiB livres ante 1.119 MiB observados para o modelo isolado).

## Integração e publicação

O [PR #54](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/54) integrou os três incrementos à `main` no merge `089252c21c0c7403ea7d0c0fd1d299af02c4175d`. A execução da CI pós-merge foi concluída com sucesso. [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50418460891)

O workflow de publicação para essa revisão terminou com falha. Os digests da API do Banco DUP e do par API/Worker da Signatária para o merge seguem sem confirmação. A CLI é distribuída como bootJAR para execução local e está fora da matriz de imagens do GHCR. [Publicar imagens](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50419290486)

[Transporte MCP 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) · [Execução local](../agente-financiamento.md)
