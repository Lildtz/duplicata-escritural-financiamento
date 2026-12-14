# Adapter RDE do Banco DUP

A 5.4.7 disponibiliza `GatewayRde` no perfil `local`, ao lado de
`GatewayRegistradora`. `GatewayRdeHttp` chama a Signatária contratada
via `RestClient` e mapeia as respostas para tipos próprios do Banco DUP.
Cada operação faz uma chamada. A 5.4.8 compõe a jornada, incluindo navegação
entre páginas, polling com prazo e correlação entre etapas.

| Capacidade | Consumo pelo Banco DUP |
| --- | --- |
| Opt-in e Opt-out | Informa Opt-in, lista os Opt-ins do Financiador filtrados pelo CNPJ completo do Sacador, consulta o processamento e solicita Opt-out pelo beneficiário. O resultado do Informe concluído fornece o `idOptIn` usado na Agenda. |
| Agenda Online | Solicita a Agenda e consulta o processamento, a listagem e o detalhe. A listagem permite correlacionar `idProcessamento` com `idAgenda`. O detalhe fornece `idCarteira`. |
| Carteira | Consulta o resumo e busca uma Duplicata por IUD de 20 dígitos, com filtro opcional de vencimento. A paginação começa em 1 e preserva os totais devolvidos em páginas vazias. |

[Contrato local de Opt-in e Opt-out](opt-in-rde.md) ·
[Contrato local da Agenda e Carteira](agenda-online.md#contrato-http-local)

## Transporte e falhas

Os dois adapters usam a [configuração existente da Signatária](autorizacao-consulta.md#conexão-e-identidade-local).
O Bearer local identifica o Financiador provisionado. O destino vem da URL
base configurada e das rotas do contrato. Redirecionamentos estão desabilitados.
O adapter confere se o `Location` do recibo corresponde à rota relativa e ao
`idProcessamento` devolvido. As páginas seguintes usam parâmetros na mesma
origem configurada. A Signatária revalida o Opt-in original em cada leitura
protegida e mantém a mesma resposta para concessão sem efeito e recurso alheio
ou inexistente.

`202` confirma o recebimento do comando. A consulta do processamento informa
seu desfecho. Em timeout, falha de transporte, resposta incompatível ou erro
remoto ao enviar um comando, `FalhaRegistradora` sinaliza resultado
indeterminado. Apenas `400`, `401`, `403`, `404` e `406`, além de
`415` nos comandos POST com JSON, confirmam rejeição síncrona. Outros
códigos 4xx deixam o resultado do comando indeterminado. O adapter executa
uma tentativa por chamada de comando. O HTTP `503`
indica indisponibilidade e o `500` indica erro remoto. A falha omite corpo,
credenciais e detalhes da requisição. A telemetria do cliente usa a rota
parametrizada e exclui a URL expandida. Um `200` vazio válido é representado
no retorno da consulta. [ADR 0009](adr/0009-contrato-rde-local-e-limites-de-interoperabilidade.md)

## Fotografia e limites

O adapter preserva a referência temporal, a versão da fotografia e os totais
nas bases da Carteira, da Unidade e da Duplicata. Valores chegam como
`BigDecimal` em reais, com centavos exatos. Somente medidas comprovadas
carregam valor, inclusive zero quando comprovado. Medidas desconhecidas ou
contraditórias preservam o estado. Uma fotografia `LEGADA` aceita somente
medidas `DESCONHECIDO` na Carteira, na Unidade e na Duplicata. Outras
variantes nessa versão são tratadas como resposta incompatível.
A consulta é evidência da fotografia
simulada. As decisões financeiras pertencem ao Banco DUP e usam Java
determinístico. [Fotografia financeira](agenda-online.md#fotografia-financeira) ·
[ADR 0008](adr/0008-imutabilidade-da-fotografia-financeira-da-agenda.md)
