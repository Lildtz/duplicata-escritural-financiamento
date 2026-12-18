# Descoberta MCP pelo agente local

O incremento 1 inicia o cliente MCP por HTTPS e descobre os schemas de entrada e saída de `simular_desconto_duplicatas`. A CLI exibe apenas o estado da descoberta. A identidade, a autorização e a simulação pertencem ao Banco DUP. [ADR 0014](adr/0014-agente-local-de-financiamento.md)

## Execução

1. Habilite o MCP do Banco DUP no perfil `local` conforme a [configuração do ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#configuração-local).
2. Configure a confiança da JVM do agente com o certificado público do servidor ou sua CA. A validação inclui o IP `127.0.0.1` no SAN do certificado. Se usar um truststore dedicado, mantenha-o fora do repositório e selecione-o pelo mecanismo JSSE da JVM do agente.
3. Forneça o access token OAuth em `AGENTE_MCP_ACCESS_TOKEN` no ambiente do processo do agente. O token precisa ter a audiência canônica do recurso e o escopo `financiamento.simular_desconto`. Use `AGENTE_MCP_RECURSO` se a porta local diferir de 8080.
4. Execute `./gradlew :duplicata-escritural-agente-financiamento:bootRun` ou use `java -jar` com o bootJAR do módulo. A saída de sucesso indica que a ferramenta foi descoberta.

A descoberta usa apenas o Bearer MCP. A configuração desabilita os logs do SDK MCP e fixa `McpSchema` e `McpClientSession` em `OFF`, inclusive quando o pacote `io.modelcontextprotocol.spec` opera em DEBUG. O teste identificou que `McpClientSession` também pode registrar o schema recebido. A CLI usa mensagens fixas para falhas, pois exceções do SDK podem conter conteúdo remoto.

## Teste focado

`./gradlew :duplicata-escritural-agente-financiamento:build :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'`

A suíte sobe o endpoint HTTPS real do Banco DUP com chaves efêmeras e gateway RDE simulado. O modelo Spring AI simulado recebe a definição de entrada descoberta. O teste verifica também a rejeição de audiência incorreta e de certificado sem confiança. A integração automática com provedor e a execução da simulação pertencem aos incrementos seguintes.
