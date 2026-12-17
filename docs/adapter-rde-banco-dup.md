# Adapter RDE do Banco DUP

A 5.4.7 disponibiliza `GatewayRde` no perfil `local`, ao lado de
`GatewayRegistradora`. `GatewayRdeHttp` chama a Signatária contratada
via `RestClient` e mapeia as respostas para tipos próprios do Banco DUP.
Cada operação faz uma chamada. A 5.4.8 compõe a jornada no serviço interno
`ServicoJornadaRde`.

| Capacidade | Consumo pelo Banco DUP |
| --- | --- |
| Opt-in e Opt-out | Informa Opt-in, lista os Opt-ins do Financiador filtrados pelo CNPJ completo do Sacador, consulta o processamento e solicita Opt-out pelo beneficiário. O resultado do Informe concluído fornece o `idOptIn` usado na Agenda. |
| Agenda Online | Solicita a Agenda e consulta o processamento, a listagem e o detalhe. A listagem permite correlacionar `idProcessamento` com `idAgenda`. O detalhe fornece `idCarteira`. |
| Carteira | Consulta o resumo e busca uma Duplicata por IUD de 20 dígitos, com filtro opcional de vencimento. A paginação começa em 1 e preserva os totais devolvidos em páginas vazias. |

[Contrato local de Opt-in e Opt-out](opt-in-rde.md) ·
[Contrato local da Agenda e Carteira](agenda-online.md#contrato-http-local)

## Jornada do Financiador

1. Informe o Opt-in e guarde o recibo. Acompanhe pelo `idProcessamento`.
   A conclusão do Informe fornece o `idOptIn`, ainda sujeito à manifestação
   do Sacador com sua própria credencial. Consulte o Opt-in exato na listagem
   filtrada pelo CNPJ completo do Sacador.
2. Após a manifestação, solicite a Agenda com o Opt-in original. Guarde o
   recibo e acompanhe até o estado terminal. A Signatária decide se a
   concessão permite a solicitação.
3. Com a Agenda concluída, busque pelo `idProcessamento` nas páginas da
   listagem e use o `idAgenda` da entrada disponível correspondente. O
   detalhe deve pertencer ao mesmo processamento e fornecer a Carteira
   do CNPJ completo esperado.
4. Consulte o resumo e a Duplicata pelo IUD informado pelo chamador.
   O resultado composto exige a mesma versão e referência temporal da
   fotografia. Cada leitura conserva seu próprio horário de consulta.
5. Quando solicitado, envie o Opt-out e acompanhe seu recibo separadamente.
   Confirme a correlação do resultado concluído com o Opt-in alvo.

Submissão e retomada são chamadas separadas. O chamador retém o recibo e
as referências entre chamadas. A retomada usa GET. O acompanhamento retorna
estado terminal, processamento não visível ou limite atingido. A busca
paginada distingue o fim da listagem do esgotamento do orçamento. Os limites
de consulta são dados pelo chamador. O prazo usa relógio monotônico e controla
o início das leituras, que continuam sujeitas aos timeouts HTTP. O teto conta
todas as leituras do avanço, inclusive páginas, detalhe, resumo e busca por IUD.
O intervalo se aplica entre estados pendentes. Uma falha de leitura mantém sua
classificação tipada. Uma leitura bloqueada ou a perda de correlação encerra a
composição sem retornar fotografia parcial.

## Triagem nominal por IUD

No Banco DUP, `ServicoElegibilidadeRde` usa somente a leitura
`ServicoJornadaRde.consultarFotografia`. A chamada recebe o recibo
da Agenda, o CNPJ completo do Sacador, o IUD conhecido, o vencimento
opcional e o orçamento da jornada. O caso de uso é interno ao perfil
`local`. A avaliação usa a referência da fotografia e mantém os
horários de consulta e todas as medidas nos seus respectivos escopos.
[Regras e exemplo](elegibilidade-duplicatas.md#triagem-por-iud-na-agenda-online)

| Retorno | Significado |
| --- | --- |
| `ENCONTRADO` com avaliação | Fotografia consultada e IUD avaliado no recorte solicitado. |
| `ENCONTRADO` sem avaliação | Fotografia consultada com sucesso e busca autorizada sem item para o IUD e o filtro. |
| `NAO_ENCONTRADO`, `NAO_DISPONIVEL` ou `LIMITE_ATINGIDO` | Estado da jornada preservado, sem fotografia nem avaliação. |
| `FalhaRegistradora` | Falha tipada propagada. A composição é encerrada antes da avaliação. |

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
