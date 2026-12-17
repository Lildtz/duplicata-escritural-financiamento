# Entrega 5.2 — Concentração nominal por sacado

O Banco DUP mede a participação de cada sacado no valor nominal das duplicatas
candidatas a financiamento em uma posição histórica de agendas. Uma posição é
identificada por UUID, origem e instante de referência. O universo declarado é
o conjunto de clientes e agendas que a origem afirma cobrir nessa posição.
Podem existir duplicatas de vários sacadores destinadas ao mesmo sacado.

O resultado é experimental e restrito a esse universo. Exposição de crédito
contratada, saldo disponível, disponibilidade jurídica para garantia, aprovação
de crédito e concentração global da carteira do Banco DUP estão fora do seu
significado.

## Histórico simulado e cobertura

O histórico interno mantém posições imutáveis em memória. A Signatária continua
como fonte de verdade da escrituração. As posições são projeções simuladas para
análise e suas situações representam declarações da origem no instante informado.
O desaparecimento ou reaparecimento de uma duplicata entre posições não comprova
liquidação, estorno ou nova emissão. Cada análise considera uma única posição.

O universo contém clientes, agendas esperadas, quantidades esperadas por agenda
e clientes explicitamente declarados sem agendas. As expectativas são
independentes dos itens recebidos. Uma agenda esperada com zero duplicatas
precisa estar presente e vazia. Ausência dessa agenda ou falta de evidência de
cobertura para um cliente impede a reconciliação.

- **Completude declarada** é a informação fornecida pela origem.
- **Cobertura reconciliada** exige que as agendas e contagens recebidas
  correspondam às expectativas do universo, inclusive a cobertura de cada
  cliente. A reconciliação vale apenas para o universo declarado.
- **Consistência interna** exige identificadores válidos, ausência de
  duplicidade de agendas ou de UUID de duplicata dentro da posição, vínculos
  coerentes entre cliente, agenda e sacador e escrituração até o instante
  informado. Uma declaração sem agendas que contradiga o manifesto ou inclua
  cliente de fora do universo é inconsistente.

O validador só disponibiliza uma posição para avaliação financeira quando ela
é declarada completa, tem a cobertura reconciliada e é consistente. Posições
incompletas e inconsistentes retornam motivos estruturados sem total, grupos ou
percentuais. Um UUID inexistente retorna ausência. Já uma posição válida sem
candidatas produz um resultado calculado com total `0.00` e lista de grupos vazia.

## Situações da duplicata e elegibilidade

| Eixo | Valores |
|---|---|
| Registro | `ATIVA`, `CANCELADA`, `DESCONHECIDA` |
| Pagamento | `EM_ABERTO`, `PARCIALMENTE_LIQUIDADA`, `LIQUIDADA`, `DESCONHECIDA` |
| Comprometimento | `SEM_COMPROMETIMENTO`, `COMPROMETIDA`, `DESCONHECIDO` |
| Situação temporal | `A_VENCER`, `VENCE_NA_DATA` ou `VENCIDA`, derivados do vencimento e da data comercial |

Uma duplicata pode estar vencida e em aberto. `SEM_COMPROMETIMENTO` expressa
uma declaração da origem para a posição e o escopo observado. Ela não comprova
disponibilidade jurídica para garantia.

O serviço usa o motor de elegibilidade experimental da 5.1 com a data comercial
da posição em `America/Sao_Paulo`, derivada do instante histórico. O motor exige
valor nominal positivo, representável em centavos, e vencimento estritamente
posterior a essa data. O cálculo retrata a posição histórica e não decide se a
duplicata é elegível hoje. [Regras de elegibilidade](elegibilidade-duplicatas.md)

## Política de inclusão e precedência

1. **Falhas de qualidade bloqueiam a análise.** Elegibilidade `INDETERMINADO`,
   valor nominal irrepresentável ou comprometimento contraditório geram motivos,
   mesmo se outro critério excluir a duplicata. Nesta análise experimental,
   comprometimento ativo junto de cancelamento ou liquidação total exige
   esclarecimento. Essa é uma política conservadora do Banco DUP para os dados
   da posição. O projeto não estabelece uma impossibilidade jurídica ou
   operacional geral para essas combinações.
2. **Exclusões comprovadas prevalecem sobre situações desconhecidas.**
   Cancelamento, liquidação total ou parcial, comprometimento e inelegibilidade
   excluem do denominador. A liquidação parcial é excluída porque a análise não
   tem saldo residual. Uma duplicata vencida já é excluída pela elegibilidade
   mesmo que o pagamento seja desconhecido.
3. **Incerteza relevante bloqueia a análise.** Se uma duplicata ainda puder
   compor o denominador, um eixo desconhecido torna a análise inteira
   indeterminada. Só entram duplicatas `ATIVA`, `EM_ABERTO`,
   `SEM_COMPROMETIMENTO` e `ELEGIVEL`.

O resultado `Calculada` preserva a referência da posição, a data comercial,
o universo e os agregados nominais. `Indeterminada` preserva a referência e
apresenta motivos de validação ou impedimentos por duplicata. Seu contrato
não contém totais, grupos ou percentuais. O serviço é interno ao perfil
`local` do Banco DUP. A análise não usa endpoints próprios nem persistência.

## Cálculo e exemplo

O analisador recebe somente as candidatas de um conjunto validado. Agrupa
pelo CNPJ completo e canônico do sacado, incluindo CNPJ alfanumérico, e
mantém filiais em grupos distintos. Soma exatamente com `BigDecimal`, sem
arredondar valores nominais. Calcula apenas os percentuais com escala 2 e
`HALF_UP`.

```text
total nominal considerado = soma dos valores nominais das candidatas
participação do sacado (%) = total nominal do sacado × 100 ÷ total nominal considerado
```

Os grupos são ordenados por valor nominal exato decrescente e, no empate,
pelo CNPJ crescente. Percentuais arredondados separadamente podem resultar
em uma soma diferente de 100%. Um conjunto válido sem candidatas não produz
percentuais.

Na posição `POSICAO_CALCULAVEL`, o instante `2030-01-14T02:30:00Z` corresponde
à data comercial de 13/01/2030. O universo tem dois clientes e duas agendas
com quatro duplicatas cada. Após as exclusões, o resultado é:

| Sacado | Duplicatas | Valor nominal | Participação |
|---|---:|---:|---:|
| `12ABC34501DE35` | 2, de sacadores diferentes | R$ 200,00 | 66,67% |
| `00990011000166` | 1 | R$ 100,00 | 33,33% |
| Total | 3 | R$ 300,00 | 100,00% |

A posição `POSICAO_COMPLETA` continua estruturalmente válida e produz uma
análise indeterminada. Ela contém uma duplicata possivelmente elegível para
inclusão, com situações desconhecidas.

## Seleção nominal RDE

A [seleção por IUD](elegibilidade-duplicatas.md#seleção-nominal-de-múltiplos-iuds)
reutiliza o cálculo com os itens nominalmente elegíveis de uma única
fotografia autorizada. O analisador recebe esses itens identificados
pelo IUD, verifica unicidade e usa como denominador a soma nominal dos
selecionados. Os grupos usam CNPJ completo do Sacado, com as mesmas regras
de soma, arredondamento de percentuais e ordenação da análise histórica.
A posição histórica continua a exigir cobertura reconciliada e os seus
identificadores UUID originais. A seleção RDE informa o escopo da lista
solicitada e a referência da fotografia. Por exemplo, ao selecionar um
IUD de R$ 100,01 em uma Carteira de R$ 300,03, a participação de seu Sacado
é 100% sobre os R$ 100,01 selecionados.

## Evoluções previstas

A consulta online destinada ao uso de duplicatas como garantia é uma evolução
aprovada. Seu contrato deverá retornar somente as duplicatas consideradas
livres pela Signatária na referência da consulta. O contrato atual de consulta
autorizada não comprova disponibilidade financeira ou ausência de ônus.
Deve-se distinguir a situação da duplicata, a disponibilidade para garantia
informada pela Signatária e a elegibilidade segundo critérios do Banco DUP.
Consultar disponibilidade não reserva nem constitui garantia. Essa evolução
exige um contrato explícito, sem mudar silenciosamente a consulta atual.
[Consulta autorizada atual](autorizacao-consulta.md)

Origens futuras poderão incluir ingestão de agendas por arquivos e consultas
online com cobertura demonstrável. O analisador nominal é independente dessas
origens. As análises de qualidade dos recebimentos por sacador e de pontualidade
de pagamento por sacado exigirão histórico verificável de liquidações, valores
parciais, estornos e datas efetivas. A entrega atual usa apenas posições
simuladas.
