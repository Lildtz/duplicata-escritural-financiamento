# Simulação MCP pelo agente local

A CLI descobre os schemas de `simular_desconto_duplicatas` por HTTPS, entrega o pedido e a definição ao `OllamaChatModel` local e valida os argumentos propostos. A identidade, a autorização e a simulação pertencem ao Banco DUP. [ADR 0014](adr/0014-agente-local-de-financiamento.md)

A implementação foi integrada à `main` pelo PR #54, com CI pós-merge aprovada. O aceite operacional com LLM real aguarda RAM suficiente para o modelo e a fixture. Execute a CLI pelo bootJAR do módulo. O workflow de publicação das imagens da plataforma para esse merge terminou com falha. [Evidências da integração e publicação](adr/0014-agente-local-de-financiamento.md#integração-e-publicação)

## Execução

1. Habilite o MCP do Banco DUP no perfil `local` conforme a [configuração do ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#configuração-local).
2. Configure a confiança da JVM do agente com o certificado público do servidor ou sua CA. A validação inclui o IP `127.0.0.1` no SAN do certificado. Se usar um truststore dedicado, mantenha-o fora do repositório e selecione-o pelo mecanismo JSSE da JVM do agente.
3. Forneça o access token OAuth em `AGENTE_MCP_ACCESS_TOKEN` no ambiente do processo do agente. O token precisa ter a audiência canônica do recurso e o escopo `financiamento.simular_desconto`. Use `AGENTE_MCP_RECURSO` se a porta local diferir de 8080.
4. Inicie o Ollama com `OLLAMA_NO_CLOUD=1` e `OLLAMA_HOST=127.0.0.1:11434`. Disponibilize previamente `qwen2.5:1.5b` e confira a RAM livre. A CLI usa CPU e descarrega o modelo após a resposta.
5. Execute `java -jar` com o bootJAR do módulo. Digite o pedido em uma linha, confira os argumentos exibidos e digite `SIM` para confirmar. Qualquer outra resposta encerra a jornada antes da simulação.

Exemplo de pedido fictício com dados da fixture. “Quero simular o desconto da duplicata de IUD 00000000000000000001 na agenda agenda-fixture, com taxa de 2% ao mês. O enquadramento do IOF é REGIME_GERAL_PJ e a tarifa é desconhecida.”

A CLI exibe apenas o conteúdo estruturado validado da ferramenta em `stdout`,
inclusive estados sem cálculo e falhas com código e mensagem do Banco DUP.
Avisos e confirmação usam `stderr`. Os limites são 4 KiB de pedido em UTF-8,
1.024 tokens de saída do modelo, 30 s para descoberta e interpretação, 23 s para a ferramenta
e 70 s de processamento ativo. A espera pela confirmação fica fora do prazo
ativo. Uma solicitação permite uma chamada ao modelo e até um `tools/call`,
sem reenvio automático.

A descoberta usa apenas o Bearer MCP. A configuração desabilita os logs do SDK MCP e fixa `McpSchema` e `McpClientSession` em `OFF`, inclusive quando o pacote `io.modelcontextprotocol.spec` opera em DEBUG. O teste identificou que `McpClientSession` também pode registrar o schema recebido. A CLI usa mensagens fixas para falhas, pois exceções do SDK podem conter conteúdo remoto.

## Verificação

- O contrato do adapter Ollama usa HTTP simulado para verificar o schema da ferramenta, o modelo, o limite de tokens, a leitura de `tool_calls` e a ausência de reenvio após HTTP 503. Execute `./gradlew :duplicata-escritural-agente-financiamento:test --tests '*OllamaContratoTests'`.
- A integração HTTPS usa o endpoint real do Banco DUP, chaves efêmeras e `GatewayRde` simulado. Por padrão, o modelo também é simulado. Execute `./gradlew :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'`.
- A demonstração com LLM real reutiliza essa integração HTTPS com `GatewayRde` simulado, para tarifa conhecida e desconhecida. O aceite está pendente por limitação de RAM. Quando houver memória disponível para o modelo e a fixture, defina `TESTE_OLLAMA_LOCAL=1` e execute `./gradlew :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests.executaDemonstracaoComOllamaLocal'`.

A validação vertical completa inclui a Signatária real da fixture e a fronteira RDE. As evidências desse fluxo constam no [ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#validação-vertical).
