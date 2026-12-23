# ADR 0013 — Transporte e segurança do MCP de Financiamento

**Status** — Aceito em Architecture Review. Os três incrementos foram aprovados em Code Review e integrados à `main`.

**Data** — 2026-12-18

## Encerramento da entrega

O [PR #52](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/52)
integrou transporte e segurança, ferramenta e autorização, e validação
vertical no merge `e54f570a92addd0fbe09db40814c441f5484e879`.
A [CI pós-merge](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/50366558781)
foi aprovada. A publicação no GHCR foi bloqueada pela guarda de inventário
Java. [Resultado da publicação](../continuous-delivery.md#encerramento-de-security-e-publicação-do-mcp-server)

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

O escopo do token habilita o transporte. O adapter extrai somente
`(iss, sub)` da autenticação JWT validada e propaga esse par no contexto da
chamada MCP. A única ferramenta, `simular_desconto_duplicatas`, exige um
vínculo provisionado entre esse chamador, o papel de Financiador e o recorte
de Sacador e Agenda. A referência de Agenda seleciona o vínculo. O servidor
resolve o recibo RDE e o CNPJ completo do Sacador antes de chamar o caso de uso.
O CNPJ completo do Financiador de cada vínculo deve coincidir com o
Financiador declarado na configuração da credencial RDE local.

A jornada usa a credencial própria do Banco DUP para a Signatária, que
revalida o Opt-in ativo e vigente a cada leitura protegida. A saída apresenta
o mesmo erro `AGENDA_INACESSIVEL` para chamador sem vínculo, Agenda fora do
recorte, inexistente ou revogada. Recusas pelo vínculo local ocorrem antes
de qualquer consulta RDE. A ferramenta delega a
`ServicoSimulacaoDescontoRde.simularComCustos` e preserva os estados, os
motivos e a ausência de resultado parcial diante de falhas da jornada.

## Contrato da ferramenta

`tools/list` publica os schemas de entrada e de resultado. Uma chamada
`tools/call` recebe os seguintes argumentos.

| Argumento | Representação |
| --- | --- |
| `referenciaAgenda` | Referência local provisionada para o chamador. |
| `iuds` | De 1 a 10 strings distintas, cada uma com 20 dígitos ASCII. |
| `taxaDescontoMensal` | Fração mensal como texto decimal não negativo, por exemplo `"0.02"` para 2%. |
| `enquadramentoIof` | Uma das premissas fiscais do ADR 0012. |
| `tarifa` | Texto decimal com valor exato em centavos ou `null` para tarifa desconhecida. O valor `"0.00"` representa tarifa zero. |

O schema rejeita campos adicionais, inclusive identidades e limites. Quando
`arguments` está ausente ou é `null`, a ferramenta retorna
`PARAMETROS_INVALIDOS` com `isError: true` antes da validação do schema, com
zero chamadas RDE. As demais respostas de validação usam uma mensagem
genérica sem reproduzir os dados recebidos. O resultado estruturado contém
a referência da fotografia, as exclusões, os impedimentos e os valores
disponíveis conforme o estado `CALCULADA`, `SEM_ITENS`, `INDETERMINADA`
ou `IMPEDIDA`. O schema exige os campos da fotografia e do desconto quando
esses objetos estão presentes. Custos e líquido estimado permanecem opcionais,
conforme as premissas disponíveis. Os decimais de
saída são strings em representação decimal, sem conversão para ponto
flutuante. Os valores monetários estão em BRL. Falhas retornam `isError` e
um código, sem linhas financeiras ou totais. A simulação é uma estimativa
transitória.
[Contrato da simulação](../adapter-rde-banco-dup.md#simulação-de-desconto-por-iud)

## Limites operacionais

O primeiro incremento impõe **16 KiB por POST**, inclusive com
`Transfer-Encoding: chunked`, e **dois POSTs MCP simultâneos por
instância**, com resposta `503` imediata quando ocupados. O limite inclui
a leitura do corpo. A descoberta pública e o GET sem SSE têm execução curta.

Para a simulação, o piloto usa de 1 a 10 IUDs distintos por chamada, até
15 leituras RDE em 15 segundos e páginas de até 25 itens. O orçamento é
controlado pelo servidor e inclui listagem, detalhe, resumo e leituras
por IUD. Uma chamada HTTP em trânsito permanece sujeita aos timeouts
do adapter. A jornada descarta respostas após o prazo e o limite de
concorrência continua ocupado até a execução terminar.

O MCP usa o bootJAR e a imagem já definidos para o Banco DUP. A publicação
continua condicionada ao fluxo de CI, proveniência e análise de imagem.
A investigação de cobertura Java segue postergada.
[ADR 0011](0011-reaproveitamento-dos-bootjars-da-ci-na-publicacao-ghcr.md)

## Validação vertical

O incremento 3 foi aprovado em Code Review na branch `feat/mcp-transporte-seguranca`. O teste vertical e os 21 testes HTTP de transporte passaram.

`FluxoJornadaRdeVerticalTests.simulaPeloMcpComOrcamentoRdeEOptOutDuranteOLote`
usa o endpoint HTTPS real do Banco DUP e a fixture de API, Worker e
PostgreSQL descartável da Signatária. A jornada inicializa o cliente, lista
a única ferramenta e executa a simulação do ADR 0012. As asserções conferem
fotografia, exclusão, linhas por IUD, encargo, IOF, tarifa e líquido
estimado. A captura HTTP confirma uma busca de Agenda, um detalhe, um
resumo de Carteira e uma leitura por IUD solicitado.

O teste consome as primeiras respostas HTTP por IUD de duas jornadas
reais e retém sua entrega ao caso de uso no Banco DUP. A terceira chamada
recebe `503` enquanto as duas
vagas estão ocupadas. Ao liberar as respostas após 15 segundos, ambas as
jornadas retornam `LIMITE_ATINGIDO`, sem novas consultas ou resultados
parciais. A espera controlada na fixture exercita o prazo da jornada sem
alterar os timeouts do cliente RDE.

Em outra chamada, a fixture efetiva o Opt-out entre o primeiro e o segundo
GET por IUD. A Signatária retorna `404` na segunda leitura, a Tool retorna
`AGENDA_INACESSIVEL` e a jornada encerra antes do terceiro IUD. O conteúdo
estruturado e o texto retornam apenas o estado e o código de erro com sua
mensagem. Os testes focados anteriores cobrem o teto de 16 KiB por POST e
o limite de 15 leituras com páginas de até 25 itens.
[Cenário financeiro de referência](0012-simulacao-de-desconto-de-duplicatas.md#validação-vertical-do-incremento-4)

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
  signataria:
    cnpj-financiador: "${MCP_RDE_CNPJ_FINANCIADOR}"
  mcp:
    habilitado: true
    recurso: https://127.0.0.1:8080/mcp
    emissor: ${MCP_EMISSOR}
    chave-publica: ${MCP_CHAVE_PUBLICA}
    financiadores:
      - sujeito: "${MCP_SUJEITO_FINANCIADOR}"
        cnpj-financiador: "${MCP_RDE_CNPJ_FINANCIADOR}"
        agendas:
          - referencia: agenda-piloto
            cnpj-sacador: "${MCP_CNPJ_SACADOR}"
            id-processamento: "${MCP_RECIBO_AGENDA}"
```

Usar URIs de arquivos locais (`file:///`) para o keystore e a chave pública.
O sujeito precisa coincidir com o `sub` emitido pelo emissor configurado.
O administrador local provisiona o CNPJ do Financiador que recebeu a credencial RDE
local e o `idProcessamento` do recibo da Agenda de cada Sacador. O servidor
rejeita vínculos inválidos na inicialização. Com a lista vazia, nenhuma
Agenda é autorizada. Alterações de vínculos exigem reiniciar o piloto.

Validar a descoberta com GET dos metadados e o desafio com um POST sem
token. Um cliente pré-registrado pode então enviar `initialize` com Bearer
e `Accept: application/json, text/event-stream`. O servidor responde sem
`Mcp-Session-Id` e anuncia a capacidade `tools`.
