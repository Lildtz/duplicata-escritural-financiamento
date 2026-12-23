# ADR 0017 — Memória conversacional de sessão no Agente de Financiamento

**Status** — Implementação técnica concluída e integrada à `main` pelo PR #62. CI pós-merge aprovada e publicação da plataforma no GHCR concluída. Aceite operacional com modelos reais pendente.

## Contexto

A CLI financeira recebe um pedido por execução, valida as premissas, exige confirmação e chama uma ferramenta MCP. Variar a taxa de uma simulação exige redigitar o recorte e as demais premissas. A consulta regulatória tem entrada explícita e usa um subprocesso MCP stdio com ambiente próprio. [ADR 0014](0014-agente-local-de-financiamento.md) · [ADR 0015](0015-provedores-llm-agente-financiamento.md) · [ADR 0016](0016-consulta-regulatoria-local.md)

## Decisão

- Oferecer `--sessao` como modo financeiro optativo e sequencial. A execução normal continua aceitando um pedido. A CLI mantém em memória apenas os argumentos validados e confirmados da última interação concluída com resposta válida sem erro. A memória é descartada por `:limpar`, `:sair`, EOF ou encerramento do processo. Uma mudança de usuário, credencial, destino ou provedor exige outra execução.
- Registrar somente Agenda, lista ordenada de IUDs, taxa mensal, enquadramento de IOF e tarifa após validação e envio à ferramenta. Outros campos do schema MCP, fotografia, resultados, mensagens anteriores, credenciais, evidências regulatórias e sínteses regulatórias ficam fora da memória. O limite do registro é 2 KiB UTF-8. Se as novas premissas excederem esse limite, a sessão fica sem registro. A memória fica fora de arquivos, logs e traces da CLI. O adapter OpenAI usa `store=false`. [Guia da CLI](../agente-financiamento.md#seleção-do-provedor)
- Preservar o registro anterior diante de cancelamento ou falha de origem comprovadamente alheia ao acesso, como rejeição local do pedido e erro estruturado `PARAMETROS_INVALIDOS`. Limpar diante de recusa de acesso, falha de origem desconhecida ou situação em que a origem não permita excluir uma recusa. Isso inclui falha de descoberta ou transporte, resposta incompatível e prazo esgotado durante a chamada MCP.
- A CLI reconhece `:retomar <pedido>` em `--sessao`. A retomada preserva exatamente a Agenda e a lista ordenada de IUDs retidas. A CLI verifica essa igualdade antes de pedir confirmação. Qualquer alteração desse recorte exige um pedido completo, interpretado sem memória. Sem premissas disponíveis ou diante de ambiguidade, a CLI pede um pedido completo.
- Cada interação redescobre o contrato MCP, valida a proposta e exige um novo `SIM` para os argumentos efetivamente apresentados. Na retomada, a CLI indica os campos reaproveitados. Mantêm-se os prazos atuais e os limites de uma inferência e um `tools/call` por interação, sem reenvio automático. O JSON com pedido e premissas retomadas tem orçamento de 4 KiB UTF-8. O limite de uso reportado é de 3.072 tokens de entrada na retomada, com reserva de 1.024 para a saída na janela de 4.096. Se o orçamento for excedido, a CLI pede reformulação antes de executar a ferramenta. O Spring AI 2.0.4 não serializa a opção `truncate` no `/api/chat` do Ollama. A medição operacional deve observar o comportamento no limite da janela.
- O Banco DUP revalida a identidade, o escopo e o vínculo do Financiador com Sacador e Agenda. A Signatária revalida o Opt-in em cada leitura protegida. Uma nova simulação faz as leituras previstas no contrato e calcula em Java. A releitura pode retornar a mesma fotografia imutável. Uma posição ou cotação atual requer evidência própria. Taxa, tarifa e enquadramento reaproveitados são premissas a confirmar. [ADR 0008](0008-imutabilidade-da-fotografia-financeira-da-agenda.md) · [ADR 0012](0012-simulacao-de-desconto-de-duplicatas.md) · [ADR 0013](0013-transporte-e-seguranca-do-mcp-de-financiamento.md)
- Manter a composição pelo `ChatModel` existente. O uso de OpenAI continua optativo e restrito a dados fictícios. Antes de habilitar a retomada com o provedor externo, a CLI deve informar que as premissas retomadas também poderão ser enviadas. `--regulacao` mantém sua invocação separada e seu ambiente mínimo.

## Alternativas e consequências

Repetir o pedido completo tem custo operacional mínimo, com redigitação de todas as premissas. Guardar um conjunto de premissas na CLI cobre a variação do último cenário com tamanho fixo e continuidade limitada ao processo. Um histórico amplo ou threads hospedadas permitiriam referências a várias interações, com maior exposição de dados, consumo e custo de retenção. Threads hospedadas também acoplariam o ciclo de vida ao provedor. A memória local dispensa infraestrutura adicional e pode ser revista se surgir necessidade de continuidade entre processos.

## Incrementos e aceite

| Incremento | Critérios |
|---|---|
| 1. Modo interativo e ciclo de vida | Executar interações independentes com modelo simulado, confirmação individual e saída estruturada. Verificar cancelamento, limites de leitura, EOF, limpeza manual, sessão nova e descarte em recusas ou falhas MCP de origem incerta. Revalidar pedido único, provedores simulados e consulta regulatória isolada. |
| 2. Retomada explícita | Reconhecer a retomada na CLI, preservar Agenda e IUDs, exibir as premissas efetivas e confirmar novamente. Verificar rejeição de alteração de recorte, schema incompatível e falta de confirmação com zero chamadas à ferramenta. Exercitar expiração de token, perda de vínculo, Opt-out e releitura de dados nas fixtures. |
| 3. Verificação de isolamento e custo | Conferir o contexto enviado nos contratos simulados de ambos os provedores, proteção dos logs e isolamento stdio. Medir RAM, latência e tamanho do prompt em aceite operacional autorizado, com comparação entre pedido completo e retomada na mesma estação. |

## Aceite do incremento 1

O build offline gerou o bootJAR do agente. Passaram 32 testes do módulo com modelos simulados, incluindo a sessão interativa e a consulta regulatória por MCP stdio. Passaram também três regressões HTTPS com modelo e RDE simulados, cobrindo confirmação, rejeição antes da consulta RDE e descoberta do schema. `git diff --check` passou. O aceite é local e abrange somente o incremento 1.

## Evidências do incremento 2

O incremento 2 foi aprovado em Code Review com evidências locais. O Gradle
Wrapper em modo offline gerou o bootJAR e aprovou 40 testes no agente,
31 na fixture HTTPS do Banco DUP e um na fixture vertical com PostgreSQL e a
Signatária. A demonstração optativa com Ollama real ficou desabilitada.

Os testes da CLI verificaram retomada explícita, ausência de memória em pedidos
novos, preservação da ordem de IUDs, comparação com a Agenda retida, redescoberta
do schema, cancelamento e limites de bytes e tokens. Na fixture HTTPS, o mesmo
token expirou entre a descoberta e a nova chamada. A perda de vínculo após
reinício do Banco DUP bloqueou a leitura RDE. A segunda simulação autorizada
releu uma nova fotografia e calculou com o saldo e a taxa da interação. Na fixture
vertical, o Opt-out confirmado entre leituras da mesma retomada gerou recusa
sem resultado financeiro parcial. As recusas de acesso descartaram a memória.

## Evidências do incremento 3

O incremento 3 foi aprovado em Code Review e conclui a implementação técnica da memória conversacional de sessão.

O build offline gerou o bootJAR e aprovou 42 testes no módulo do agente. Os
contratos simulados de Ollama e OpenAI inspecionaram os corpos HTTP da retomada.
Somente o pedido atual e as cinco premissas permitidas compuseram a mensagem
do usuário. O cenário com schema permissivo descartou campos adicionais,
fotografia e pedido anterior. Os testes verificaram a ausência desses dados
nos logs capturados, a separação de credenciais, os limites de geração e a
recusa antes da confirmação quando o provedor reportou 3.073 tokens de entrada.

A fixture stdio verificou a lista de variáveis de ambiente permitidas no
subprocesso. O bootJAR executou uma consulta lexical no servidor instalado
com um seletor financeiro inválido e credenciais fictícias no processo pai.
Os incrementos anteriores fornecem as evidências de limite em bytes, prazos,
revalidação de acesso e releitura da fotografia. Medições comparativas de RAM,
latência e tamanho do prompt com modelos reais seguem pendentes.

## Integração e aceite operacional

O [PR #62](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/62)
integrou os três incrementos por Merge Commit. A revisão candidata foi
`257ebea02dbfa94729570fa7c3fdaee46980636f`. O merge
`9d718361a2c1a889f3a8297dc290529746d2d7c4` teve CI pós-merge aprovada e
publicação da plataforma no GHCR concluída. A CLI é distribuída como bootJAR
para execução local. O deployment remoto segue postergado.
[Registro de entrega contínua](../continuous-delivery.md#entrega-da-memória-conversacional)

O aceite operacional requer comparar pedido completo e retomada na mesma
estação, medindo RAM, latência e tamanho do prompt com modelos reais. A
verificação do Ollama inclui o comportamento no limite da janela.

## Impacto documental

O índice e o roadmap registram a entrega. O guia da CLI descreve a retomada
e mostra a sequência de validação e confirmação. As visões de arquitetura
localizam a memória na CLI e mostram a separação da consulta regulatória. A
proposta para **Home**, **Arquitetura**, **Capacidades e contratos**,
**Consulta regulatória** e **Estado e roadmap** está preparada. A publicação exige
autorização própria.
