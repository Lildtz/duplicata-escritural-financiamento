# Histórico de liquidações

O Banco DUP reconstrói a situação financeira de duplicatas e calcula
indicadores experimentais para uma posição histórica simulada. A posição é
um lote imutável, identificado por origem, UUID e versão. O serviço está
disponível para uso interno no perfil `local` e consulta um simulador em memória.

## Domínio

A obrigação simulada tem principal exigível fixo em BRL, data de início e
vencimento aplicável. A referência da duplicata combina origem da escrituração,
UUID da duplicata e CNPJ completo do sacador. O CNPJ completo do sacado
identifica o grupo de pontualidade.

Uma liquidação confirmada amortiza principal. Um estorno reverte parte ou todo
o valor ainda reversível de uma liquidação anterior da mesma obrigação. Cada
movimento tem chave composta pela origem e pelo ID do evento. O motor
deduplica reenvios equivalentes e rejeita conteúdos divergentes para a mesma
chave. Os valores dos movimentos são positivos e representáveis em centavos.

O principal amortizado líquido começa em zero, aumenta com liquidações e
diminui com estornos. Após cada movimento deve estar entre zero e o principal
exigível. O saldo principal é a diferença entre o exigível e o amortizado
líquido. A situação é `EM_ABERTO` quando a amortização líquida é zero,
`PARCIALMENTE_LIQUIDADA` quando é positiva e inferior ao exigível, e
`LIQUIDADA` quando o saldo chega a zero. Um estorno pode reabrir a obrigação.

## Temporalidade

O corte efetivo `E` é uma data comercial inclusiva. O corte de conhecimento
`K` é um instante inclusivo de registro na origem. Um movimento entra na
reconstrução quando sua data efetiva é menor ou igual a `E` e seu registro na
origem é menor ou igual a `K`. Um pagamento registrado após a data efetiva
entra nessa data original quando o corte de conhecimento alcança o registro.

O motor ordena os movimentos pela data efetiva e, dentro do mesmo dia, pela
sequência da origem. Movimentos distintos de uma obrigação no mesmo dia
exigem sequências inequívocas da mesma origem. A liquidação referenciada
precisa estar visível nos dois cortes e preceder o estorno na ordem efetiva.

## Manifesto e completude

O manifesto é construído a partir do cenário da origem, independentemente dos
eventos entregues. Declara o universo de obrigações e associa a cada referência
as chaves dos eventos esperados, suas datas efetivas e seus instantes de
registro. Um mapa vazio declara ausência de movimentos no escopo. A obrigação
correspondente ainda precisa estar presente na entrega. Diferenças de presença
entre posições não comprovam emissão, liquidação ou estorno.

A evidência temporal informa um intervalo efetivo inclusivo, abrangendo o
início de todas as obrigações declaradas até o corte efetivo `E`, e o instante
até o qual a origem consolidou os registros, inclusive o corte `K`. O
validador exige o recebimento de cada evento manifestado cuja data efetiva
seja menor ou igual a `E` e cujo registro na origem seja menor ou igual a
`K`. Um evento manifestado fora dos cortes pode ser omitido. Eventos
entregues precisam corresponder à chave, à obrigação e às datas do manifesto,
inclusive quando estiverem fora dos cortes.

A validação registra separadamente a declaração da origem, a reconciliação
do manifesto e a suficiência da evidência temporal. Reenvios idênticos são
deduplicados. Conflitos de chave, vínculos e datas geram motivos estruturados.
Quando há vários impedimentos, prevalecem inconsistência, incompletude e
cobertura desconhecida, nessa ordem.

Uma posição declarada completa, reconciliada e com cobertura temporal
suficiente segue para o motor de reconstrução por obrigação. O motor aplica
as regras financeiras e de estorno. Se ocorrer uma falha, a posição inteira
fica inconsistente e nenhum saldo é publicado. A posição válida sem
movimentos é identificada pelo manifesto dentro dos cortes. Uma posição
com amortizado zero após estorno conserva a indicação de que houve movimentos.

O manifesto simulado reconcilia identidades, vínculos e datas. Seus campos
não comprovam por si só a exatidão dos valores e tipos de evento declarados
pela fonte. O motor verifica se os movimentos recebidos respeitam as
invariantes financeiras e causais.

## Coorte e indicadores

A análise exige o UUID da posição, uma janela inclusiva de vencimentos e os
cortes da posição. O serviço rejeita UUID divergente retornado pela fonte,
cortes diferentes, janela invertida e fim de janela posterior a `E`.

A coorte contém todas as obrigações validadas cujo vencimento aplicável
pertence a `[início, fim]`, inclusive as sem pagamentos, com `fim <= E`.
Os grupos são ordenados por CNPJ completo, preservando filiais de uma mesma
raiz como grupos distintos.

### Principal amortizado até o vencimento por sacador

Para cada obrigação, o motor reconstrói a amortização líquida no fim do dia
do vencimento, com o mesmo `K` da análise. Cada grupo devolve a quantidade de
duplicatas, o principal exigível total, o principal amortizado até o
vencimento e o percentual.

`percentual = 100 × soma do principal líquido amortizado no vencimento ÷ soma do principal exigível`

Uma obrigação sem pagamentos contribui com o principal exigível no
denominador e zero no numerador. Estornos efetivos após o vencimento ficam
fora desse cálculo.

### Quitação pontual sustentada por sacado

Uma duplicata conta no numerador se estiver integralmente quitada no fim do
dia do vencimento e permanecer assim até `E`, segundo os registros conhecidos
em `K`. Uma reabertura após o vencimento rompe a sustentação, inclusive quando
outra liquidação volta a quitar a duplicata no mesmo dia. A decisão usa os
movimentos do histórico validado, de modo que o saldo final sozinho não
demonstra quitação sustentada. Cada grupo devolve a quantidade da coorte, as
quantidades com e sem quitação pontual sustentada e o percentual.

`taxa = 100 × quantidade de quitações pontuais sustentadas ÷ quantidade de duplicatas da coorte`

Os valores financeiros são mantidos em centavos exatos com `BigDecimal`.
Apenas os percentuais são arredondados a duas casas, com `HALF_UP`.

## Resultados

| Resultado | Condição |
| --- | --- |
| `Calculada` | Posição válida com obrigações na coorte. Um numerador zero produz `0,00%`. |
| `SemBase` | Posição válida com coorte vazia. Sem denominador, o percentual fica ausente. |
| `Indeterminada` | Posição incompleta, inconsistente ou com cobertura desconhecida. O resultado contém o estado e os motivos, sem indicadores financeiros. |

As três variantes preservam origem, UUID, versão, janela de vencimentos e
cortes. Uma busca sem posição correspondente retorna ausência. Na posição
simulada completa, com vencimento e `E` em 10/01/2030 e `K` em 12/01/2030 às
12:00 UTC, os indicadores são estes.

| Grupo | Base | Numerador | Percentual |
| --- | --- | --- | --- |
| Sacador `11222333000181` | 1 duplicata com R$ 100,00 exigíveis | R$ 40,00 amortizados | 40,00% |
| Sacador `11222333000262` | 1 duplicata com R$ 200,00 exigíveis | R$ 200,00 amortizados | 100,00% |
| Sacado `12ABC34501DE35` | 2 duplicatas | 1 quitação pontual sustentada | 50,00% |

A posição completa sem movimentos tem corte efetivo anterior ao vencimento
da obrigação. Uma janela válida nessa posição retorna `SemBase`. A
reconstrução da obrigação no corte conserva a amortização zero.

## Limitações

Os indicadores são experimentais e descrevem apenas a população histórica
simulada e validada. Seu uso exclui score de crédito, avaliação global do
sacado, probabilidade de inadimplência, exposição consolidada do Banco DUP,
disponibilidade jurídica de duplicatas, aprovação de financiamento e
confirmação de caixa creditado ao beneficiário.

A integração futura com a Signatária depende de contrato próprio e de
comprovação de autoridade da origem, autorização de acesso e cobertura.
