# Entrega 5.1 — Elegibilidade de duplicatas

Capacidade experimental implementada no Banco DUP e aprovada tecnicamente em
revisão consolidada da Entrega 5.1. A [execução 46415870741 do CI](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46415870741)
do [PR #5](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/5) foi
aprovada. A entrega foi integrada à `main` em
`3fe10c90ab3b18fcd66cae1a35f99b2e0d1265bc`, com
[CI pós-merge aprovado](https://github.com/Lildtz/duplicata-escritural-financiamento/actions/runs/46418400130).

## Linguagem ubíqua

- **Duplicata:** recebível escritural consultado na Signatária e avaliado pelo Banco DUP.
- **Recebível:** conceito mais amplo, utilizado quando adequado ao contexto.
- **Operação de crédito:** financiamento efetivamente formalizado pelo Banco DUP.
- **Título:** termo reservado ao contexto de operações ou instrumentos de crédito.

## Escopo

Elegibilidade experimental de duplicatas segundo os critérios deste documento. O resultado não afirma disponibilidade financeira, regularidade jurídica ou aprovação de crédito. As regras são critérios do projeto, sem atribuição de obrigatoriedade legal.

## Regras

1. O valor nominal deve ser positivo e representável em centavos, sem arredondamento.
2. O vencimento deve ser estritamente posterior à data comercial de referência. Duplicatas vencidas ou com vencimento nessa data não atendem à regra.

## Resultados e precedência

| Resultado | Condição |
|---|---|
| `ELEGIVEL` | Todas as regras atendidas. |
| `INELEGIVEL` | Dados consistentes e vencimento que não atende à regra. |
| `INDETERMINADO` | Valor nominal inconsistente: zero, negativo ou com fração de centavo. |

A inconsistência de dados prevalece sobre a inelegibilidade. O motor preserva todos os motivos identificados em ordem determinística: `VALOR_NOMINAL_NAO_POSITIVO`, `VALOR_NOMINAL_COM_FRACAO_DE_CENTAVO` e, quando aplicável, `VENCIMENTO_ANTERIOR_A_REFERENCIA` ou `VENCIMENTO_NA_DATA_REFERENCIA`.

## Datas

Na consulta legada, o serviço captura um único instante de avaliação em UTC após a leitura. Usa `America/Sao_Paulo` para derivar a data comercial de referência, comum a todas as duplicatas da página. Na triagem RDE, a data comercial deriva da referência histórica da fotografia, no mesmo fuso. Os horários das leituras continuam disponíveis como metadados distintos. Os timestamps técnicos são representados por `Instant`.

## Execução

No perfil `local`, o Banco DUP disponibiliza `MotorElegibilidade` e `ServicoElegibilidade` como beans explícitos. O serviço reutiliza `ServicoConsultaRecebiveis` para obter uma única página por chamada, preserva a consulta original com seus metadados e devolve as avaliações na ordem recebida. A Signatária revalida a autorização a cada consulta. Revogação confirmada ou expiração bloqueia novas páginas. Falhas de integração são propagadas ao chamador.

A avaliação é transitória e fica disponível somente para uso interno, sem persistência ou endpoint HTTP. O motor é determinístico e recebe a data de referência do serviço.

### Triagem por IUD na Agenda Online

O bean `ServicoElegibilidadeRde` recebe o recibo de uma Agenda, o CNPJ
completo do Sacador, um IUD conhecido, um filtro opcional de vencimento e
os limites da jornada. A jornada lê a fotografia sob a autorização
original. Quando encontra o item, o serviço avalia seu valor de face e seu
vencimento pelo mesmo motor da 5.1. O resultado informa a data comercial,
a classificação nominal e os motivos, junto da fotografia consultada.
As medidas financeiras são preservadas com seus estados e valores de origem.

Por exemplo, uma Carteira com nominal de R$ 300,03 pode conter um IUD de
R$ 100,01. A triagem aplica as regras aos R$ 100,01 e ao vencimento daquele
IUD. O resultado descreve a elegibilidade nominal na referência histórica
e não fornece valor financiável.
[Contrato de leitura da triagem](adapter-rde-banco-dup.md#triagem-nominal-por-iud)

### Seleção nominal de múltiplos IUDs

O bean interno `ServicoSelecaoNominalRde`, no perfil `local`, usa a
[consulta em lote](adapter-rde-banco-dup.md#consulta-de-múltiplos-iuds)
para uma única fotografia autorizada. O escopo registra Agenda, Carteira,
CNPJ completo do Sacador, versão, referência e data comercial da
fotografia. Registra também os IUDs solicitados em ordem crescente e,
separadamente, quantos foram encontrados e quantos integram a Carteira.
A cobertura da operação é a resolução de cada IUD solicitado. A
quantidade do resumo descreve o recorte integral da fotografia.

O motor da 5.1 avalia os itens encontrados pelo valor de face e pelo
vencimento, usando a data comercial da fotografia em `America/Sao_Paulo`.
O resultado `Calculada` inclui os elegíveis em ordem crescente de
vencimento e, no empate, de IUD. A concentração considera o nominal
dessa seleção. Uma seleção vazia calculada tem total de R$ 0,00 e
nenhum grupo. [Concentração da seleção RDE](concentracao-nominal-por-sacado.md#seleção-nominal-rde)

Os IUDs ausentes na fotografia e os itens inelegíveis têm motivos
identificados em ordem crescente de IUD. Se algum item encontrado tiver
elegibilidade indeterminada, o resultado `Indeterminada` preserva o
escopo e os motivos, sem seleção ou concentração. O estado da consulta e
suas falhas tipadas são preservados. A decisão se limita à composição
nominal candidata na referência histórica.

## Limitações

Valor nominal não equivale a saldo disponível. O motor não verifica liquidação, ônus ou disponibilidade jurídica. A avaliação não constitui aprovação de crédito e não calcula limites, exposição ou preço, nem formaliza uma operação de crédito. Cada página legada reflete sua própria consulta, sem snapshot entre páginas.
