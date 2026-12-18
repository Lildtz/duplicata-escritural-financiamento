# ADR 0014 — Agente local para simulação de desconto de duplicatas

**Status** — Aceito em Architecture Review. Os incrementos 1 e 2 foram aprovados em Code Review. O incremento 3 permanece planejado.

## Contexto

O Banco DUP precisa demonstrar a jornada de um pedido em português até uma estimativa de desconto de duplicatas. O [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md) define a simulação determinística. O [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md) expõe a capacidade por MCP e preserva a autorização do Financiador para a Agenda do Sacador.

## Decisão

- Executar `duplicata-escritural-agente-financiamento` como CLI local, com uma solicitação por execução. A CLI evita um serviço HTTP adicional e mantém sua única fronteira financeira no MCP do Banco DUP. A Signatária continua responsável pela revalidação do Opt-in via RDE.
- Usar Spring AI 2.0.4 e MCP Java SDK 2.1.1. Descobrir `simular_desconto_duplicatas` por Streamable HTTP com `initialize` e `tools/list` na revisão 2025-11-25. Converter a entrada para `ToolDefinition` e preservar o schema de saída publicado. A credencial é um access token de curta duração emitido para o cliente pré-registrado. O agente confia no certificado HTTPS pelo truststore da JVM e usa Bearer exclusivamente no recurso MCP local. O Banco DUP continua responsável por validar o token, o escopo e o vínculo por `(iss, sub)`.
- Manter o provedor e o identificador do modelo como configuração externa quando o adapter real for ligado. OpenAI `gpt-6-luna`, via Chat Completions com `reasoning_effort=none`, é o modelo candidato para pedidos sintéticos, condicionado à validação de compatibilidade com Spring AI e o schema da ferramenta e à autorização de uso faturável. A API gerenciada reduz a preparação local e requer rede, conta habilitada e cobrança. Ollama é a alternativa avaliada para inferência local, com instalação e avaliação próprias. O incremento 1 usa um `ChatModel` simulado no teste e mantém a integração MCP independente do provedor.
- No fluxo completo, apresentar os argumentos interpretados em uma confirmação local, executar uma única chamada da ferramenta e formatar o resultado estruturado em Java. A interpretação do pedido pertence ao modelo. Cálculos e decisões financeiras pertencem ao caso de uso do Banco DUP. O texto final preserva a fotografia, as premissas, os estados, os motivos e a ausência de valores quando aplicável. O escopo exclui RAG, memória persistente e múltiplos agentes.

## Incrementos e evidências

| Incremento | Aceite | Estado |
| --- | --- | --- |
| 1. Transporte | Inicializar por HTTPS autenticado, descobrir a ferramenta e verificar os schemas. Exercitar o contrato com modelo simulado, JWT inválido e certificado sem confiança. Proteger credenciais e payloads nos logs, incluindo `McpSchema`. | Aprovado em Code Review. Build local completo com 1.329 testes aprovados. |
| 2. Orquestração | Interpretar em uma chamada ao modelo, confirmar as premissas e executar no máximo um `tools/call`. Tratar falhas tipadas, sem reenvio automático, e apresentar somente o resultado estruturado válido. Limites de 4 KiB por pedido, 1.024 tokens de saída, 8 s para o modelo, 23 s para a ferramenta e 40 s de processamento ativo. | Aprovado em Code Review com modelo simulado e correção do schema de saída. |
| 3. Demonstração vertical | Usar o provedor real com dados fictícios e a fixture do Banco DUP e da Signatária. Conferir valores e estados da mesma fotografia, incluindo tarifa desconhecida. Manter a CI independente de credenciais do provedor. | Planejado. |

Os 46 testes MCP focados passaram na validação inicial do incremento 2. A
regressão `schemaExigeDadosInternosDoResultadoCalculado` falhou com
`fotografia` vazia e com `desconto` vazio antes da correção. Após a inclusão
dos campos obrigatórios no schema publicado, os sete testes afetados
passaram. A regressão também confirmou a aceitação de resultados válidos
com custos indisponíveis ou sem líquido estimado.

[Spring AI 2.0.4](https://github.com/spring-projects/spring-ai/releases/tag/v2.0.4) · [Transporte MCP 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) · [GPT-6 Luna](https://developers.openai.com/api/docs/models/gpt-6-luna) · [Execução local](../agente-financiamento.md)
