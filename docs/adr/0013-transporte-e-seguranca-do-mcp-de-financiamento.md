# ADR 0013 — Transporte e segurança do MCP de Financiamento

**Status** — Aceito em Architecture Review. Incremento de transporte e segurança aprovado em Code Review.

**Data** — 2026-12-18

## Contexto

O Banco DUP precisa disponibilizar a um cliente MCP uma simulação transitória
de desconto sobre IUDs de uma fotografia autorizada. A topologia aprovada no
roadmap inclui o adapter no executável `duplicata-escritural-financiamento-api`.
O caso de uso `ServicoSimulacaoDescontoRde.simularComCustos` concentra a
composição determinística da seleção, do desconto e dos custos.
[Roadmap](../roadmap.md#mcp-server) · [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md)

## Topologia e transporte

O adapter usa Streamable HTTP sem sessão no mesmo processo e porta do Banco
DUP. A revisão de referência é MCP **2025-11-25**. O servidor responde aos
POSTs com JSON-RPC e informa por GET autenticado que o fluxo SSE não está
disponível. O transporte valida versões do cabeçalho de acordo com as versões
que o SDK pode negociar. O primeiro incremento fornece inicialização,
descoberta e controles HTTP.

Usar `org.springframework.ai:mcp-spring-webmvc:2.0.4` e o mapper Jackson 3 do
MCP Java SDK **2.1.1**, com Spring Boot **4.1.4** e WebMVC **7.0.12**. O módulo
registra apenas o transporte stateless e a rota fixa `/mcp`. O starter
completo permite configurar rotas e protocolos alternativos. O registro
explícito mantém esses caminhos fora da configuração da aplicação e
reaproveita a implementação do protocolo e do limite de corpo.
Implementar JSON-RPC diretamente ampliaria o contrato a manter.
[Transporte MCP 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) ·
[Spring AI 2.0.4](https://github.com/spring-projects/spring-ai/releases/tag/v2.0.4)

## Segurança do transporte

- O MCP vem desabilitado. A habilitação exige perfil `local`, bind em
  `127.0.0.1`, TLS no servidor e caminhos no contexto raiz. A configuração
  recusa headers encaminhados, gerenciamento em servidor separado e exclusão
  de `REQUEST` da cadeia HTTP. A cadeia genérica recusa caminhos MCP. O
  transporte exige evidência da passagem pela cadeia dedicada antes de
  processar a chamada.
- A cadeia verifica HTTPS, endereço local e `Origin` antes da autenticação e
  da descoberta. Quando presente, `Origin` precisa ser um valor único e
  igual à origem do recurso configurado. Clientes sem `Origin` podem usar
  o Bearer no cabeçalho. A cadeia de métricas conserva sua autenticação Basic.
- O Banco DUP atua como OAuth2 Resource Server. Valida assinatura RS256
  com chave pública RSA provisionada, emissor, audiência do recurso, validade
  temporal, presença de sujeito e escopo `financiamento.simular_desconto`.
  A chave local evita dependência de rede na validação. A rotação requer
  atualizar a chave pública e reiniciar o piloto. O emissor HTTPS externo
  fornece a descoberta OAuth/OIDC e emite o token para um cliente
  pré-registrado. A fixture assina JWTs com chave efêmera somente em testes.
- O Spring Security publica `GET /.well-known/oauth-protected-resource/mcp`
  com a URI do recurso, o emissor, o escopo e o método Bearer. O desafio
  `WWW-Authenticate` divulga a URI dos metadados em respostas `401` e
  informa o escopo em caso de permissão insuficiente. Os valores vêm da
  configuração do servidor, inclusive quando a requisição usa outro host.
- O logger `io.modelcontextprotocol.spec.McpSchema` fica desabilitado para
  impedir que o SDK registre o JSON integral quando o pacote opera em DEBUG.

[Autorização MCP 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization) ·
[RFC 9728, §§ 2, 3 e 5, abril de 2025](https://www.rfc-editor.org/rfc/rfc9728.html) ·
[Metadados no Spring Security](https://docs.spring.io/spring-security/reference/7.1/servlet/oauth2/resource-server/protected-resource-metadata.html)

## Autorização da primeira ferramenta

O escopo do token habilita o transporte. Na entrega de
`simular_desconto_duplicatas`, a autorização de negócio também exige um
vínculo provisionado entre `(iss, sub)`, o papel de Financiador e o recorte de
Sacador e Agenda. A referência de Agenda seleciona o vínculo. O servidor
resolve o recibo RDE e o CNPJ completo do Sacador antes de chamar o caso de
uso. Os vínculos do piloto correspondem ao Financiador da credencial RDE
configurada. Argumentos e headers do cliente têm função de entrada e
seleção, sem atribuição de identidade ou permissão.

A jornada usa a credencial própria do Banco DUP para a Signatária, que
revalida o Opt-in ativo e vigente a cada leitura protegida. A saída apresenta
o mesmo erro genérico para Agenda fora do recorte, inexistente ou revogada.
A ferramenta delega ao serviço Java e preserva os estados, os motivos e a
ausência de resultado parcial diante de falhas da jornada. O provisionamento
de negócio e a ferramenta pertencem ao segundo incremento.
[Contrato da simulação](../adapter-rde-banco-dup.md#simulação-de-desconto-por-iud)

## Limites operacionais

O primeiro incremento impõe **16 KiB por POST**, inclusive com
`Transfer-Encoding: chunked`, e **dois POSTs MCP simultâneos por
instância**, com resposta `503` imediata quando ocupados. O limite inclui
a leitura do corpo. A descoberta pública e o GET sem SSE têm execução curta.

Para a simulação, o piloto usará de 1 a 10 IUDs distintos por chamada, até
15 leituras RDE em 15 segundos e páginas de até 25 itens. O orçamento é
controlado pelo servidor e inclui listagem, detalhe, resumo e leituras
por IUD. Uma chamada HTTP em trânsito permanece sujeita aos timeouts
do adapter. A jornada descarta respostas após o prazo e o limite de
concorrência continua ocupado até a execução terminar. Esses valores
serão verificados nos incrementos de ferramenta e validação vertical.

O MCP usa o bootJAR e a imagem já definidos para o Banco DUP. A publicação
continua condicionada ao fluxo de CI, proveniência e análise de imagem.
A investigação de cobertura Java segue postergada.
[ADR 0011](0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

## Configuração local

Fornecer configuração externa ao iniciar o Banco DUP com o perfil `local`.
O exemplo usa a porta padrão do Banco DUP. A URI canônica deve corresponder
ao host e à porta usados pelo cliente, que precisa confiar no certificado TLS.
O emissor deve emitir JWTs com essa URI em `aud` e com o escopo do MCP.
A chave pública do emissor deve estar no formato PEM X.509
(`BEGIN PUBLIC KEY`). O perfil `local` mantém seus requisitos de
configuração da [conexão RDE](../adapter-rde-banco-dup.md#transporte-e-falhas).

```yaml
server:
  address: 127.0.0.1
  port: 8080
  ssl:
    enabled: true
    key-store: ${MCP_TLS_KEY_STORE}
    key-store-password: ${MCP_TLS_KEY_STORE_PASSWORD}
    key-store-type: PKCS12
financiamento:
  mcp:
    habilitado: true
    recurso: https://127.0.0.1:8080/mcp
    emissor: ${MCP_EMISSOR}
    chave-publica: ${MCP_CHAVE_PUBLICA}
```

Usar URIs de arquivos locais (`file:///`) para o keystore e a chave pública. Validar a
descoberta com GET dos metadados e o desafio com um POST sem token. Um
cliente pré-registrado pode então enviar `initialize` com Bearer e
`Accept: application/json, text/event-stream`. O primeiro incremento
responde sem `Mcp-Session-Id` e sem declarar ferramentas.
