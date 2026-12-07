# Entrega 5.3 — Exposição de crédito contratada por sacado

O Banco DUP mede o saldo devedor de principal de suas operações de crédito
atribuído analiticamente a cada sacado dentro de uma posição histórica. O
valor nominal pertence à duplicata escritural. O principal contratado é o
montante de principal informado para a operação do Banco DUP. O saldo devedor
de principal é a parcela desse principal em aberto no instante analisado.

A concentração nominal da 5.2 mede a participação de cada sacado no valor
nominal das duplicatas candidatas a financiamento. A exposição da 5.3 mede
a participação no saldo de principal das operações do recorte. A atribuição
ao sacado classifica as alocações. O Banco DUP é responsável pelos dados de
crédito e a escrituração permanece sob responsabilidade da origem da duplicata.
[Concentração nominal por sacado](concentracao-nominal-por-sacado.md) · [ADR 0003](adr/0003-consolidacao-papeis-signataria.md)

## Escopo e limitações

A análise é interna, experimental e simulada no perfil `local` do Banco DUP.
O histórico é mantido em memória. A capacidade opera sem endpoint HTTP próprio,
persistência, integração com a Signatária ou ciclo de vida de operações de
crédito. Os valores retratam apenas o universo declarado. Aprovação de crédito,
score, precificação, limites e avaliações de disponibilidade jurídica ou de
exclusividade da duplicata como garantia estão fora do escopo da análise.

## Modelo de domínio

- `AlocacaoPrincipal` associa uma parcela do principal contratado e do saldo
  devedor ao CNPJ completo do sacado e à referência da duplicata. O UUID da
  alocação é único dentro da operação.
- `ReferenciaDuplicata` combina origem da escrituração, UUID da duplicata e
  CNPJ completo do sacador. Dentro de uma posição, uma referência pode aparecer
  em alocações distintas desde que o CNPJ do sacado seja consistente.
- `OperacaoCreditoNaPosicao` identifica a operação pelo seu UUID e exige pelo
  menos uma alocação. Os totais de principal contratado e saldo devedor são
  informados independentemente das alocações. Cada total deve coincidir
  exatamente com a soma do valor correspondente nas alocações.
- `ConjuntoAlocacoesValidado` reúne as operações no escopo da posição para o
  cálculo. O UUID da operação é único na posição, e o conjunto verifica a
  consistência do sacado para cada referência completa de duplicata.

Os valores em BRL usam `BigDecimal` e precisam ser representáveis exatamente em
centavos. O saldo devedor de principal deve estar entre zero e o principal
contratado. O domínio admite principal e saldo iguais a zero.

## Posições históricas e cobertura

Cada posição é um snapshot independente, identificado por UUID, origem, versão,
universo e instante de referência. A fonte informa os saldos naquela posição.
A análise trabalha com um único snapshot. Liquidações e estornos de duplicatas
pertencem ao histórico de liquidações e não entram no cálculo de exposição.
[Histórico de liquidações](historico-liquidacoes.md)

O simulador declara o manifesto a partir das expectativas do cenário,
independentemente das operações recebidas. O manifesto da mesma referência
identifica as operações esperadas e, por operação, os IDs das alocações e os
vínculos esperados com a referência da duplicata e o CNPJ do sacado. Um
manifesto presente e vazio declara a ausência de operações no recorte. Um
manifesto ausente indica falta de evidência de cobertura.

O validador registra a completude declarada pela fonte (`COMPLETA`,
`PARCIAL` ou `DESCONHECIDA`), a cobertura reconciliada e a consistência dos
dados. Confronta identidades e vínculos, detecta itens ausentes, inesperados ou
repetidos e verifica o sacado associado a cada referência. Também verifica o
formato canônico e os dígitos verificadores dos CNPJs do manifesto, inclusive
alfanuméricos e de vínculos ausentes na entrega. Uma referência divergente
entre posição e manifesto constitui inconsistência.

Quando todas as alocações manifestadas de uma operação foram recebidas, os
totais da operação passam por reconciliação integral. A mesma exigência se
aplica a uma entrega declarada `COMPLETA` sem manifesto. Se há alocações
esperadas ausentes, ou se a entrega sem manifesto foi declarada `PARCIAL`
ou `DESCONHECIDA`, o validador verifica a viabilidade do residual. O saldo
residual precisa estar entre zero e o principal residual. Cada residual é o
total informado menos a soma recebida. A viabilidade indica compatibilidade
monetária. A comprovação de cobertura depende do manifesto.

Somente uma posição declarada completa, com cobertura reconciliada e dados
consistentes, recebe o estado `COMPLETA` e disponibiliza o conjunto para o
motor. Quando coexistem impedimentos, a precedência dos estados é
`INCONSISTENTE` > `INCOMPLETA` > `COBERTURA_DESCONHECIDA`. Os diagnósticos
preservam os motivos encontrados.

A reconciliação comprova identidades e vínculos dentro do universo declarado.
A exatidão dos valores informados e a representatividade desse universo
continuam sob responsabilidade da fonte.

## Motor de cálculo

`AnalisadorExposicaoCredito` soma os saldos devedores de principal por CNPJ
completo do sacado, incluindo CNPJs alfanuméricos. Filiais formam grupos
distintos. A exposição total é a soma das exposições dos grupos.

```text
Exposição do sacado = soma dos saldos devedores de principal atribuídos ao sacado
Exposição total = soma das exposições dos sacados
Participação do sacado (%) = exposição do sacado × 100 ÷ exposição total
```

Os grupos são ordenados por exposição decrescente e, no empate, por CNPJ
crescente. Somente os percentuais são arredondados a duas casas decimais
com `HALF_UP`. A soma dos percentuais pode diferir de 100%. Com exposição
total positiva, um sacado com saldo zero participa com `0.00%`. Com exposição
total zero, o motor devolve total `0.00` e lista de grupos vazia.

## Serviço de aplicação

`ServicoAnaliseExposicaoCredito` recebe o UUID da posição e compõe a busca no
histórico, a validação e o cálculo. O Spring injeta os componentes no perfil
`local`. Uma posição rejeitada é devolvida sem passar pelo motor. Um UUID
divergente retornado pela fonte gera `IllegalStateException`, e falhas
técnicas da fonte são propagadas.

| Resultado | Contrato |
|---|---|
| `Calculada` | Posição completa com exposição positiva. Traz a referência completa, a quantidade de operações e o resultado do motor no mesmo escopo. |
| `SemBase` com `SEM_OPERACOES` | Posição comprovadamente vazia. Total `0.00`, sem percentuais. |
| `SemBase` com `SEM_SALDO_DE_PRINCIPAL` | Posição completa com operações e saldo devedor total zero. Total `0.00`, sem percentuais. Também se aplica a principal contratado igual a zero. |
| `Indeterminada` | Posição rejeitada. Preserva a referência completa, a completude declarada, o estado, a indicação de cobertura reconciliada e os motivos. A exposição é desconhecida e o resultado contém somente o diagnóstico. |
| `Optional.empty()` | O UUID consultado está ausente do histórico. |

## Cenários simulados

As sete posições do `HistoricoExposicaoCreditoSimulado` têm origem
`BANCO_DUP_SIMULADO`, universo `CARTEIRA_SIMULADA`, versão `1`,
instante de referência `2030-01-15T12:00:00Z` e declaração `COMPLETA`.

| Posição | UUID | Estado validado | Resultado ou motivo |
|---|---|---|---|
| `POSICAO_COMPLETA` | `00000000-0000-0000-0000-00000000012d` | `COMPLETA` | `Calculada`, total de R$ 60,00 em duas operações |
| `POSICAO_SEM_OPERACOES` | `00000000-0000-0000-0000-00000000012e` | `COMPLETA` | `SemBase`, `SEM_OPERACOES` |
| `POSICAO_AMORTIZADA` | `00000000-0000-0000-0000-00000000012f` | `COMPLETA` | `SemBase`, `SEM_SALDO_DE_PRINCIPAL` |
| `POSICAO_OPERACAO_AUSENTE` | `00000000-0000-0000-0000-000000000130` | `INCOMPLETA` | `Indeterminada`, `OPERACAO_ESPERADA_AUSENTE` |
| `POSICAO_ALOCACAO_AUSENTE` | `00000000-0000-0000-0000-000000000131` | `INCOMPLETA` | `Indeterminada`, `ALOCACAO_ESPERADA_AUSENTE` |
| `POSICAO_INCONSISTENTE` | `00000000-0000-0000-0000-000000000132` | `INCONSISTENTE` | `Indeterminada`, `OPERACAO_REPETIDA` |
| `POSICAO_COBERTURA_DESCONHECIDA` | `00000000-0000-0000-0000-000000000133` | `COBERTURA_DESCONHECIDA` | `Indeterminada`, `MANIFESTO_AUSENTE` |

Na posição completa, a exposição total de R$ 60,00 é distribuída assim.

| CNPJ do sacado | Saldo devedor de principal | Participação |
|---|---:|---:|
| `12ABC34502DE06` | R$ 35,00 | 58,33% |
| `12ABC34501DE35` | R$ 25,00 | 41,67% |

## Evoluções previstas

O serviço poderá apoiar futuros casos de uso de financiamento e ferramentas
MCP. A integração com dados de operações reais do Banco DUP dependerá de um
contrato próprio de origem e cobertura. [Roadmap](roadmap.md)
