# Proposta de atualização da Wiki — ADR 0025

**Status** — Preparada para revisão. Publicação pendente de autorização. Base integrada `313c4e504ff602e4a6e34ef6e909524a0ed2987d`.

## Capacidades e contratos

### Conversa assistida para financiamento de Duplicatas

O operador descreve um objetivo, confere as premissas interpretadas e confirma a consulta. A simulação estima o líquido das Duplicatas informadas. O planejamento verifica se uma composição do recorte alcança a meta. O Banco DUP calcula essas estimativas em Java sobre a fotografia autorizada da Agenda.

![Planejamento conversacional com a meta atingida e link para o Banco DUP.](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/registro/planejamento-conversacional.png)

A retomada usa as premissas da última simulação confirmada da sessão. O operador indica a alteração, revisa as condições reaproveitadas e confirma uma nova consulta. Na demonstração, a taxa passou de 2% para 1% ao mês e o líquido estimado aumentou de R$ 282,16 para R$ 285,14 na mesma fotografia. As capturas usam dados fictícios e modelo simulado. [Conversa, retomada, bloqueios e reprodução](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/README.md)

![Revisão da retomada com taxa de 1% ao mês e as premissas reaproveitadas.](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/retomada-revisao.png)

### Registro independente de interesse

Após um planejamento atendido, o Agente oferece um link para o registro de interesse. O Banco DUP exige sua própria sessão, recebe as premissas preenchidas pelo operador e apresenta uma revisão. A confirmação dessa revisão gera um protocolo de interesse para análise posterior. Com Opt-out efetivo, a revalidação bloqueia o registro antes de emitir um novo protocolo. [Jornada integrada e reprodução](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/registro/README.md)

![Protocolo emitido após a confirmação no Banco DUP.](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/registro/confirmada.png)

![Agenda indisponível na confirmação após Opt-out.](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/evidencias/interface-conversacional/registro/bloqueio.png)

## Arquitetura

O navegador usa HTTPS local e mantém sessões independentes para o Agente e o Banco DUP. O Agente interpreta e explica. A API do Banco DUP calcula pelo MCP de leitura e aplica o fluxo de registro do ADR 0024. A Signatária mantém a autoridade sobre a fotografia e o Opt-in. A navegação para `/intencoes` usa um link com caminho fixo, sem transportar premissas, resultados ou credenciais entre as interfaces. [Containers e sequência](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/arquitetura.md#interface-conversacional-do-agente-de-financiamento) · [ADR 0025](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/adr/0025-interface-conversacional-do-agente-financiamento.md)

## Estado e roadmap

Os três incrementos foram integrados à `main` pelo PR #78 no merge `313c4e504ff602e4a6e34ef6e909524a0ed2987d`. A CI pós-merge aprovou **Build e testes** e a publicação no GHCR foi concluída para Banco DUP API, Signatária API e Signatária Worker. O deployment remoto segue postergado. O aceite operacional com modelos reais segue pendente. [PR #78](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/78) · [Roteiro do Agente](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/313c4e504ff602e4a6e34ef6e909524a0ed2987d/docs/agente-financiamento.md#modo-web-local)
