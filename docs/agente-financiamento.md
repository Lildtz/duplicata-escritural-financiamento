# Simulação MCP pelo agente local

A CLI descobre os schemas de `simular_desconto_duplicatas` por HTTPS, entrega o pedido e a definição ao `ChatModel` simulado e valida os argumentos propostos. A identidade, a autorização e a simulação pertencem ao Banco DUP. [ADR 0014](adr/0014-agente-local-de-financiamento.md)

## Execução

1. Habilite o MCP do Banco DUP no perfil `local` conforme a [configuração do ADR 0013](adr/0013-transporte-e-seguranca-do-mcp-de-financiamento.md#configuração-local).
2. Configure a confiança da JVM do agente com o certificado público do servidor ou sua CA. A validação inclui o IP `127.0.0.1` no SAN do certificado. Se usar um truststore dedicado, mantenha-o fora do repositório e selecione-o pelo mecanismo JSSE da JVM do agente.
3. Forneça o access token OAuth em `AGENTE_MCP_ACCESS_TOKEN` no ambiente do processo do agente. O token precisa ter a audiência canônica do recurso e o escopo `financiamento.simular_desconto`. Use `AGENTE_MCP_RECURSO` se a porta local diferir de 8080.
4. Configure `AGENTE_MODELO_SIMULADO_PROPOSTA` com um objeto JSON fictício. Ele representa a resposta predefinida do modelo simulado, que independe do texto digitado. Use uma Agenda provisionada e um IUD da fixture.
5. Execute `java -jar` com o bootJAR do módulo. Digite o pedido em uma linha, confira os argumentos exibidos e digite `SIM` para confirmar. Qualquer outra resposta encerra a jornada antes da simulação.

```json
{"referenciaAgenda":"agenda-fixture","iuds":["00000000000000000001"],"taxaDescontoMensal":"0.02","enquadramentoIof":"REGIME_GERAL_PJ","tarifa":null}
```

A CLI exibe apenas o conteúdo estruturado validado da ferramenta em `stdout`,
inclusive estados sem cálculo e falhas com código e mensagem do Banco DUP.
Avisos e confirmação usam `stderr`. Os limites são 4 KiB de pedido em UTF-8,
1.024 tokens de saída do modelo, 8 s para interpretação, 23 s para a ferramenta
e 40 s de processamento ativo. A espera pela confirmação fica fora do prazo
ativo. Uma solicitação permite uma chamada ao modelo e até um `tools/call`,
sem reenvio automático.

A descoberta usa apenas o Bearer MCP. A configuração desabilita os logs do SDK MCP e fixa `McpSchema` e `McpClientSession` em `OFF`, inclusive quando o pacote `io.modelcontextprotocol.spec` opera em DEBUG. O teste identificou que `McpClientSession` também pode registrar o schema recebido. A CLI usa mensagens fixas para falhas, pois exceções do SDK podem conter conteúdo remoto.

## Teste focado

`./gradlew :duplicata-escritural-agente-financiamento:build :duplicata-escritural-financiamento-api:test --tests '*TransporteMcpHttpTests' --tests '*ConfiguracaoMcpTests'`

A suíte sobe o endpoint HTTPS real do Banco DUP com chaves efêmeras e gateway RDE simulado. Os testes verificam a validação do schema, a confirmação anterior à consulta, a chamada única, a fidelidade decimal e a propagação de falhas. A demonstração com provedor real pertence ao incremento 3.
