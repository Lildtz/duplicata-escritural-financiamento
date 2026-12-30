# Proposta de atualização da Wiki — ADR 0024

**Status** — Preparada para aprovação. Publicação pendente de autorização. As imagens apontam para a revisão integrada `7907d58ad66ca243b77c9924a60e5af16df80abe`.

## Capacidades e contratos

### Registrar interesse no financiamento

A interface local do Banco DUP permite simular uma composição, conferir a estimativa e registrar interesse em análise posterior. O registro não representa contratação, aprovação de crédito, reserva de Duplicatas ou liberação de recursos. As seis telas usam dados fictícios. As capturas foram obtidas em execuções distintas e podem apresentar protocolos diferentes. Em uma mesma execução, a repetição e a recuperação devolvem o protocolo original.

**Preparar.** Escolha a Agenda e informe as Duplicatas e as condições da simulação.

![Preparar](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/preparacao.png)

**Revisar.** Confira o líquido estimado de R$ 19.745,08 para a meta de R$ 18.500,00. Guarde a referência da revisão.

![Revisar](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/revisao.png)

**Registrar interesse.** Após confirmar, o Banco DUP apresenta o protocolo e o horário do registro.

![Registrar interesse](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/confirmada.png)

**Repetir a confirmação.** Reenviar a mesma confirmação devolve o protocolo e o horário originais.

![Repetir a confirmação](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/duplicidade.png)

**Recuperar o protocolo.** Após novo login, informe a Agenda e a referência guardada para localizar o registro.

![Recuperar o protocolo](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/recuperacao.png)

**Agenda indisponível após Opt-out.** Se a Signatária revogar a autorização antes da confirmação, a tela informa que a Agenda está indisponível e não emite protocolo.

![Agenda indisponível após Opt-out](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/bloqueio.png)

[Guia de reprodução e asserções](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/7907d58ad66ca243b77c9924a60e5af16df80abe/docs/evidencias/registro-intencao-financiamento/README.md) · [Ativação local](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/7907d58ad66ca243b77c9924a60e5af16df80abe/infra/local/README.md#registro-de-intenção-de-financiamento)

## Arquitetura

A interface usa sessão de operador no Banco DUP. A Signatária mantém a responsabilidade pela autorização da Agenda. Antes de registrar, o Banco DUP consulta novamente a origem. A recuperação de um protocolo conhecido consulta a base própria do Banco DUP conforme o vínculo do operador. [Arquitetura](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/arquitetura.md#registro-de-intenção-de-financiamento) · [ADR 0024](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/adr/0024-registro-de-intencao-de-financiamento.md)

## Estado e roadmap

Os incrementos 1 e 2 foram integrados à main pelo [PR #76](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/76). A CI pós-merge aprovou **Build e testes** e as três imagens da revisão foram publicadas no GHCR. O deployment remoto segue postergado. O incremento 3, sobre eventual exposição via MCP, permanece condicionado. [CI #157](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52824574107) · [Publicar imagens #81](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/52825654965) · [Roadmap](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/roadmap.md#registro-de-intenção-de-financiamento)
